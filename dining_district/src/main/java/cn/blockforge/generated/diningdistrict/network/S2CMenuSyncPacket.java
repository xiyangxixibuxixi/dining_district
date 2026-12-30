package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.client.ClientPacketHandler;
import cn.blockforge.generated.diningdistrict.data.MenuEntry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 → 客户端：同步菜单内容，用于刷新菜单编辑界面。
 */
public final class S2CMenuSyncPacket {
    private static final int MAX_ENTRIES = 256;

    private final List<MenuEntry> entries;

    public S2CMenuSyncPacket(List<MenuEntry> entries) {
        this.entries = new ArrayList<>();
        if (entries != null) {
            for (MenuEntry entry : entries) {
                if (entry != null && entry.getFood() != null && this.entries.size() < MAX_ENTRIES) {
                    this.entries.add(entry.copy());
                }
            }
        }
    }

    public List<MenuEntry> getEntries() {
        return this.entries;
    }

    public static void encode(S2CMenuSyncPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.entries.size());
        for (MenuEntry entry : msg.entries) {
            buf.writeResourceLocation(entry.getFood());
            buf.writeVarInt(entry.getBase());
            buf.writeVarInt(entry.getPrice());
            buf.writeBoolean(entry.isEnabled());
        }
    }

    public static S2CMenuSyncPacket decode(FriendlyByteBuf buf) {
        int size = Math.max(0, Math.min(buf.readVarInt(), MAX_ENTRIES));
        List<MenuEntry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            ResourceLocation food = buf.readResourceLocation();
            int base = buf.readVarInt();
            int price = buf.readVarInt();
            boolean enabled = buf.readBoolean();
            entries.add(new MenuEntry(food, base, price, enabled));
        }
        return new S2CMenuSyncPacket(entries);
    }

    public static void handle(S2CMenuSyncPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        // 只会在客户端执行：交给客户端专属类去刷新菜单编辑界面。
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                ClientPacketHandler.handleMenuSync(msg.entries));
    }

    /** 把菜单列表发给指定玩家。 */
    public static void sendToPlayer(ServerPlayer player, List<MenuEntry> entries) {
        if (player == null) {
            return;
        }
        ModNetwork.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new S2CMenuSyncPacket(entries));
    }
}
