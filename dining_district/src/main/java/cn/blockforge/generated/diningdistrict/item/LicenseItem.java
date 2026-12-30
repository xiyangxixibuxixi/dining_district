package cn.blockforge.generated.diningdistrict.item;

import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import cn.blockforge.generated.diningdistrict.logic.BuildingValidator;
import cn.blockforge.generated.diningdistrict.logic.RangeVisualizer;
import cn.blockforge.generated.diningdistrict.logic.RoofScanner;
import cn.blockforge.generated.diningdistrict.registry.ModConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * 营业执照道具（阶段 3）。
 *
 * <ul>
 *     <li>右键（对着空气或方块）：从玩家位置向上扫描屋顶，要求头顶至少有 45 块相邻的屋顶方块，
 *     并且四周至少有 3 面合格的墙，才会生成一个 {@link RestaurantData} 存进当前维度的
 *     {@link RestaurantManager}，并把餐厅编号写进执照的 NBT。在同一栋建筑上再次扫描会按新屋顶
 *     更新这家餐厅的范围（保留它自己的声望），更新成功后会把餐厅重新开业；换到一栋和已有餐厅
 *     范围不重叠的新建筑上扫描，则会新建另一家餐厅，声望从初始值重新积累。</li>
 *     <li>Shift + 右键方块：把这个方块设为门；再次 Shift 右键同一个方块取消；每家餐厅最多 2 个门。
 *     门必须落在该餐厅的经营范围内。</li>
 * </ul>
 *
 * <p>所有逻辑只在服务端执行，客户端只返回成功避免方块交互抢走这次右键。</p>
 */
public class LicenseItem extends Item {
    /** 执照 NBT 里保存餐厅 UUID 的键名。 */
    public static final String TAG_RESTAURANT = "Restaurant";

    public LicenseItem(Properties properties) {
        super(properties);
    }

    // ------------------------------------------------------------------
    // 右键交互
    // ------------------------------------------------------------------

    /**
     * 在方块上右键时 Forge 会先调用 {@code onItemUseFirst}，比方块自己的交互更早，
     * 这样对着门、工作台、箱子右键也不会被方块交互抢走。
     */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (context.getLevel().isClientSide) {
            // 客户端只负责抬手，真正的判定在服务端；返回 SUCCESS 阻止本地方块预测。
            return InteractionResult.SUCCESS;
        }
        if (!(context.getLevel() instanceof ServerLevel level) || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        if (player.isShiftKeyDown() || context.isSecondaryUseActive()) {
            toggleDoor(level, serverPlayer, context.getClickedPos());
        } else {
            scanAndOpen(level, serverPlayer, stack);
        }
        return InteractionResult.SUCCESS;
    }

    /** 对着空气右键时走这里，和右键方块一样扫描屋顶开店。 */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel
                && player instanceof ServerPlayer serverPlayer) {
            scanAndOpen(serverLevel, serverPlayer, stack);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    // ------------------------------------------------------------------
    // 扫描屋顶并开店 / 更新餐厅
    // ------------------------------------------------------------------

    private static void scanAndOpen(ServerLevel level, ServerPlayer player, ItemStack stack) {
        RoofScanner.Result result = RoofScanner.scan(level, player.blockPosition());
        if (!result.isSuccess()) {
            if (result.getFailure() == RoofScanner.Failure.NO_ROOF) {
                player.sendSystemMessage(Component.translatable(
                        "message.dining_district.license.no_roof", result.getScanHeight()));
            } else {
                player.sendSystemMessage(Component.translatable(
                        "message.dining_district.license.too_small",
                        result.getRoofCount(), result.getRequired()));
            }
            return;
        }

        // 屋顶够大之后，还要站在室内地板上、四周至少有 3 面合格的墙。
        int floorY = BuildingValidator.findFloorY(level, player.blockPosition());
        BuildingValidator.Result validation = BuildingValidator.validateScan(
                level, result.getRoof(), result.getMin(), result.getMax(), floorY);
        if (!validation.isSuccess()) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.license.incomplete", validation.describeFailure()));
            return;
        }

        RestaurantManager manager = RestaurantManager.get(level);
        // 声望跟着餐厅（RestaurantData）走：先看这次扫描的范围和哪家已有餐厅重叠。
        // 同一栋建筑重新识别 = 更新这家餐厅（保留它自己的声望）；
        // 换到一栋不重叠的新建筑 = 当作新餐厅（声望、溢出声望都从初始值重新积累），
        // 哪怕是同一个玩家开的另一家餐厅也一样，不会沿用旧餐厅的声望。
        RestaurantData existing = manager.findOverlapping(result.getMin(), result.getMax(), null);
        if (existing != null && !existing.getOwner().equals(player.getUUID())) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.license.overlap"));
            return;
        }

        if (existing == null) {
            UUID id = UUID.randomUUID();
            RestaurantData created = new RestaurantData(id, player.getUUID(), result.getMin(), result.getMax());
            created.setReputation(clampReputation(ModConfig.REP_INITIAL.get()));
            created.setOverflowReputation(0);
            created.setTotalEarned(0);
            created.setRoof(result.getRoof(), result.getFloorRoofYs());
            created.setFloorY(floorY);
            manager.add(created);
            setBoundRestaurant(stack, id);
            sendCreatedMessage(player, created);
            RangeVisualizer.show(level, created);
            return;
        }

        final RestaurantData existingRestaurant = existing;
        existingRestaurant.setRoof(result.getRoof(), result.getFloorRoofYs());
        existingRestaurant.setTerritory(result.getMin(), result.getMax());
        existingRestaurant.setFloorY(floorY);
        // 重新扫描后，落在新范围外的旧门和旧椅子自动清理掉。
        existingRestaurant.getDoors().removeIf(door -> !existingRestaurant.containsPos(door));
        existingRestaurant.getChairs().removeIf(chair -> !existingRestaurant.containsPos(chair));
        // 手持这家餐厅绑定的营业执照重新识别成功后，更新经营范围并重新开业。
        existingRestaurant.setOpen(true);
        manager.setDirty();
        setBoundRestaurant(stack, existingRestaurant.getId());
        sendUpdatedMessage(player, existingRestaurant);
        RangeVisualizer.show(level, existingRestaurant);
    }

    private static int clampReputation(int value) {
        int min = ModConfig.REP_MIN.get();
        int max = ModConfig.REP_MAX.get();
        return Math.max(min, Math.min(max, value));
    }

    private static void sendCreatedMessage(ServerPlayer player, RestaurantData data) {
        BlockPos min = data.getMin();
        BlockPos max = data.getMax();
        if (min == null || max == null) {
            return;
        }
        player.sendSystemMessage(Component.translatable(
                "message.dining_district.license.created",
                shortId(data.getId()),
                min.getX(), min.getY(), min.getZ(),
                max.getX(), max.getY(), max.getZ(),
                data.getRoof().size(),
                data.getFloorCount()));
    }

    private static void sendUpdatedMessage(ServerPlayer player, RestaurantData data) {
        BlockPos min = data.getMin();
        BlockPos max = data.getMax();
        if (min == null || max == null) {
            return;
        }
        player.sendSystemMessage(Component.translatable(
                "message.dining_district.license.updated",
                shortId(data.getId()),
                min.getX(), min.getY(), min.getZ(),
                max.getX(), max.getY(), max.getZ(),
                data.getRoof().size(),
                data.getFloorCount()));
    }

    // ------------------------------------------------------------------
    // 设置 / 取消门
    // ------------------------------------------------------------------

    private static void toggleDoor(ServerLevel level, ServerPlayer player, BlockPos pos) {
        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData restaurant = findRestaurantForDoor(manager, player, pos);
        if (restaurant == null) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.license.no_restaurant"));
            return;
        }
        if (!restaurant.getOwner().equals(player.getUUID())) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.license.not_owner"));
            return;
        }
        // 先看是不是已经登记的门：是就取消。
        if (restaurant.hasDoor(pos)) {
            restaurant.removeDoor(pos);
            manager.setDirty();
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.license.door_removed", restaurant.getDoorCount()));
            return;
        }
        if (!restaurant.containsPos(pos)) {
            // 门必须落在自己餐厅的经营范围内。
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.license.out_of_range"));
            return;
        }
        if (restaurant.getDoorCount() >= RestaurantData.MAX_DOORS) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.license.door_limit"));
            return;
        }
        if (restaurant.addDoor(pos)) {
            manager.setDirty();
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.license.door_set", restaurant.getDoorCount()));
        }
    }

    /**
     * 找这次设门操作该作用在哪家餐厅：优先“这个位置已经是某家餐厅的门”，
     * 其次执照 NBT 里绑定的餐厅（且位置在范围内），最后找包含该位置的最近餐厅。
     */
    @Nullable
    private static RestaurantData findRestaurantForDoor(RestaurantManager manager, ServerPlayer player, BlockPos pos) {
        RestaurantData doorOwner = manager.findWithDoor(pos);
        if (doorOwner != null) {
            return doorOwner;
        }
        // 先试玩家手上这张执照绑定的餐厅
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof LicenseItem) {
                UUID boundId = getBoundRestaurant(stack);
                RestaurantData bound = boundId == null ? null : manager.get(boundId);
                if (bound != null && bound.getOwner().equals(player.getUUID()) && bound.containsPos(pos)) {
                    return bound;
                }
            }
        }
        // 再找包含这个位置的其他餐厅
        return manager.findNearestContaining(pos);
    }

    // ------------------------------------------------------------------
    // 执照 NBT：记住这张执照开的是哪家餐厅
    // ------------------------------------------------------------------

    @Nullable
    private static UUID getBoundRestaurant(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.hasUUID(TAG_RESTAURANT)) {
            return null;
        }
        return tag.getUUID(TAG_RESTAURANT);
    }

    private static void setBoundRestaurant(ItemStack stack, UUID restaurantId) {
        stack.getOrCreateTag().putUUID(TAG_RESTAURANT, restaurantId);
    }

    private static String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }

    // ------------------------------------------------------------------
    // 悬停提示
    // ------------------------------------------------------------------

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.dining_district.license")
                .withStyle(ChatFormatting.GRAY));
        UUID bound = getBoundRestaurant(stack);
        if (bound != null) {
            tooltip.add(Component.translatable("tooltip.dining_district.license.id", shortId(bound))
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
