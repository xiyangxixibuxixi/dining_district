package cn.blockforge.generated.diningdistrict.item;

import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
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
 * 椅子设置器。
 *
 * <ul>
 *     <li>右键餐厅范围内的任意方块：把这个方块登记成椅子（任何方块类型都行，只要顾客走得到就能坐）；</li>
 *     <li>Shift + 右键：取消这个方块的椅子登记；</li>
 *     <li>拿着它的时候会拦住对任何方块的右键交互，避免点椅子时顺手把门/箱子/按钮打开。</li>
 * </ul>
 *
 * <p>所有登记只在服务端做，数据存在餐厅自己的 {@code Chairs} 里。</p>
 */
public class ChairSetterItem extends Item {
    public ChairSetterItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (context.getLevel().isClientSide) {
            // 客户端返回 SUCCESS：这次右键不再触发方块自己的交互（门、箱子、按钮等都不会开）。
            return InteractionResult.SUCCESS;
        }
        if (context.getLevel() instanceof ServerLevel level && player instanceof ServerPlayer serverPlayer) {
            applyChair(level, serverPlayer, context.getClickedPos(), player.isShiftKeyDown());
        }
        return InteractionResult.SUCCESS;
    }

    /** 兜底：有些情况下方块交互走的是 useOn，这里同样接管并保持“不触发方块交互”。 */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (context.getLevel().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (context.getLevel() instanceof ServerLevel level && player instanceof ServerPlayer serverPlayer) {
            applyChair(level, serverPlayer, context.getClickedPos(), player.isShiftKeyDown());
        }
        return InteractionResult.SUCCESS;
    }

    /** 对着空气右键：不触发任何交互，只提示一句怎么用。 */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            serverPlayer.sendSystemMessage(Component.translatable(
                    "message.dining_district.chair_setter.hint"));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static void applyChair(ServerLevel level, ServerPlayer player, BlockPos pos, boolean remove) {
        if (pos == null) {
            return;
        }
        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData restaurant = manager.findNearestContaining(pos);
        if (restaurant == null) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.chair_setter.no_restaurant"));
            return;
        }
        if (!restaurant.getOwner().equals(player.getUUID())) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.chair_setter.not_owner"));
            return;
        }
        if (remove) {
            if (restaurant.removeChair(pos)) {
                manager.setDirty();
                player.sendSystemMessage(Component.translatable(
                        "message.dining_district.chair_setter.removed",
                        restaurant.getChairs().size()));
            } else {
                player.sendSystemMessage(Component.translatable(
                        "message.dining_district.chair_setter.not_chair"));
            }
            return;
        }
        if (restaurant.addChair(pos)) {
            manager.setDirty();
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.chair_setter.set",
                    restaurant.getChairs().size()));
        } else {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.chair_setter.already"));
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.dining_district.chair_setter")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.dining_district.chair_setter.hint")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
