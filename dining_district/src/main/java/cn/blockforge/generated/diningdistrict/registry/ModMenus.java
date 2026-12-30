package cn.blockforge.generated.diningdistrict.registry;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.menu.CashierMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** 容器菜单类型注册表。 */
public final class ModMenus {
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, DiningDistrictMod.MOD_ID);

    /**
     * 收银机容器界面。打开时服务端会把收银机坐标写进额外的数据包，
     * 客户端和服务端都按坐标找到同一个方块实体。
     */
    public static final RegistryObject<MenuType<CashierMenu>> CASHIER = MENUS.register("cashier",
            () -> IForgeMenuType.create((windowId, inventory, data) ->
                    new CashierMenu(windowId, inventory, data.readBlockPos())));

    private ModMenus() {
    }
}
