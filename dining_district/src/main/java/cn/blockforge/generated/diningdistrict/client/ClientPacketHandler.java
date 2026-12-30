package cn.blockforge.generated.diningdistrict.client;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.client.screen.CustomerOrderScreen;
import cn.blockforge.generated.diningdistrict.client.screen.MenuEditorScreen;
import cn.blockforge.generated.diningdistrict.client.screen.WhitelistScreen;
import cn.blockforge.generated.diningdistrict.data.MenuEntry;
import cn.blockforge.generated.diningdistrict.data.OrderItem;
import cn.blockforge.generated.diningdistrict.network.S2COpenScreenPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

/**
 * 客户端网络包的落点：只会在客户端被 {@code DistExecutor} 调起来，
 * 服务端不会加载这个类里的界面代码。
 */
@OnlyIn(Dist.CLIENT)
public final class ClientPacketHandler {
    private ClientPacketHandler() {
    }

    /** 收到服务端同步来的白名单列表，刷新勾选界面。 */
    public static void handleWhitelistSync(List<ResourceLocation> allowedEntityIds) {
        WhitelistScreen.applySync(allowedEntityIds);
    }

    /** 收到服务端同步来的菜单内容，刷新菜单编辑界面。 */
    public static void handleMenuSync(List<MenuEntry> entries) {
        MenuEditorScreen.applySync(entries);
    }

    /** 收到队首顾客的订单预览，缓存起来给“顾客点单”界面显示。 */
    public static void handleOrderPreview(int entityId, List<OrderItem> items) {
        CustomerOrderScreen.applySync(entityId, items);
    }

    /** 收到服务端“打开界面”的请求。 */
    public static void handleOpenScreen(S2COpenScreenPacket.ScreenType type, BlockPos pos, int entityId,
                                        InteractionHand hand) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.player == null || type == null) {
            return;
        }
        switch (type) {
            case WHITELIST -> minecraft.setScreen(new WhitelistScreen(hand));
            case MENU -> minecraft.setScreen(new MenuEditorScreen(hand));
            case CUSTOMER_ORDER -> minecraft.setScreen(new CustomerOrderScreen(entityId));
            // 收银机容器界面由服务端走 NetworkHooks.openScreen 打开，这里不需要额外处理。
            case CASHIER_CONTAINER -> {
            }
            default -> DiningDistrictMod.LOGGER.debug("客户端收到尚未实现的界面请求：{}", type);
        }
    }
}
