package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.client.ClientMineralCache;
import cn.blockforge.generated.diningdistrict.logic.MineralTable;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 → 客户端：同步矿石价值表（每样矿石值多少积分）。
 *
 * <p>菜单编辑界面、收银机界面和菜单道具的悬停提示都靠这张表显示数值；
 * 玩家进服时、打开菜单编辑界面和打开收银机界面时都会同步一次。</p>
 */
public final class S2CMineralTablePacket {
    private final List<MineralTable.Entry> entries;

    public S2CMineralTablePacket(List<MineralTable.Entry> entries) {
        this.entries = entries == null ? List.of() : new ArrayList<>(entries);
    }

    public List<MineralTable.Entry> getEntries() {
        return this.entries;
    }

    public static void encode(S2CMineralTablePacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.entries.size());
        for (MineralTable.Entry entry : msg.entries) {
            buf.writeUtf(entry.id().toString());
            buf.writeVarInt(entry.value());
        }
    }

    public static S2CMineralTablePacket decode(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        List<MineralTable.Entry> entries = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            ResourceLocation id = ResourceLocation.tryParse(buf.readUtf());
            int value = buf.readVarInt();
            if (id != null && value > 0) {
                entries.add(new MineralTable.Entry(id, value));
            }
        }
        return new S2CMineralTablePacket(entries);
    }

    public static void handle(S2CMineralTablePacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> ClientMineralCache.setEntries(msg.entries));
        ctx.setPacketHandled(true);
    }

    public static void sendToPlayer(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ModNetwork.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new S2CMineralTablePacket(MineralTable.configured()));
    }
}
