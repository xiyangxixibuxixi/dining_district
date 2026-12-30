package cn.blockforge.generated.diningdistrict.registry;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.item.BusinessSignItem;
import cn.blockforge.generated.diningdistrict.item.ChairSetterItem;
import cn.blockforge.generated.diningdistrict.item.DestroyCertificateItem;
import cn.blockforge.generated.diningdistrict.item.LicenseItem;
import cn.blockforge.generated.diningdistrict.item.MenuItem;
import cn.blockforge.generated.diningdistrict.item.WhitelistItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** 物品注册表。带 NBT 数据的道具都设为不可堆叠，避免多份数据混在一起。 */
public final class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, DiningDistrictMod.MOD_ID);

    /** 顾客白名单：9 张纸合成。 */
    public static final RegistryObject<Item> WHITELIST = ITEMS.register("whitelist",
            () -> new WhitelistItem(new Item.Properties().stacksTo(1)));

    /** 营业执照：8 木板围纸合成。 */
    public static final RegistryObject<Item> LICENSE = ITEMS.register("license",
            () -> new LicenseItem(new Item.Properties().stacksTo(1)));

    /** 菜单：8 纸围熟牛肉合成。 */
    public static final RegistryObject<Item> MENU = ITEMS.register("menu",
            () -> new MenuItem(new Item.Properties().stacksTo(1)));

    /** 收银机方块物品：8 铁块围绿宝石合成。 */
    public static final RegistryObject<Item> CASHIER = ITEMS.register("cashier",
            () -> new BlockItem(ModBlocks.CASHIER.get(), new Item.Properties()));

    /** 营业牌：两个任意告示牌合成，站在餐厅范围内右键切换营业 / 打烊。 */
    public static final RegistryObject<Item> BUSINESS_SIGN = ITEMS.register("business_sign",
            () -> new BusinessSignItem(new Item.Properties().stacksTo(16)));

    /** 物品销毁证书：站在自己的餐厅范围内右键，注销这家餐厅并清空它的声望。 */
    public static final RegistryObject<Item> DESTROY_CERTIFICATE = ITEMS.register("destroy_certificate",
            () -> new DestroyCertificateItem(new Item.Properties().stacksTo(16)));

    /** 椅子设置器：右键餐厅里的任意方块设成椅子，手持时屏蔽方块交互。 */
    public static final RegistryObject<Item> CHAIR_SETTER = ITEMS.register("chair_setter",
            () -> new ChairSetterItem(new Item.Properties().stacksTo(1)));

    /** 顾客刷怪蛋：测试用，右键地面直接刷出一位本模组顾客（自动加入脚下这家餐厅）。 */
    public static final RegistryObject<Item> RESTAURANT_CUSTOMER_SPAWN_EGG = ITEMS.register(
            "restaurant_customer_spawn_egg",
            () -> new ForgeSpawnEggItem(ModEntities.RESTAURANT_CUSTOMER, 0xD9A066, 0x8B4513,
                    new Item.Properties()));

    private ModItems() {
    }
}
