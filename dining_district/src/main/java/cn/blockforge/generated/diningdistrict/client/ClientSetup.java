package cn.blockforge.generated.diningdistrict.client;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.client.render.RestaurantCustomerRenderer;
import cn.blockforge.generated.diningdistrict.client.screen.CashierScreen;
import cn.blockforge.generated.diningdistrict.registry.ModEntities;
import cn.blockforge.generated.diningdistrict.registry.ModMenus;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * 客户端初始化（阶段 4）：把收银机容器菜单和它的界面绑定起来。
 *
 * <p>只有客户端会加载这个类，服务端不会碰到 {@code MenuScreens} 这些客户端类。</p>
 */
@Mod.EventBusSubscriber(modid = DiningDistrictMod.MOD_ID,
        bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {
    private ClientSetup() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            MenuScreens.register(ModMenus.CASHIER.get(), CashierScreen::new);
            // 顾客实体渲染器：优先复用白名单里的外观来源实体模型，失败回退人形占位模型。
            EntityRenderers.register(ModEntities.RESTAURANT_CUSTOMER.get(),
                    RestaurantCustomerRenderer::new);
        });
    }
}
