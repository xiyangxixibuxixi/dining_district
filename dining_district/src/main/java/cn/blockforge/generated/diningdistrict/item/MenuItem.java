package cn.blockforge.generated.diningdistrict.item;

import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.client.ClientMineralCache;
import cn.blockforge.generated.diningdistrict.data.MenuData;
import cn.blockforge.generated.diningdistrict.data.MenuEntry;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import cn.blockforge.generated.diningdistrict.logic.MineralTable;
import cn.blockforge.generated.diningdistrict.logic.RestaurantBinder;
import cn.blockforge.generated.diningdistrict.network.S2CMenuSyncPacket;
import cn.blockforge.generated.diningdistrict.network.S2CMineralTablePacket;
import cn.blockforge.generated.diningdistrict.network.S2COpenScreenPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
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
 * 菜单道具（阶段 5）。
 *
 * <ul>
 *     <li>右键空气 / 普通方块：打开菜单编辑界面（把背包里的食物加进菜单、调价、启用开关）；</li>
 *     <li>右键收银机：把手里菜单的内容同步到这台收银机所属的餐厅
 *     （顾客点单时读的就是餐厅里这份菜单）；</li>
 *     <li>所有修改都在服务端校验后写入物品 NBT，客户端只发请求。</li>
 * </ul>
 */
public class MenuItem extends Item {
    public MenuItem(Properties properties) {
        super(properties);
    }

    // ------------------------------------------------------------------
    // 右键：打开编辑界面
    // ------------------------------------------------------------------

    /** 对着空气右键：打开菜单编辑界面。 */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            openEditor(serverPlayer, stack, hand);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    /**
     * 对着方块右键时的兜底：方块自己没有交互时（石头、地面、木板等）打开编辑界面。
     * 对着箱子这类有交互的方块仍然由方块处理，不会抢掉开箱子的右键。
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        Level level = context.getLevel();
        if (!level.isClientSide && level instanceof ServerLevel && player instanceof ServerPlayer serverPlayer) {
            openEditor(serverPlayer, context.getItemInHand(), context.getHand());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /**
     * 比如下更早触发：右键收银机时拦截下来，把菜单绑定到收银机所属餐厅；
     * 其他方块返回 PASS，照常走方块自己的交互或上面的 useOn。
     */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (!(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof CashierBlockEntity cashier)) {
            return InteractionResult.PASS;
        }
        // 是收银机：客户端返回 SUCCESS 免得方块交互被预测，真正的判定在服务端。
        if (!context.getLevel().isClientSide
                && context.getLevel() instanceof ServerLevel level
                && player instanceof ServerPlayer serverPlayer) {
            bindToCashier(level, serverPlayer, stack, cashier);
        }
        return InteractionResult.SUCCESS;
    }

    // ------------------------------------------------------------------
    // 菜单编辑界面
    // ------------------------------------------------------------------

    /** 先把手里的菜单和矿石价值表同步给客户端，再让客户端打开编辑界面。 */
    private static void openEditor(ServerPlayer player, ItemStack stack, InteractionHand hand) {
        S2CMineralTablePacket.sendToPlayer(player);
        S2CMenuSyncPacket.sendToPlayer(player, MenuData.read(stack));
        S2COpenScreenPacket.openMenu(player, hand);
    }

    // ------------------------------------------------------------------
    // 右键收银机：把菜单同步到餐厅
    // ------------------------------------------------------------------

    private static void bindToCashier(ServerLevel level, ServerPlayer player, ItemStack stack,
                                      CashierBlockEntity cashier) {
        RestaurantData restaurant = RestaurantBinder.bind(level, cashier);
        cashier.refreshDisplay(restaurant);
        if (restaurant == null) {
            player.sendSystemMessage(Component.translatable("message.dining_district.menu.unbound"));
            return;
        }
        if (!restaurant.getOwner().equals(player.getUUID())) {
            player.sendSystemMessage(Component.translatable("message.dining_district.menu.not_owner"));
            return;
        }
        List<MenuEntry> entries = MenuData.read(stack);
        if (entries.isEmpty()) {
            player.sendSystemMessage(Component.translatable("message.dining_district.menu.bind_empty"));
            return;
        }
        restaurant.setMenu(entries);
        RestaurantManager.get(level).setDirty();
        int enabled = 0;
        for (MenuEntry entry : entries) {
            if (entry.isEnabled()) {
                enabled++;
            }
        }
        player.sendSystemMessage(Component.translatable(
                "message.dining_district.menu.bound", entries.size(), enabled));
    }

    // ------------------------------------------------------------------
    // 悬停提示
    // ------------------------------------------------------------------

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        List<MenuEntry> entries = MenuData.read(stack);
        int enabled = 0;
        for (MenuEntry entry : entries) {
            if (entry.isEnabled()) {
                enabled++;
            }
        }
        tooltip.add(Component.translatable("tooltip.dining_district.menu")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.dining_district.menu.count", entries.size(), enabled)
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.dining_district.menu.cashier")
                .withStyle(ChatFormatting.DARK_GRAY));

        // 顺手把每种矿石值多少积分列出来，方便玩家定菜单售价时心里有数。
        List<MineralTable.Entry> minerals = ClientMineralCache.entries();
        if (!minerals.isEmpty()) {
            tooltip.add(Component.translatable("tooltip.dining_district.menu.mineral_header")
                    .withStyle(ChatFormatting.GOLD));
            for (MineralTable.Entry mineral : minerals) {
                Item item = BuiltInRegistries.ITEM.get(mineral.id());
                String name = item == null || item == net.minecraft.world.item.Items.AIR
                        ? mineral.id().toString()
                        : new ItemStack(item).getHoverName().getString();
                tooltip.add(Component.translatable(
                                "tooltip.dining_district.menu.mineral_line", name, mineral.value())
                        .withStyle(ChatFormatting.GRAY));
            }
        }
    }
}
