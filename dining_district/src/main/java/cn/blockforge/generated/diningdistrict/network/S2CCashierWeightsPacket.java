package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.client.ClientMineralCache;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 服务端 → 客户端：同步某台收银机当前设置好的矿石兑换权重。
 *
 * <p>打开收银机界面时、在界面里调整权重后都会发一次，客户端直接刷新显示。</p>
 */
public final class S2CCashierWeightsPacket {
    private final BlockPos pos;
    private final Map<ResourceLocation, Integer> weights;

    public S2CCashierWeightsPacket(BlockPos pos, Map<ResourceLocation, Integer> weights) {
        this.pos = pos == null ? BlockPos.ZERO : pos;
        this.weights = new HashMap<>();
        if (weights != null) {
            this.weights.putAll(weights);
        }
    }

    public BlockPos getPos() {
        return this.pos;
    }

    public Map<ResourceLocation, Integer> getWeights() {
        return this.weights;
    }

    public static void encode(S2CCashierWeightsPacket msg, FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeVarInt(msg.weights.size());
        for (Map.Entry<ResourceLocation, Integer> entry : msg.weights.entrySet()) {
            buf.writeUtf(entry.getKey().toString());
            buf.writeVarInt(Math.max(1, entry.getValue()));
        }
    }

    public static S2CCashierWeightsPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int size = buf.readVarInt();
        Map<ResourceLocation, Integer> weights = new HashMap<>();
        for (int i = 0; i < size; i++) {
            ResourceLocation id = ResourceLocation.tryParse(buf.readUtf());
            int weight = buf.readVarInt();
            if (id != null) {
                weights.put(id, Math.max(1, weight));
            }
        }
        return new S2CCashierWeightsPacket(pos, weights);
    }

    public static void handle(S2CCashierWeightsPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> ClientMineralCache.setWeights(msg.pos, msg.weights));
        ctx.setPacketHandled(true);
    }

    public static void sendToPlayer(ServerPlayer player, CashierBlockEntity cashier) {
        if (player == null || cashier == null) {
            return;
        }
        ModNetwork.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new S2CCashierWeightsPacket(cashier.getBlockPos(), cashier.getExchangeWeights()));
    }
}
