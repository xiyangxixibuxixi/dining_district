package cn.blockforge.generated.diningdistrict.registry;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.block.CashierBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** 方块注册表。 */
public final class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, DiningDistrictMod.MOD_ID);

    /** 收银机：餐厅的收银方块，阶段 0 只做占位方块与方块实体。 */
    public static final RegistryObject<Block> CASHIER = BLOCKS.register("cashier",
            () -> new CashierBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .sound(SoundType.METAL)
                    .strength(3.5F, 6.0F)));

    private ModBlocks() {
    }
}
