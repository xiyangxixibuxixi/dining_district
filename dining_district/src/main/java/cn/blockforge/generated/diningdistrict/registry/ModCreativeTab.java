package cn.blockforge.generated.diningdistrict.registry;

import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;

/** 把本模组的道具加入原版创造模式物品栏。 */
public final class ModCreativeTab {
    private ModCreativeTab() {
    }

    public static void onBuildContents(BuildCreativeModeTabContentsEvent event) {
        if (CreativeModeTabs.TOOLS_AND_UTILITIES.equals(event.getTabKey())) {
            event.accept(ModItems.WHITELIST.get());
            event.accept(ModItems.LICENSE.get());
            event.accept(ModItems.MENU.get());
            event.accept(ModItems.CASHIER.get());
            event.accept(ModItems.BUSINESS_SIGN.get());
            event.accept(ModItems.DESTROY_CERTIFICATE.get());
            event.accept(ModItems.CHAIR_SETTER.get());
        }
        if (CreativeModeTabs.SPAWN_EGGS.equals(event.getTabKey())) {
            event.accept(ModItems.RESTAURANT_CUSTOMER_SPAWN_EGG.get());
        }
    }
}
