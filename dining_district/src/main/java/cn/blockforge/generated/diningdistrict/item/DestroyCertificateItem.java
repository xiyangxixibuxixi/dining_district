package cn.blockforge.generated.diningdistrict.item;

import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import cn.blockforge.generated.diningdistrict.entity.RestaurantCustomerEntity;
import cn.blockforge.generated.diningdistrict.logic.PayoutManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 物品销毁证书：把自己的餐厅注销掉。
 *
 * <p>餐厅主人站在自己的餐厅经营范围内、手持销毁证书右键（对着空气或任意方块），
 * 就会把这家餐厅从当前维度的存档里删掉，并清空它自己的声望（连同已经积累的溢出声望 /
 * 特殊顾客概率一起清零）。删掉以后就算在原地重新开店，声望也会从初始值重新积累。</p>
 *
 * <p>声望是记在每家餐厅（{@code RestaurantData}）上的，所以同一个玩家的其他餐厅有各自的
 * 数据，不受这次销毁影响。销毁前会先把这家餐厅收银机里还没换算的进账结算成矿石，
 * 属于这家餐厅的顾客也一并收回，免得留在世界里发呆。</p>
 *
 * <p>只有餐厅主人能使用；所有判定都在服务端执行，客户端只返回成功避免方块交互抢走右键。</p>
 */
public class DestroyCertificateItem extends Item {
    public DestroyCertificateItem(Properties properties) {
        super(properties);
    }

    /** 对着空气右键：销毁玩家当前所在的那家餐厅。 */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel
                && player instanceof ServerPlayer serverPlayer) {
            destroy(serverLevel, serverPlayer, stack);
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
        destroy(level, serverPlayer, stack);
        return InteractionResult.SUCCESS;
    }

    // ------------------------------------------------------------------
    // 销毁餐厅
    // ------------------------------------------------------------------

    private static void destroy(ServerLevel level, ServerPlayer player, ItemStack stack) {
        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData restaurant = manager.findNearestContaining(player.blockPosition());
        if (restaurant == null) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.destroy_certificate.no_restaurant"));
            return;
        }
        if (!restaurant.getOwner().equals(player.getUUID())) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.destroy_certificate.not_owner"));
            return;
        }
        UUID id = restaurant.getId();
        int oldReputation = restaurant.getReputation();
        // 先把还没换算成矿石的进账结算掉，别让餐厅一删钱就没了。
        int settled = PayoutManager.settleRestaurant(level, restaurant);
        // 属于这家餐厅的顾客已经没地方可去，直接收回，免得留在世界里发呆。
        for (UUID customerId : new ArrayList<>(restaurant.getCustomers())) {
            Entity entity = level.getEntity(customerId);
            if (entity instanceof RestaurantCustomerEntity customer) {
                customer.discard();
            }
        }
        // 删掉这家餐厅的数据 = 它的声望和积累的特殊顾客概率一起清空；
        // 同一个玩家名下其他餐厅各有各的 RestaurantData，声望不受影响。
        restaurant.setReputation(0);
        restaurant.setOverflowReputation(0);
        manager.remove(id);
        manager.setDirty();
        if (settled > 0) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.destroy_certificate.deleted_settled",
                    shortId(id), oldReputation, settled));
        } else {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.destroy_certificate.deleted",
                    shortId(id), oldReputation));
        }
        stack.shrink(1);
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
        tooltip.add(Component.translatable("tooltip.dining_district.destroy_certificate")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.dining_district.destroy_certificate.hint")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
