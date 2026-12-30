package cn.blockforge.generated.diningdistrict.item;

import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import cn.blockforge.generated.diningdistrict.logic.BuildingValidator;
import cn.blockforge.generated.diningdistrict.logic.CustomerManager;
import cn.blockforge.generated.diningdistrict.logic.PayoutManager;
import net.minecraft.ChatFormatting;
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

/**
 * 营业牌道具（阶段 6 临时补充）。
 *
 * <p>玩家站在餐厅经营范围内、手持营业牌右键（空气或任意方块），
 * 就能在这家餐厅“营业中 / 已打烊”之间切换。每次从打烊切到营业前都会检查一遍建筑是否完整
 * （屋顶 >= 45 块且都在、四周至少 3 面合格的墙）；不完整就不让开业，
 * 需要玩家手持这家餐厅绑定的营业执照重新识别一次才能更新范围并重新开业。
 * 只有营业中的餐厅才会从门刷新新顾客；打烊只是不再刷新新顾客，店里已经在排队、点单的顾客照常继续。</p>
 *
 * <p>只有餐厅主人能切换；所有判定都在服务端执行，客户端只返回成功避免方块交互抢走右键。</p>
 */
public class BusinessSignItem extends Item {
    public BusinessSignItem(Properties properties) {
        super(properties);
    }

    /** 对着空气右键：切换所在餐厅的营业状态。 */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel
                && player instanceof ServerPlayer serverPlayer) {
            toggle(serverLevel, serverPlayer);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    /**
     * 对着方块右键时比如下更早触发，避免被门、箱子等方块自己的交互抢走；
     * 判定依据是“玩家自己站在哪家餐厅的范围里”，与右键的是哪个方块无关。
     */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (context.getLevel().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(context.getLevel() instanceof ServerLevel level)
                || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        toggle(level, serverPlayer);
        return InteractionResult.SUCCESS;
    }

    // ------------------------------------------------------------------
    // 切换营业状态
    // ------------------------------------------------------------------

    private static void toggle(ServerLevel level, ServerPlayer player) {
        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData restaurant = manager.findNearestContaining(player.blockPosition());
        if (restaurant == null) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.business_sign.no_restaurant"));
            return;
        }
        if (!restaurant.getOwner().equals(player.getUUID())) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.business_sign.not_owner"));
            return;
        }
        boolean opening = !restaurant.isOpen();
        if (opening) {
            // 每次开业前都检查一遍：屋顶还完整、四周至少有 3 面合格的墙。
            // 不完整就不能开业，需要手持营业执照重新识别餐厅更新经营范围后再开。
            int floorY = BuildingValidator.findFloorY(level, player.blockPosition());
            BuildingValidator.Result validation = BuildingValidator.validateStored(level, restaurant, floorY);
            if (!validation.isSuccess()) {
                player.sendSystemMessage(Component.translatable(
                        "message.dining_district.business_sign.incomplete", validation.describeFailure()));
                return;
            }
        }
        restaurant.setOpen(opening);
        manager.setDirty();
        if (!opening) {
            // 歇业时把这段时间累计的进账换算成等价面值的矿石，放进这家餐厅各台收银机的物品栏。
            int settled = PayoutManager.settleRestaurant(level, restaurant);
            if (settled > 0) {
                player.sendSystemMessage(Component.translatable(
                        "message.dining_district.business_sign.closed_settled", settled));
            } else {
                player.sendSystemMessage(Component.translatable(
                        "message.dining_district.business_sign.closed"));
            }
            return;
        }
        player.sendSystemMessage(Component.translatable(
                "message.dining_district.business_sign.opened"));
        // 开店时把“为什么进不来”整条链查一遍（门、白名单、收银机、能不能算出排队路径），
        // 哪一步卡住就提示哪一步，省得开了店却一直没顾客还不知道原因。
        Component blocker = CustomerManager.describeSpawnBlocker(level, manager, restaurant);
        if (blocker != null) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.business_sign.spawn_blocked", blocker));
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.dining_district.business_sign")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.dining_district.business_sign.hint")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
