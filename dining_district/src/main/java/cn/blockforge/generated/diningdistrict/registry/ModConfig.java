package cn.blockforge.generated.diningdistrict.registry;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig.Type;

import java.util.List;

/**
 * 餐厅经营模组配置。阶段 0 先把所有可调项定义好，
 * 后续阶段直接读取这些字段，改配置文件即可生效。
 */
public final class ModConfig {
    public static final ForgeConfigSpec SPEC;

    // 餐厅范围 / 屋顶扫描
    public static final ForgeConfigSpec.IntValue ROOF_MIN_BLOCKS;
    public static final ForgeConfigSpec.IntValue ROOF_MAX_BLOCKS;
    public static final ForgeConfigSpec.IntValue ROOF_SCAN_HEIGHT;
    public static final ForgeConfigSpec.IntValue TERRITORY_HEIGHT;
    public static final ForgeConfigSpec.IntValue WALL_MIN_SIDES;

    // 排队
    public static final ForgeConfigSpec.DoubleValue QUEUE_SPACING;

    // 路径与等待点队列（阶段 6 重构）
    public static final ForgeConfigSpec.IntValue MAX_CASHIER_HEIGHT_DIFFERENCE;
    public static final ForgeConfigSpec.DoubleValue PATH_ARRIVE_TOLERANCE;
    public static final ForgeConfigSpec.IntValue PATH_STUCK_TICKS;
    public static final ForgeConfigSpec.IntValue PATH_STUCK_RETRY_LIMIT;
    public static final ForgeConfigSpec.IntValue PATH_MAX_VISITED_NODES;
    public static final ForgeConfigSpec.IntValue PATH_RECHECK_INTERVAL;
    public static final ForgeConfigSpec.DoubleValue CUSTOMER_MOVE_SPEED;

    // 顾客时长
    public static final ForgeConfigSpec.IntValue WAIT_TICKS;
    public static final ForgeConfigSpec.IntValue WAIT_TICKS_PER_PORTION;
    public static final ForgeConfigSpec.IntValue EAT_TICKS;
    public static final ForgeConfigSpec.IntValue EAT_TICKS_PER_PORTION;
    public static final ForgeConfigSpec.IntValue SEAT_WAIT_TICKS;

    // 声望
    public static final ForgeConfigSpec.IntValue REP_MIN;
    public static final ForgeConfigSpec.IntValue REP_MAX;
    public static final ForgeConfigSpec.IntValue REP_INITIAL;
    public static final ForgeConfigSpec.IntValue REP_COMPLETE_BASE;
    public static final ForgeConfigSpec.DoubleValue PRICE_REP_FACTOR;
    public static final ForgeConfigSpec.IntValue REP_FAIL_PENALTY;
    public static final ForgeConfigSpec.IntValue REP_HURT_PENALTY;
    public static final ForgeConfigSpec.DoubleValue OVERFLOW_CHANCE_PER_POINT;
    public static final ForgeConfigSpec.DoubleValue OVERFLOW_CHANCE_MAX;
    public static final ForgeConfigSpec.IntValue SPECIAL_ORDER_MULTIPLIER_MIN;
    public static final ForgeConfigSpec.IntValue SPECIAL_ORDER_MULTIPLIER_MAX;

    // 顾客刷新
    public static final ForgeConfigSpec.IntValue SPAWN_INTERVAL_TICKS;
    public static final ForgeConfigSpec.DoubleValue SPAWN_CHANCE_MIN;
    public static final ForgeConfigSpec.DoubleValue SPAWN_CHANCE_MAX;
    public static final ForgeConfigSpec.IntValue MAX_SPAWNS_PER_CYCLE;
    public static final ForgeConfigSpec.IntValue MAX_CUSTOMERS;

    // 订单
    public static final ForgeConfigSpec.IntValue ORDER_MIN_DISHES;
    public static final ForgeConfigSpec.IntValue ORDER_MAX_DISHES;

    // 矿物报酬换算
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> MINERAL_VALUES;
    public static final ForgeConfigSpec.ConfigValue<String> FALLBACK_MINERAL;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("餐厅经营范围与屋顶扫描").push("restaurant");
        ROOF_MIN_BLOCKS = builder
                .comment("营业执照扫描屋顶时，屋顶方块连通数至少要达到这个数才算成功（最低 45 块）")
                .defineInRange("roofMinBlocks", 45, 45, 4096);
        ROOF_MAX_BLOCKS = builder
                .comment("屋顶扫描连通方块数上限，超过就停止，防止卡顿")
                .defineInRange("roofMaxBlocks", 2048, 1, 65536);
        ROOF_SCAN_HEIGHT = builder
                .comment("从玩家位置向上最多找多少格来找屋顶")
                .defineInRange("roofScanHeight", 16, 1, 128);
        TERRITORY_HEIGHT = builder
                .comment("经营范围从屋顶向下延伸的格数")
                .defineInRange("territoryHeight", 6, 1, 64);
        WALL_MIN_SIDES = builder
                .comment("餐厅四周至少要有几面合格的墙才能创建 / 开业（每面墙最多允许 3/5 的格子空缺，只能在 3~4 之间）")
                .defineInRange("wallMinSides", 3, 3, 4);
        QUEUE_SPACING = builder
                .comment("顾客排队时彼此间隔的格数（旧版自由排队保留项；新版按方块等待点排队，固定间隔 1 格）")
                .defineInRange("queueSpacing", 1.0D, 0.5D, 8.0D);
        builder.pop();

        builder.comment("顾客路径与等待点队列（阶段 6 重构）").push("queue_path");
        MAX_CASHIER_HEIGHT_DIFFERENCE = builder
                .comment("门与收银机垂直高差超过这个格数时，该收银机不参与排队路径")
                .defineInRange("maxCashierHeightDifference", 3, 0, 16);
        PATH_ARRIVE_TOLERANCE = builder
                .comment("顾客判定“已到达等待点”的水平距离容差（格）")
                .defineInRange("pathArriveTolerance", 0.6D, 0.1D, 2.0D);
        PATH_STUCK_TICKS = builder
                .comment("顾客多久没有靠近目标就判定卡住并重新寻路（20 tick = 1 秒）")
                .defineInRange("pathStuckTicks", 100, 20, 2400);
        PATH_STUCK_RETRY_LIMIT = builder
                .comment("连续寻路/卡住失败超过这个次数就释放等待点并按离开处理")
                .defineInRange("pathStuckRetryLimit", 2, 0, 10);
        PATH_MAX_VISITED_NODES = builder
                .comment("BFS 算路径时最多访问多少个方块，防止范围太大卡住服务器")
                .defineInRange("pathMaxVisitedNodes", 4096, 64, 65536);
        PATH_RECHECK_INTERVAL = builder
                .comment("每隔多少 tick 校验一次缓存的排队路径是否被挡住")
                .defineInRange("pathRecheckInterval", 20, 1, 1200);
        CUSTOMER_MOVE_SPEED = builder
                .comment("顾客走向等待点时的移动速度倍率")
                .defineInRange("customerMoveSpeed", 1.0D, 0.1D, 4.0D);
        builder.pop();

        builder.comment("顾客等待与进食时长").push("customer");
        WAIT_TICKS = builder
                .comment("顾客等待的基础时长（20 tick = 1 秒），最少 3 分钟；份量超过 1 份时再按下面一项累加。"
                        + "倒计时从顾客开始排队那一刻就走，排队、点单、找座位、等上菜共用这一份时间")
                .defineInRange("waitTicks", 3600, 3600, 24000);
        WAIT_TICKS_PER_PORTION = builder
                .comment("订单每多 1 份，顾客等待的时间再延长多少（20 tick = 1 秒，默认 500 = 25 秒）")
                .defineInRange("waitTicksPerPortion", 500, 0, 12000);
        EAT_TICKS = builder
                .comment("顾客进食的基础时长（20 tick = 1 秒）")
                .defineInRange("eatTicks", 100, 20, 24000);
        EAT_TICKS_PER_PORTION = builder
                .comment("订单每 1 份菜，顾客进食时间再延长多少（20 tick = 1 秒，默认 40 = 2 秒）")
                .defineInRange("eatTicksPerPortion", 40, 0, 6000);
        SEAT_WAIT_TICKS = builder
                .comment("点了单却一直找不到空座位时，顾客最多原地等多久（20 tick = 1 秒），最少 3 分钟，超时生气离开")
                .defineInRange("seatWaitTicks", 3600, 3600, 24000);
        builder.pop();

        builder.comment("餐厅声望").push("reputation");
        REP_MIN = builder.comment("声望下限").defineInRange("repMin", 0, 0, 10000);
        REP_MAX = builder.comment("声望上限").defineInRange("repMax", 100, 1, 10000);
        REP_INITIAL = builder.comment("新餐厅初始声望").defineInRange("repInitial", 20, 0, 10000);
        REP_COMPLETE_BASE = builder
                .comment("完成订单的基础声望奖励")
                .defineInRange("repCompleteBase", 5, 0, 1000);
        PRICE_REP_FACTOR = builder
                .comment("售价与基础价值差额对声望的修正系数")
                .defineInRange("priceRepFactor", 0.2D, 0.0D, 10.0D);
        REP_FAIL_PENALTY = builder
                .comment("顾客等不到菜生气离开时扣除的声望")
                .defineInRange("repFailPenalty", 8, 0, 1000);
        REP_HURT_PENALTY = builder
                .comment("顾客在店里受伤时每次扣除的声望（1 秒内多次受伤只扣一次）")
                .defineInRange("repHurtPenalty", 5, 0, 1000);
        OVERFLOW_CHANCE_PER_POINT = builder
                .comment("声望达到上限后，每 1 点溢出声望转化成多少特殊顾客概率（0.01 = 1%）")
                .defineInRange("overflowChancePerPoint", 0.01D, 0.0D, 1.0D);
        OVERFLOW_CHANCE_MAX = builder
                .comment("溢出声望积累出的特殊顾客概率上限（1.0 = 100%，达到后下一位顾客必定是特殊顾客）")
                .defineInRange("overflowChanceMax", 1.0D, 0.0D, 1.0D);
        SPECIAL_ORDER_MULTIPLIER_MIN = builder
                .comment("特殊顾客点单份量最少是原来的几倍")
                .defineInRange("specialOrderMultiplierMin", 3, 1, 16);
        SPECIAL_ORDER_MULTIPLIER_MAX = builder
                .comment("特殊顾客点单份量最多是原来的几倍（不能小于最小值）")
                .defineInRange("specialOrderMultiplierMax", 5, 1, 16);
        builder.pop();

        builder.comment("顾客刷新").push("spawn");
        SPAWN_INTERVAL_TICKS = builder
                .comment("每隔多少 tick 尝试刷新一次顾客")
                .defineInRange("spawnIntervalTicks", 100, 20, 24000);
        SPAWN_CHANCE_MIN = builder
                .comment("声望最低时的刷新概率")
                .defineInRange("spawnChanceMin", 0.1D, 0.0D, 1.0D);
        SPAWN_CHANCE_MAX = builder
                .comment("声望最高时的刷新概率")
                .defineInRange("spawnChanceMax", 0.8D, 0.0D, 1.0D);
        MAX_SPAWNS_PER_CYCLE = builder
                .comment("每次刷新周期最多生成几个顾客")
                .defineInRange("maxSpawnsPerCycle", 2, 1, 16);
        MAX_CUSTOMERS = builder
                .comment("同一餐厅同时在场的顾客上限")
                .defineInRange("maxCustomers", 8, 1, 64);
        builder.pop();

        builder.comment("订单").push("order");
        ORDER_MIN_DISHES = builder
                .comment("一张订单最少包含几道菜")
                .defineInRange("orderMinDishes", 1, 1, 16);
        ORDER_MAX_DISHES = builder
                .comment("一张订单最多包含几道菜")
                .defineInRange("orderMaxDishes", 3, 1, 16);
        builder.pop();

        builder.comment("矿物报酬换算").push("payout");
        MINERAL_VALUES = builder
                .comment("矿物价值表，格式为 物品ID=价值，例如 minecraft:emerald=10")
                .defineList("mineralValues",
                        List.of("minecraft:emerald=10", "minecraft:gold_ingot=4", "minecraft:iron_ingot=1"),
                        value -> value instanceof String s && s.contains("="));
        FALLBACK_MINERAL = builder
                .comment("收银机没有配置任何可接受矿物时，默认用这个物品支付报酬")
                .define("fallbackMineral", "minecraft:emerald");
        builder.pop();

        SPEC = builder.build();
    }

    private ModConfig() {
    }

    public static void register(ModLoadingContext context) {
        context.registerConfig(Type.SERVER, SPEC);
    }
}
