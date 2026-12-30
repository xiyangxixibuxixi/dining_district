package cn.blockforge.generated.diningdistrict;

import cn.blockforge.generated.diningdistrict.command.RestaurantCommands;
import cn.blockforge.generated.diningdistrict.event.CommonEvents;
import cn.blockforge.generated.diningdistrict.logic.CustomerDebugTracer;
import cn.blockforge.generated.diningdistrict.logic.RangeVisualizer;
import cn.blockforge.generated.diningdistrict.network.ModNetwork;
import cn.blockforge.generated.diningdistrict.registry.ModBlockEntities;
import cn.blockforge.generated.diningdistrict.registry.ModBlocks;
import cn.blockforge.generated.diningdistrict.registry.ModConfig;
import cn.blockforge.generated.diningdistrict.registry.ModCreativeTab;
import cn.blockforge.generated.diningdistrict.registry.ModEntities;
import cn.blockforge.generated.diningdistrict.registry.ModItems;
import cn.blockforge.generated.diningdistrict.registry.ModMenus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 餐厅经营模组入口（Minecraft 1.20.1 / Forge 47.4.0）。
 *
 * <p>阶段 0 完成工程骨架与注册；阶段 1 加入数据模型、8 个网络包与调试命令。
 * 所有游戏状态遵循“服务端权威、客户端只负责界面与请求包”的原则。</p>
 */
@Mod(DiningDistrictMod.MOD_ID)
public final class DiningDistrictMod {
    public static final String MOD_ID = "dining_district";
    public static final Logger LOGGER = LoggerFactory.getLogger("dining_district");

    public DiningDistrictMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();

        // 注册表：先方块，再物品（收银机物品是方块物品）。
        ModBlocks.BLOCKS.register(modBus);
        ModItems.ITEMS.register(modBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modBus);
        ModMenus.MENUS.register(modBus);
        // 实体：本模组专属的顾客实体（阶段 6 重构）。
        ModEntities.ENTITY_TYPES.register(modBus);
        modBus.addListener(ModEntities::onEntityAttributeCreation);

        // 创造模式物品栏：把本模组道具放进原版“工具与实用物品”栏。
        modBus.addListener(ModCreativeTab::onBuildContents);

        // 服务端配置（世界存档目录下的 serverconfig）。
        ModConfig.register(ModLoadingContext.get());

        // 网络通道：阶段 1 注册全部消息包（处理器先做最小校验/日志）。
        ModNetwork.register();

        // 调试命令 /restaurant info、/restaurant show、/restaurant test。
        MinecraftForge.EVENT_BUS.addListener(RestaurantCommands::onRegisterCommands);

        // 经营范围粒子可视化（/restaurant show 与开店成功时用）。
        MinecraftForge.EVENT_BUS.addListener(RangeVisualizer::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(RangeVisualizer::onServerStopped);

        // 顾客路径调试追踪（/restaurant debug path ...，纯显示、不改玩法）。
        MinecraftForge.EVENT_BUS.addListener(CustomerDebugTracer::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(CustomerDebugTracer::onServerStopped);

        // 阶段 6：顾客刷新、排队状态机，以及右键顾客打开点单界面。
        MinecraftForge.EVENT_BUS.addListener(CommonEvents::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(CommonEvents::onEntityInteract);
        // 玩家进服同步矿石价值表（菜单 / 收银机界面显示每个矿石值多少积分）。
        MinecraftForge.EVENT_BUS.addListener(CommonEvents::onPlayerLoggedIn);
    }
}
