package cn.blockforge.generated.diningdistrict.item;

import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import cn.blockforge.generated.diningdistrict.data.WhitelistData;
import cn.blockforge.generated.diningdistrict.network.S2COpenScreenPacket;
import cn.blockforge.generated.diningdistrict.network.S2CWhitelistSyncPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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
 * 顾客白名单道具（阶段 2 + 阶段 3 的门绑定）。
 *
 * <p>右键：服务端先把手里的白名单 NBT 同步给玩家，再通知客户端打开勾选界面；
 * 勾选/取消的请求由 {@code C2SToggleWhitelistPacket} 发回服务端校验并写入 NBT。</p>
 *
 * <p>右键餐厅的门：不打开界面，而是把手里的白名单抄进这家餐厅（顾客以后只从这些生物里刷新）。</p>
 * <p>右键收银机：不再有特殊效果，交回给收银机自己的交互（打开容器界面）。</p>
 */
public class WhitelistItem extends Item {
    public WhitelistItem(Properties properties) {
        super(properties);
    }

    /** 对着空气右键：打开白名单勾选界面。 */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            openWhitelistScreen(serverPlayer, stack, hand);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    /**
     * 对着方块右键时比如下更早触发：
     * <ul>
     *     <li>如果这个方块是某家餐厅的门：把手里的白名单绑定到这家餐厅；</li>
     *     <li>如果这个方块是收银机：直接交给收银机自己的交互（打开容器界面）；</li>
     *     <li>否则打开生物勾选界面（避免被门、工作台等方块的交互抢走）。</li>
     * </ul>
     */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (context.getLevel().isClientSide) {
            // 判定只在服务端做；返回 SUCCESS 避免本地方块预测。
            return InteractionResult.SUCCESS;
        }
        if (!(context.getLevel() instanceof ServerLevel level) || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }

        BlockPos clickedPos = context.getClickedPos();
        // 手持白名单右键收银机不再有“矿物设置”效果：放行，让收银机按普通右键打开容器。
        if (level.getBlockEntity(clickedPos) instanceof CashierBlockEntity) {
            return InteractionResult.PASS;
        }

        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData doorRestaurant = manager.findWithDoor(clickedPos);
        if (doorRestaurant != null) {
            if (!doorRestaurant.getOwner().equals(player.getUUID())) {
                serverPlayer.sendSystemMessage(Component.translatable(
                        "message.dining_district.whitelist.bind_other"));
                return InteractionResult.SUCCESS;
            }
            List<ResourceLocation> ids = WhitelistData.read(stack);
            doorRestaurant.setAllowedEntityIds(ids);
            manager.setDirty();
            serverPlayer.sendSystemMessage(Component.translatable(
                    "message.dining_district.whitelist.bound", ids.size()));
            return InteractionResult.SUCCESS;
        }

        openWhitelistScreen(serverPlayer, stack, context.getHand());
        return InteractionResult.SUCCESS;
    }

    /** 先把手里的白名单同步给客户端，再让客户端打开勾选界面。 */
    private static void openWhitelistScreen(ServerPlayer player, ItemStack stack, InteractionHand hand) {
        S2CWhitelistSyncPacket.sendToPlayer(player, WhitelistData.read(stack));
        S2COpenScreenPacket.openWhitelist(player, hand);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.dining_district.whitelist")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.dining_district.whitelist.count",
                WhitelistData.read(stack).size()).withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.dining_district.whitelist.door")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
