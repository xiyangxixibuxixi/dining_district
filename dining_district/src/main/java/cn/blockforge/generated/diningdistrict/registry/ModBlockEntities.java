package cn.blockforge.generated.diningdistrict.registry;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** 方块实体类型注册表。 */
public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, DiningDistrictMod.MOD_ID);

    public static final RegistryObject<BlockEntityType<CashierBlockEntity>> CASHIER =
            BLOCK_ENTITIES.register("cashier",
                    () -> BlockEntityType.Builder.of(CashierBlockEntity::new, ModBlocks.CASHIER.get())
                            .build(null));

    private ModBlockEntities() {
    }
}
