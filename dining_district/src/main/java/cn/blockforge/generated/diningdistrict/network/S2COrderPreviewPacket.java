package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.client.ClientPacketHandler;
import cn.blockforge.generated.diningdistrict.data.OrderData;
import cn.blockforge.generated.diningdistrict.data.OrderItem;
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
 * 服务端 → 客户端：同步队首顾客预生成的订单，用来在“顾客点单”界面里显示
 * 这位顾客想点什么菜、各要几份。玩家点“确认点单”后才由
 * {@code C2SConfirmOrderPacket} 在服务端真正下单。
 */
public final class S2COrderPreviewPacket {
    private static final int MAX_ITEMS = 32;

    private final int entityId;
    private final List<OrderItem> items;

    public S2COrderPreviewPacket(int entityId, OrderData order) {
        this.entityId = entityId;
        this.items = new ArrayList<>();
        if (order != null) {
            for (OrderItem item : order.getItems()) {
                if (item != null && item.getFood() != null && this.items.size() < MAX_ITEMS) {
                    this.items.add(item.copy());
                }
            }
        }
    }

    public int getEntityId() {
        return this.entityId;
    }

    public List<OrderItem> getItems() {
        return this.items;
    }

    public static void encode(S2COrderPreviewPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.entityId);
        buf.writeVarInt(msg.items.size());
        for (OrderItem item : msg.items) {
            buf.writeResourceLocation(item.getFood());
            buf.writeVarInt(item.getPrice());
            buf.writeVarInt(item.getBase());
            buf.writeVarInt(item.getNeed());
        }
    }

    public static S2COrderPreviewPacket decode(FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        int size = Math.max(0, Math.min(buf.readVarInt(), MAX_ITEMS));
        OrderData order = new OrderData();
        for (int i = 0; i < size; i++) {
            ResourceLocation food = buf.readResourceLocation();
            int price = buf.readVarInt();
            int base = buf.readVarInt();
            int need = buf.readVarInt();
            order.add(new OrderItem(food, price, base, need));
        }
        return new S2COrderPreviewPacket(entityId, order);
    }

    public static void handle(S2COrderPreviewPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        // 只会在客户端执行：把订单内容交给客户端专属的界面缓存。
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                ClientPacketHandler.handleOrderPreview(msg.entityId, msg.items));
    }

    public static void sendToPlayer(ServerPlayer player, int entityId, OrderData order) {
        if (player == null) {
            return;
        }
        ModNetwork.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new S2COrderPreviewPacket(entityId, order));
    }
}
