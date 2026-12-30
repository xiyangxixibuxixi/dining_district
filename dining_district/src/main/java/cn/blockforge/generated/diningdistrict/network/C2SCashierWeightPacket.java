package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.logic.MineralTable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 → 服务端：在收银机界面里把某样矿石的兑换权重改成新值。
 *
 * <p>服务端校验玩家离收银机不太远、方块实体还在、这个矿石也在价值表里，
 * 然后把新权重写进收银机存档，并把最新权重同步回客户端。</p>
 */
public final class C2SCashierWeightPacket {
    /** 允许调整权重的最大交互距离平方（8 格）。 */
    private static final double MAX_DISTANCE_SQR = 8.0D * 8.0D;

    private final BlockPos pos;
    private final ResourceLocation mineralId;
    private final int weight;

    public C2SCashierWeightPacket(BlockPos pos, ResourceLocation mineralId, int weight) {
        this.pos = pos == null ? BlockPos.ZERO : pos;
        this.mineralId = mineralId;
        this.weight = CashierBlockEntity.clampWeight(weight);
    }

    public BlockPos getPos() {
        return this.pos;
    }

    public ResourceLocation getMineralId() {
        return this.mineralId;
    }

    public int getWeight() {
        return this.weight;
    }

    public static void encode(C2SCashierWeightPacket msg, FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeUtf(msg.mineralId == null ? "" : msg.mineralId.toString());
        buf.writeVarInt(msg.weight);
    }

    public static C2SCashierWeightPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        String raw = buf.readUtf();
        ResourceLocation id = raw.isEmpty() ? null : ResourceLocation.tryParse(raw);
        int weight = CashierBlockEntity.clampWeight(buf.readVarInt());
        return new C2SCashierWeightPacket(pos, id, weight);
    }

    public static void handle(C2SCashierWeightPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender == null || msg.mineralId == null) {
                return;
            }
            if (!(sender.level() instanceof ServerLevel level)) {
                return;
            }
            if (sender.distanceToSqr(msg.pos.getX() + 0.5D, msg.pos.getY() + 0.5D,
                    msg.pos.getZ() + 0.5D) > MAX_DISTANCE_SQR) {
                return;
            }
            if (!level.isLoaded(msg.pos)
                    || !(level.getBlockEntity(msg.pos) instanceof CashierBlockEntity cashier)) {
                return;
            }
            boolean known = false;
            for (MineralTable.Entry entry : MineralTable.configured()) {
                if (entry.id().equals(msg.mineralId)) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                return;
            }
            cashier.setExchangeWeight(msg.mineralId, msg.weight);
            DiningDistrictMod.LOGGER.debug("收银机 {} 设置矿石 {} 的兑换权重为 {}",
                    msg.pos, msg.mineralId, msg.weight);
            S2CCashierWeightsPacket.sendToPlayer(sender, cashier);
        });
        ctx.setPacketHandled(true);
    }
}
