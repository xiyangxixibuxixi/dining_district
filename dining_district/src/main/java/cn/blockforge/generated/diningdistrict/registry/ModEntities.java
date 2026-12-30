package cn.blockforge.generated.diningdistrict.registry;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.entity.RestaurantCustomerEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 实体类型注册表（阶段 6 重构）。
 *
 * <p>只注册本模组自己的顾客实体 {@link RestaurantCustomerEntity}；
 * 白名单里选的其他生物只作为“外观来源”记录在顾客的 {@code displayEntityId} 里，不会被直接生成或控制。</p>
 */
public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, DiningDistrictMod.MOD_ID);

    public static final RegistryObject<EntityType<RestaurantCustomerEntity>> RESTAURANT_CUSTOMER =
            ENTITY_TYPES.register(RestaurantCustomerEntity.ENTITY_NAME,
                    () -> EntityType.Builder
                            .of(RestaurantCustomerEntity::new, MobCategory.CREATURE)
                            .sized(0.6F, 1.8F)
                            .clientTrackingRange(8)
                            .updateInterval(2)
                            .build(ResourceLocation.fromNamespaceAndPath(
                                    DiningDistrictMod.MOD_ID, RestaurantCustomerEntity.ENTITY_NAME).toString()));

    private ModEntities() {
    }

    /** 注册顾客实体属性（在 mod 总线监听 EntityAttributeCreationEvent 时调用）。 */
    public static void onEntityAttributeCreation(EntityAttributeCreationEvent event) {
        event.put(RESTAURANT_CUSTOMER.get(), RestaurantCustomerEntity.createAttributes().build());
    }
}
