package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * 模组网络通道（SimpleChannel，带版本校验）。
 *
 * <p>阶段 1 注册全部 8 个消息包（处理器先做最小校验/日志），为后续阶段的界面交互打基础：</p>
 * <ol start="0">
 *     <li>{@link C2SToggleWhitelistPacket}（C2S）</li>
 *     <li>{@link S2CWhitelistSyncPacket}（S2C）</li>
 *     <li>{@link C2SMenuEditPacket}（C2S）</li>
 *     <li>{@link S2CMenuSyncPacket}（S2C）</li>
 *     <li>{@link C2SConfirmOrderPacket}（C2S）</li>
 *     <li>{@link S2COpenScreenPacket}（S2C）</li>
 * </ol>
 */
public final class ModNetwork {
    private static final String PROTOCOL_VERSION = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(ResourceLocation.fromNamespaceAndPath(DiningDistrictMod.MOD_ID, "main"))
            .networkProtocolVersion(() -> PROTOCOL_VERSION)
            .clientAcceptedVersions(NetworkRegistry.acceptMissingOr(PROTOCOL_VERSION))
            .serverAcceptedVersions(NetworkRegistry.acceptMissingOr(PROTOCOL_VERSION))
            .simpleChannel();

    private ModNetwork() {
    }

    public static void register() {
        int id = 0;

        // 1. 白名单勾选（C2S） / 2. 白名单同步（S2C）
        CHANNEL.messageBuilder(C2SToggleWhitelistPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SToggleWhitelistPacket::encode)
                .decoder(C2SToggleWhitelistPacket::decode)
                .consumerMainThread(C2SToggleWhitelistPacket::handle)
                .add();
        CHANNEL.messageBuilder(S2CWhitelistSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CWhitelistSyncPacket::encode)
                .decoder(S2CWhitelistSyncPacket::decode)
                .consumerMainThread(S2CWhitelistSyncPacket::handle)
                .add();

        // 3. 菜单编辑（C2S） / 4. 菜单同步（S2C）
        CHANNEL.messageBuilder(C2SMenuEditPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SMenuEditPacket::encode)
                .decoder(C2SMenuEditPacket::decode)
                .consumerMainThread(C2SMenuEditPacket::handle)
                .add();
        CHANNEL.messageBuilder(S2CMenuSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CMenuSyncPacket::encode)
                .decoder(S2CMenuSyncPacket::decode)
                .consumerMainThread(S2CMenuSyncPacket::handle)
                .add();

        // 5. 确认点单（C2S） / 6. 打开界面（S2C）
        CHANNEL.messageBuilder(C2SConfirmOrderPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SConfirmOrderPacket::encode)
                .decoder(C2SConfirmOrderPacket::decode)
                .consumerMainThread(C2SConfirmOrderPacket::handle)
                .add();
        CHANNEL.messageBuilder(S2COpenScreenPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2COpenScreenPacket::encode)
                .decoder(S2COpenScreenPacket::decode)
                .consumerMainThread(S2COpenScreenPacket::handle)
                .add();

        // 7. 队首顾客订单预览（S2C）
        CHANNEL.messageBuilder(S2COrderPreviewPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2COrderPreviewPacket::encode)
                .decoder(S2COrderPreviewPacket::decode)
                .consumerMainThread(S2COrderPreviewPacket::handle)
                .add();

        // 8. 矿石价值表（S2C）
        CHANNEL.messageBuilder(S2CMineralTablePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CMineralTablePacket::encode)
                .decoder(S2CMineralTablePacket::decode)
                .consumerMainThread(S2CMineralTablePacket::handle)
                .add();

        // 9. 收银机兑换权重（S2C）
        CHANNEL.messageBuilder(S2CCashierWeightsPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CCashierWeightsPacket::encode)
                .decoder(S2CCashierWeightsPacket::decode)
                .consumerMainThread(S2CCashierWeightsPacket::handle)
                .add();

        // 10. 设置收银机兑换权重（C2S）
        CHANNEL.messageBuilder(C2SCashierWeightPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SCashierWeightPacket::encode)
                .decoder(C2SCashierWeightPacket::decode)
                .consumerMainThread(C2SCashierWeightPacket::handle)
                .add();
    }
}
