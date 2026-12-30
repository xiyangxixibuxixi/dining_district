package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.data.WhitelistData;
import cn.blockforge.generated.diningdistrict.registry.ModItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/**
 * 客户端 → 服务端：在白名单界面勾选 / 取消一种实体类型。
 *
 * <p>服务端校验实体类型是否存在、玩家手里是否真的是白名单道具，
 * 通过后修改该物品的 NBT，并把最新列表回发给客户端刷新界面。</p>
 */
public final class C2SToggleWhitelistPacket {
    private final InteractionHand hand;
    private final ResourceLocation entityId;
    private final boolean allowed;

    public C2SToggleWhitelistPacket(InteractionHand hand, ResourceLocation entityId, boolean allowed) {
        this.hand = hand;
        this.entityId = entityId;
        this.allowed = allowed;
    }

    public InteractionHand getHand() {
        return this.hand;
    }

    public ResourceLocation getEntityId() {
        return this.entityId;
    }

    public boolean isAllowed() {
        return this.allowed;
    }

    public static void encode(C2SToggleWhitelistPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.hand);
        buf.writeResourceLocation(msg.entityId);
        buf.writeBoolean(msg.allowed);
    }

    public static C2SToggleWhitelistPacket decode(FriendlyByteBuf buf) {
        return new C2SToggleWhitelistPacket(
                buf.readEnum(InteractionHand.class),
                buf.readResourceLocation(),
                buf.readBoolean());
    }

    public static void handle(C2SToggleWhitelistPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ServerPlayer sender = ctx.getSender();
        if (sender == null) {
            return;
        }
        InteractionHand hand = msg.hand == null ? InteractionHand.MAIN_HAND : msg.hand;
        ItemStack stack = sender.getItemInHand(hand);

        // 服务端校验：实体类型必须在注册表里（遍历注册表即可兼容模组生物）。
        if (msg.entityId == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(msg.entityId)) {
            DiningDistrictMod.LOGGER.warn("白名单请求被拒绝：未知实体类型 {}", msg.entityId);
            // 回发当前真实列表，好让客户端撤销刚才乐观更新的勾选。
            S2CWhitelistSyncPacket.sendToPlayer(sender, WhitelistData.read(stack));
            return;
        }
        if (!stack.is(ModItems.WHITELIST.get())) {
            DiningDistrictMod.LOGGER.warn("白名单请求被拒绝：玩家手上不是白名单道具");
            S2CWhitelistSyncPacket.sendToPlayer(sender, List.of());
            return;
        }

        boolean changed = WhitelistData.set(stack, msg.entityId, msg.allowed);
        if (changed) {
            // 让客户端背包里这件道具的 NBT 跟着更新（影响鼠标悬停提示与再次打开）。
            sender.inventoryMenu.broadcastChanges();
        }
        S2CWhitelistSyncPacket.sendToPlayer(sender, WhitelistData.read(stack));
        DiningDistrictMod.LOGGER.debug("白名单已更新：玩家={} 手={} 实体={} allowed={} 变化={}",
                sender.getName().getString(), hand, msg.entityId, msg.allowed, changed);
    }
}
