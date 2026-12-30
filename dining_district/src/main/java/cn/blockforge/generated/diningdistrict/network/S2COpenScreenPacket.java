package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.client.ClientPacketHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：请求客户端打开对应的界面。
 *
 * <p>由服务端的交互结果（右键白名单 / 菜单 / 收银机 / 顾客）触发；
 * 未用到的字段填 {@code BlockPos.ZERO} 和 {@code -1}。{@code hand} 用来告诉界面
 * 玩家是用哪只手拿的道具，服务端改 NBT 时需要按同一只手定位。</p>
 */
public final class S2COpenScreenPacket {
    public enum ScreenType {
        /** 白名单生物勾选界面。 */
        WHITELIST,
        /** 菜单编辑界面。 */
        MENU,
        /** 队首顾客需求单界面。 */
        CUSTOMER_ORDER,
        /** 收银机容器界面（服务端用 openMenu 时不需要此包，保留给特殊情况）。 */
        CASHIER_CONTAINER
    }

    private final ScreenType type;
    private final BlockPos pos;
    private final int entityId;
    private final InteractionHand hand;

    public S2COpenScreenPacket(ScreenType type, BlockPos pos, int entityId) {
        this(type, pos, entityId, InteractionHand.MAIN_HAND);
    }

    public S2COpenScreenPacket(ScreenType type, BlockPos pos, int entityId, InteractionHand hand) {
        this.type = type;
        this.pos = pos == null ? BlockPos.ZERO : pos;
        this.entityId = entityId;
        this.hand = hand == null ? InteractionHand.MAIN_HAND : hand;
    }

    public ScreenType getType() {
        return this.type;
    }

    public BlockPos getPos() {
        return this.pos;
    }

    public int getEntityId() {
        return this.entityId;
    }

    public InteractionHand getHand() {
        return this.hand;
    }

    public static void encode(S2COpenScreenPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.type);
        buf.writeBlockPos(msg.pos);
        buf.writeVarInt(msg.entityId);
        buf.writeEnum(msg.hand);
    }

    public static S2COpenScreenPacket decode(FriendlyByteBuf buf) {
        return new S2COpenScreenPacket(
                buf.readEnum(ScreenType.class),
                buf.readBlockPos(),
                buf.readVarInt(),
                buf.readEnum(InteractionHand.class));
    }

    public static void handle(S2COpenScreenPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        // 只会在客户端执行：交给客户端专属类去开界面，服务端不会加载界面代码。
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                ClientPacketHandler.handleOpenScreen(msg.type, msg.pos, msg.entityId, msg.hand));
    }

    // ------------------------------------------------------------------
    // 服务端发送辅助方法
    // ------------------------------------------------------------------

    public static void openWhitelist(ServerPlayer player) {
        openWhitelist(player, InteractionHand.MAIN_HAND);
    }

    public static void openWhitelist(ServerPlayer player, InteractionHand hand) {
        sendToPlayer(player, new S2COpenScreenPacket(ScreenType.WHITELIST, BlockPos.ZERO, -1, hand));
    }

    public static void openMenu(ServerPlayer player) {
        openMenu(player, InteractionHand.MAIN_HAND);
    }

    public static void openMenu(ServerPlayer player, InteractionHand hand) {
        sendToPlayer(player, new S2COpenScreenPacket(ScreenType.MENU, BlockPos.ZERO, -1, hand));
    }

    public static void openCustomerOrder(ServerPlayer player, int entityId) {
        sendToPlayer(player, new S2COpenScreenPacket(ScreenType.CUSTOMER_ORDER, BlockPos.ZERO, entityId));
    }

    private static void sendToPlayer(ServerPlayer player, S2COpenScreenPacket packet) {
        if (player == null) {
            return;
        }
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }
}
