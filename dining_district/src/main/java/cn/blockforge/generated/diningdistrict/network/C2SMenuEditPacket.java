package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.data.MenuData;
import cn.blockforge.generated.diningdistrict.data.MenuEntry;
import cn.blockforge.generated.diningdistrict.item.MenuItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/**
 * 客户端 → 服务端：编辑手持菜单（加菜 / 删菜 / 改价 / 启用开关）。
 *
 * <p>字段含义：ADD 时用 {@code slot} 指向玩家背包格子（服务端读真实物品并取饱食度）；
 * REMOVE / SET_PRICE / TOGGLE 时用 {@code foodId} 定位菜品。</p>
 *
 * <p>服务端校验（手里拿的确实是菜单道具、背包格子里的确实可食用、菜品在菜单里）通过后，
 * 修改菜单 NBT 并把最新菜单回发给该玩家刷新界面；所有改动不在客户端直接生效。</p>
 */
public final class C2SMenuEditPacket {
    public enum Action {
        /** 把背包里某一格的食物加入菜单。 */
        ADD,
        /** 从菜单移除某道菜。 */
        REMOVE,
        /** 修改某道菜的售价。 */
        SET_PRICE,
        /** 启用 / 禁用某道菜。 */
        TOGGLE
    }

    private final InteractionHand hand;
    private final Action action;
    private final int slot;
    @Nullable
    private final ResourceLocation foodId;
    private final int price;
    private final boolean enabled;

    public C2SMenuEditPacket(InteractionHand hand, Action action, int slot,
                             @Nullable ResourceLocation foodId, int price, boolean enabled) {
        this.hand = hand;
        this.action = action;
        this.slot = slot;
        this.foodId = foodId;
        this.price = MenuEntry.clampPrice(price);
        this.enabled = enabled;
    }

    public static C2SMenuEditPacket addFromSlot(InteractionHand hand, int slot) {
        return new C2SMenuEditPacket(hand, Action.ADD, slot, null, 0, true);
    }

    public static C2SMenuEditPacket remove(InteractionHand hand, ResourceLocation foodId) {
        return new C2SMenuEditPacket(hand, Action.REMOVE, -1, foodId, 0, false);
    }

    public static C2SMenuEditPacket setPrice(InteractionHand hand, ResourceLocation foodId, int price) {
        return new C2SMenuEditPacket(hand, Action.SET_PRICE, -1, foodId, price, true);
    }

    public static C2SMenuEditPacket setEnabled(InteractionHand hand, ResourceLocation foodId, boolean enabled) {
        return new C2SMenuEditPacket(hand, Action.TOGGLE, -1, foodId, 0, enabled);
    }

    public InteractionHand getHand() {
        return this.hand;
    }

    public Action getAction() {
        return this.action;
    }

    public int getSlot() {
        return this.slot;
    }

    @Nullable
    public ResourceLocation getFoodId() {
        return this.foodId;
    }

    public int getPrice() {
        return this.price;
    }

    public boolean isEnabled() {
        return this.enabled;
    }

    public static void encode(C2SMenuEditPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.hand);
        buf.writeEnum(msg.action);
        buf.writeVarInt(msg.slot);
        buf.writeUtf(msg.foodId == null ? "" : msg.foodId.toString());
        buf.writeVarInt(msg.price);
        buf.writeBoolean(msg.enabled);
    }

    public static C2SMenuEditPacket decode(FriendlyByteBuf buf) {
        InteractionHand hand = buf.readEnum(InteractionHand.class);
        Action action = buf.readEnum(Action.class);
        int slot = buf.readVarInt();
        String foodStr = buf.readUtf();
        ResourceLocation foodId = foodStr.isEmpty() ? null : ResourceLocation.tryParse(foodStr);
        int price = MenuEntry.clampPrice(buf.readVarInt());
        boolean enabled = buf.readBoolean();
        return new C2SMenuEditPacket(hand, action, slot, foodId, price, enabled);
    }

    public static void handle(C2SMenuEditPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ServerPlayer sender = ctx.getSender();
        if (sender == null || msg.action == null || msg.hand == null) {
            return;
        }
        // 手里的道具必须是菜单：否则说明客户端状态不同步（或玩家换了手），直接拒绝。
        ItemStack menuStack = sender.getItemInHand(msg.hand);
        if (!(menuStack.getItem() instanceof MenuItem) || menuStack.isEmpty()) {
            DiningDistrictMod.LOGGER.warn("菜单请求被拒绝：玩家 {} 手里不是菜单道具", sender.getName().getString());
            sender.sendSystemMessage(Component.translatable("message.dining_district.menu.not_holding"));
            return;
        }

        boolean changed;
        switch (msg.action) {
            case ADD -> changed = addFromSlot(sender, menuStack, msg.slot);
            case REMOVE -> changed = removeEntry(sender, menuStack, msg.foodId);
            case SET_PRICE -> changed = setPrice(sender, menuStack, msg.foodId, msg.price);
            case TOGGLE -> changed = setEnabled(sender, menuStack, msg.foodId, msg.enabled);
            default -> changed = false;
        }

        // 无论是否发生变化，都回发一次权威菜单刷新界面。
        S2CMenuSyncPacket.sendToPlayer(sender, MenuData.read(menuStack));
        DiningDistrictMod.LOGGER.debug("收到菜单请求：玩家={} 手={} 动作={} 格子={} 食物={} 售价={} 启用={} 变化={}",
                sender.getName().getString(), msg.hand, msg.action, msg.slot, msg.foodId, msg.price, msg.enabled,
                changed);
    }

    /** 把背包里某一格的食物加入菜单：基础价值取食物的饱食度，售价默认等于基础价值。 */
    private static boolean addFromSlot(ServerPlayer sender, ItemStack menuStack, int slot) {
        int size = sender.getInventory().getContainerSize();
        if (slot < 0 || slot >= size) {
            DiningDistrictMod.LOGGER.warn("菜单请求被拒绝：非法背包格子 {}", slot);
            return false;
        }
        ItemStack picked = sender.getInventory().getItem(slot);
        if (picked.isEmpty()) {
            return false;
        }
        int base = MenuData.baseValueOf(picked);
        if (base < 0) {
            sender.sendSystemMessage(Component.translatable("message.dining_district.menu.not_food"));
            return false;
        }
        ResourceLocation foodId = BuiltInRegistries.ITEM.getKey(picked.getItem());
        if (foodId == null) {
            return false;
        }
        if (MenuData.contains(menuStack, foodId)) {
            sender.sendSystemMessage(Component.translatable(
                    "message.dining_district.menu.already_added", picked.getHoverName()));
            return false;
        }
        if (!MenuData.addOrUpdate(menuStack, MenuEntry.of(foodId, base))) {
            sender.sendSystemMessage(Component.translatable("message.dining_district.menu.full"));
            return false;
        }
        sender.sendSystemMessage(Component.translatable(
                "message.dining_district.menu.added", picked.getHoverName(), base));
        return true;
    }

    private static boolean removeEntry(ServerPlayer sender, ItemStack menuStack,
                                       @Nullable ResourceLocation foodId) {
        if (foodId == null) {
            return false;
        }
        return MenuData.remove(menuStack, foodId);
    }

    private static boolean setPrice(ServerPlayer sender, ItemStack menuStack,
                                    @Nullable ResourceLocation foodId, int price) {
        if (foodId == null) {
            return false;
        }
        if (!MenuData.contains(menuStack, foodId)) {
            return false;
        }
        return MenuData.setPrice(menuStack, foodId, MenuEntry.clampPrice(price));
    }

    private static boolean setEnabled(ServerPlayer sender, ItemStack menuStack,
                                      @Nullable ResourceLocation foodId, boolean enabled) {
        if (foodId == null) {
            return false;
        }
        if (!MenuData.contains(menuStack, foodId)) {
            return false;
        }
        return MenuData.setEnabled(menuStack, foodId, enabled);
    }
}
