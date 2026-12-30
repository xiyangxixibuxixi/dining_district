package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.client.ClientPacketHandler;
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
 * 服务端 → 客户端：同步白名单内容，用于刷新勾选界面。
 */
public final class S2CWhitelistSyncPacket {
    private static final int MAX_ENTRIES = 4096;

    private final List<ResourceLocation> allowedEntityIds;

    public S2CWhitelistSyncPacket(List<ResourceLocation> allowedEntityIds) {
        this.allowedEntityIds = new ArrayList<>();
        if (allowedEntityIds != null) {
            for (ResourceLocation id : allowedEntityIds) {
                if (id != null && this.allowedEntityIds.size() < MAX_ENTRIES) {
                    this.allowedEntityIds.add(id);
                }
            }
        }
    }

    public List<ResourceLocation> getAllowedEntityIds() {
        return this.allowedEntityIds;
    }

    public static void encode(S2CWhitelistSyncPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.allowedEntityIds.size());
        for (ResourceLocation id : msg.allowedEntityIds) {
            buf.writeResourceLocation(id);
        }
    }

    public static S2CWhitelistSyncPacket decode(FriendlyByteBuf buf) {
        int size = Math.max(0, Math.min(buf.readVarInt(), MAX_ENTRIES));
        List<ResourceLocation> ids = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            ids.add(buf.readResourceLocation());
        }
        return new S2CWhitelistSyncPacket(ids);
    }

    public static void handle(S2CWhitelistSyncPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        // 只会在客户端执行：更新勾选界面的“已勾选”集合。
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                ClientPacketHandler.handleWhitelistSync(msg.allowedEntityIds));
    }

    /** 把白名单列表发给指定玩家。 */
    public static void sendToPlayer(ServerPlayer player, List<ResourceLocation> allowedEntityIds) {
        if (player == null) {
            return;
        }
        ModNetwork.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new S2CWhitelistSyncPacket(allowedEntityIds));
    }
}
