package cn.blockforge.generated.diningdistrict.command;

import cn.blockforge.generated.diningdistrict.data.CustomerState;
import cn.blockforge.generated.diningdistrict.data.MenuData;
import cn.blockforge.generated.diningdistrict.data.MenuEntry;
import cn.blockforge.generated.diningdistrict.data.OrderData;
import cn.blockforge.generated.diningdistrict.data.OrderItem;
import cn.blockforge.generated.diningdistrict.data.QueuePath;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import cn.blockforge.generated.diningdistrict.data.WhitelistData;
import cn.blockforge.generated.diningdistrict.logic.BuildingValidator;
import cn.blockforge.generated.diningdistrict.logic.CustomerManager;
import cn.blockforge.generated.diningdistrict.logic.CustomerDebugTracer;
import cn.blockforge.generated.diningdistrict.logic.PayoutManager;
import cn.blockforge.generated.diningdistrict.logic.RangeVisualizer;
import cn.blockforge.generated.diningdistrict.registry.ModItems;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.RegisterCommandsEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 调试命令 {@code /restaurant ...}。
 *
 * <p>阶段 1 先提供两个子命令用于验收：</p>
 * <ul>
 *     <li>{@code /restaurant info}：显示当前维度的餐厅数量（阶段 1 应为 0 个）。</li>
 *     <li>{@code /restaurant test}：用临时物品做一次白名单 / 菜单 / 订单 / 餐厅存档的 NBT 读写自检。</li>
 * </ul>
 *
 * <p>阶段 3~8 会继续加入 show / rep / clearqueue / spawn / list 等子命令。</p>
 */
public final class RestaurantCommands {
    private RestaurantCommands() {
    }

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("restaurant")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("info").executes(RestaurantCommands::info))
                        .then(Commands.literal("show")
                                .executes(ctx -> showAll(ctx))
                                .then(Commands.argument("index", IntegerArgumentType.integer(1, 1000))
                                        .executes(ctx -> showOne(ctx,
                                                IntegerArgumentType.getInteger(ctx, "index")))))
                        .then(Commands.literal("test").executes(RestaurantCommands::selfTest))
                        .then(Commands.literal("spawn")
                                .executes(ctx -> spawnCustomers(ctx, 1))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 32))
                                        .executes(ctx -> spawnCustomers(ctx,
                                                IntegerArgumentType.getInteger(ctx, "count")))))
                        .then(Commands.literal("open")
                                .then(Commands.argument("value", BoolArgumentType.bool())
                                        .executes(ctx -> setOpen(ctx,
                                                BoolArgumentType.getBool(ctx, "value")))))
                        .then(Commands.literal("check").executes(RestaurantCommands::check))
                        .then(Commands.literal("debug")
                                .then(Commands.literal("path")
                                        .then(Commands.literal("all")
                                                .executes(ctx -> debugPath(ctx, CustomerDebugTracer.Mode.ALL, null)))
                                        .then(Commands.literal("nearest")
                                                .executes(ctx -> debugPath(ctx, CustomerDebugTracer.Mode.NEAREST, null)))
                                        .then(Commands.argument("uuid", StringArgumentType.word())
                                                .executes(ctx -> debugPath(ctx, CustomerDebugTracer.Mode.SINGLE,
                                                        parseId(StringArgumentType.getString(ctx, "uuid"))))))
                                .then(Commands.literal("stop").executes(RestaurantCommands::debugStop)))
        );
    }

    // ------------------------------------------------------------------
    // /restaurant debug path <all|nearest|uuid> 与 /restaurant debug stop
    // ------------------------------------------------------------------

    @javax.annotation.Nullable
    private static UUID parseId(@javax.annotation.Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static int debugPath(CommandContext<CommandSourceStack> ctx, CustomerDebugTracer.Mode mode,
                                 @javax.annotation.Nullable UUID customerId) {
        CommandSourceStack source = ctx.getSource();
        if (mode == CustomerDebugTracer.Mode.SINGLE) {
            if (customerId == null) {
                source.sendFailure(Component.translatable(
                        "commands.dining_district.restaurant.debug.bad_uuid"));
                return 0;
            }
            if (!CustomerDebugTracer.customerExists(source, customerId)) {
                source.sendFailure(Component.translatable(
                        "commands.dining_district.restaurant.debug.not_found", customerId.toString()));
                return 0;
            }
        }
        String selector = switch (mode) {
            case ALL -> "all";
            case NEAREST -> "nearest";
            case SINGLE -> customerId == null ? "?" : customerId.toString();
        };
        boolean enabled = CustomerDebugTracer.toggle(source, mode, customerId);
        if (enabled) {
            source.sendSuccess(() -> Component.translatable(
                    "commands.dining_district.restaurant.debug.started", selector), false);
        } else {
            source.sendSuccess(() -> Component.translatable(
                    "commands.dining_district.restaurant.debug.stopped"), false);
        }
        return 1;
    }

    private static int debugStop(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean stopped = CustomerDebugTracer.stop(source);
        source.sendSuccess(() -> Component.translatable(stopped
                ? "commands.dining_district.restaurant.debug.stopped"
                : "commands.dining_district.restaurant.debug.none"), false);
        return stopped ? 1 : 0;
    }

    // ------------------------------------------------------------------
    // /restaurant check：自查为什么刷不出顾客（门 / 白名单 / 收银机 / 排队路径）
    // ------------------------------------------------------------------

    private static int check(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        RestaurantManager manager = RestaurantManager.get(level);
        List<RestaurantData> all = new ArrayList<>(manager.all());
        RestaurantData restaurant = resolveRestaurant(source, all);
        if (restaurant == null) {
            source.sendFailure(Component.translatable(
                    "commands.dining_district.restaurant.empty"));
            return 0;
        }
        // describeSpawnBlocker 会顺带强制重算排队路径，所以这里拿到的都是最新结果。
        Component blocker = CustomerManager.describeSpawnBlocker(level, manager, restaurant);
        final String openText = String.valueOf(restaurant.isOpen());
        final int customerCount = restaurant.getCustomers().size();
        final int pathCount = restaurant.getQueuePaths().size();
        source.sendSuccess(() -> Component.translatable(
                "commands.dining_district.restaurant.check.line",
                openText,
                restaurant.getDoorCount(),
                restaurant.getAllowedEntityIds().size(),
                restaurant.getCashiers().size(),
                pathCount,
                customerCount), false);
        int index = 1;
        for (QueuePath path : restaurant.getQueuePaths()) {
            final int order = index++;
            BlockPos doorCell = path.getDoorCell();
            source.sendSuccess(() -> Component.translatable(
                    "commands.dining_district.restaurant.check.path",
                    order,
                    posText(path.getDoorPos()),
                    posText(doorCell),
                    posText(path.getFinalPos()),
                    path.size()), false);
        }
        if (blocker == null) {
            source.sendSuccess(() -> Component.translatable(
                    "commands.dining_district.restaurant.check.ok"), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable(
                "commands.dining_district.restaurant.check.blocked", blocker), false);
        return 0;
    }

    private static String posText(@javax.annotation.Nullable BlockPos pos) {
        return pos == null ? "?" : pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    // ------------------------------------------------------------------
    // /restaurant spawn [count]：强制生成顾客（调试用）
    // /restaurant open <true|false>：直接设置营业状态（调试用）
    // ------------------------------------------------------------------

    private static int spawnCustomers(CommandContext<CommandSourceStack> ctx, int count) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        RestaurantManager manager = RestaurantManager.get(level);
        List<RestaurantData> all = new ArrayList<>(manager.all());
        RestaurantData restaurant = resolveRestaurant(source, all);
        if (restaurant == null) {
            source.sendFailure(Component.translatable(
                    "commands.dining_district.restaurant.empty"));
            return 0;
        }
        int spawned = CustomerManager.forceSpawn(level, manager, restaurant, count);
        if (spawned <= 0) {
            Component blocker = CustomerManager.describeSpawnBlocker(level, manager, restaurant);
            source.sendFailure(blocker == null
                    ? Component.translatable("commands.dining_district.restaurant.spawn.fail")
                    : Component.translatable(
                    "commands.dining_district.restaurant.spawn.fail_reason", blocker));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(
                "commands.dining_district.restaurant.spawn.ok", spawned), false);
        return spawned;
    }

    private static int setOpen(CommandContext<CommandSourceStack> ctx, boolean open) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        RestaurantManager manager = RestaurantManager.get(level);
        List<RestaurantData> all = new ArrayList<>(manager.all());
        RestaurantData restaurant = resolveRestaurant(source, all);
        if (restaurant == null) {
            source.sendFailure(Component.translatable(
                    "commands.dining_district.restaurant.empty"));
            return 0;
        }
        if (open) {
            int floorY = source.getEntity() == null
                    ? BuildingValidator.UNKNOWN_FLOOR_Y
                    : BuildingValidator.findFloorY(level, BlockPos.containing(source.getPosition()));
            BuildingValidator.Result validation = BuildingValidator.validateStored(level, restaurant, floorY);
            if (!validation.isSuccess()) {
                source.sendFailure(Component.translatable(
                        "commands.dining_district.restaurant.open.incomplete", validation.describeFailure()));
                return 0;
            }
        }
        restaurant.setOpen(open);
        manager.setDirty();
        int settled = open ? 0 : PayoutManager.settleRestaurant(level, restaurant);
        if (!open && settled > 0) {
            source.sendSuccess(() -> Component.translatable(
                    "commands.dining_district.restaurant.open.set_off_settled", settled), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable(open
                ? "commands.dining_district.restaurant.open.set_on"
                : "commands.dining_district.restaurant.open.set_off"), false);
        return 1;
    }

    /** 优先用命令执行者所在的餐厅，其次用执行坐标所在的餐厅，最后退到第一家。 */
    @javax.annotation.Nullable
    private static RestaurantData resolveRestaurant(CommandSourceStack source, List<RestaurantData> all) {
        if (all.isEmpty()) {
            return null;
        }
        RestaurantManager manager = RestaurantManager.get(source.getLevel());
        if (source.getEntity() != null) {
            RestaurantData nearEntity = manager.findNearestContaining(source.getEntity().blockPosition());
            if (nearEntity != null) {
                return nearEntity;
            }
        }
        RestaurantData nearPos = manager.findNearestContaining(BlockPos.containing(source.getPosition()));
        if (nearPos != null) {
            return nearPos;
        }
        return all.get(0);
    }

    // ------------------------------------------------------------------
    // /restaurant show [index]：用粒子 + 聊天文字显示经营范围 AABB
    // ------------------------------------------------------------------

    private static int showAll(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        RestaurantManager manager = RestaurantManager.get(level);
        List<RestaurantData> all = new ArrayList<>(manager.all());
        if (all.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(
                    "commands.dining_district.restaurant.empty"), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(
                "commands.dining_district.restaurant.show.header", all.size()), false);
        for (int i = 0; i < all.size(); i++) {
            RestaurantData data = all.get(i);
            final int index = i + 1;
            sendShowLine(source, index, data);
            // 用粒子把这个范围描出来（默认 10 秒）。
            RangeVisualizer.show(level, data);
        }
        return all.size();
    }

    private static int showOne(CommandContext<CommandSourceStack> ctx, int index) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        List<RestaurantData> all = new ArrayList<>(RestaurantManager.get(level).all());
        if (index < 1 || index > all.size()) {
            source.sendFailure(Component.translatable(
                    "commands.dining_district.restaurant.show.not_found", index, all.size()));
            return 0;
        }
        RestaurantData data = all.get(index - 1);
        source.sendSuccess(() -> Component.translatable(
                "commands.dining_district.restaurant.show.header", 1), false);
        sendShowLine(source, index, data);
        RangeVisualizer.show(level, data);
        return 1;
    }

    private static void sendShowLine(CommandSourceStack source, int index, RestaurantData data) {
        BlockPos min = data.getMin();
        BlockPos max = data.getMax();
        if (min == null || max == null) {
            source.sendSuccess(() -> Component.translatable(
                    "commands.dining_district.restaurant.show.no_range", index), false);
            return;
        }
        Supplier<Component> line = () -> Component.translatable(
                "commands.dining_district.restaurant.show.line",
                index,
                data.getId().toString(),
                min.getX(), min.getY(), min.getZ(),
                max.getX(), max.getY(), max.getZ(),
                data.getRoof().size(),
                data.getDoorCount(),
                data.getReputation());
        source.sendSuccess(line, false);
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        RestaurantManager manager = RestaurantManager.get(level);

        source.sendSuccess(() -> Component.translatable(
                "commands.dining_district.restaurant.info", manager.size()), false);

        for (RestaurantData data : manager.all()) {
            Component line = Component.translatable(
                    "commands.dining_district.restaurant.info.line",
                    data.getId().toString(),
                    String.valueOf(data.getOwner()),
                    data.getReputation(),
                    data.getDoorCount());
            source.sendSuccess(() -> line, false);
        }
        return manager.size();
    }

    private static int selfTest(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        List<String> failures = runSelfTest();
        if (failures.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(
                    "commands.dining_district.restaurant.test.ok"), false);
            return 1;
        }
        Component message = Component.translatable(
                "commands.dining_district.restaurant.test.fail", String.join("；", failures));
        source.sendSuccess(() -> message, false);
        return 0;
    }

    /** 对阶段 1 的所有数据模型做一次纯内存读写自检，返回失败原因列表。 */
    private static List<String> runSelfTest() {
        List<String> failures = new ArrayList<>();
        ResourceLocation pig = ResourceLocation.fromNamespaceAndPath("minecraft", "pig");
        ResourceLocation goblin = ResourceLocation.fromNamespaceAndPath("modid", "goblin");
        ResourceLocation beef = ResourceLocation.fromNamespaceAndPath("minecraft", "cooked_beef");

        // 1) 白名单道具 NBT
        ItemStack whitelist = new ItemStack(ModItems.WHITELIST.get());
        WhitelistData.write(whitelist, List.of(pig, goblin));
        List<ResourceLocation> whitelistBack = WhitelistData.read(whitelist);
        if (!whitelistBack.equals(List.of(pig, goblin))) {
            failures.add("白名单读写不一致：" + whitelistBack);
        }
        WhitelistData.set(whitelist, pig, false);
        if (WhitelistData.contains(whitelist, pig) || !WhitelistData.contains(whitelist, goblin)) {
            failures.add("白名单取消勾选失败：" + WhitelistData.read(whitelist));
        }

        // 2) 菜单道具 NBT
        ItemStack menu = new ItemStack(ModItems.MENU.get());
        MenuData.write(menu, List.of(new MenuEntry(beef, 8, 12, true)));
        List<MenuEntry> menuBack = MenuData.read(menu);
        if (menuBack.size() != 1
                || !beef.equals(menuBack.get(0).getFood())
                || menuBack.get(0).getBase() != 8
                || menuBack.get(0).getPrice() != 12
                || !menuBack.get(0).isEnabled()) {
            failures.add("菜单读写不一致：" + menuBack);
        }
        MenuData.setPrice(menu, beef, 15);
        MenuData.setEnabled(menu, beef, false);
        List<MenuEntry> menuAfter = MenuData.read(menu);
        if (menuAfter.size() != 1 || menuAfter.get(0).getPrice() != 15 || menuAfter.get(0).isEnabled()) {
            failures.add("菜单调价或开关失败：" + menuAfter);
        }
        if (MenuData.baseValueOf(beef) != 8) {
            failures.add("cooked_beef 饱食度应为 8，实际 " + MenuData.baseValueOf(beef));
        }

        // 3) 订单 NBT
        OrderData order = new OrderData();
        order.add(new OrderItem(beef, 15, 8, 2));
        order.getItems().get(0).deliverOne();
        CompoundTag orderTag = new CompoundTag();
        orderTag.put(OrderData.TAG_ORDER, order.saveList());
        List<OrderItem> orderBack = OrderData.loadList(orderTag);
        if (orderBack.size() != 1
                || orderBack.get(0).getNeed() != 2
                || orderBack.get(0).getDelivered() != 1
                || orderBack.get(0).getRemaining() != 1) {
            failures.add("订单读写不一致：" + orderBack);
        }
        if (order.getTotalPrice() != 30) {
            failures.add("订单总价应为 30，实际 " + order.getTotalPrice());
        }

        // 4) 餐厅数据 + SavedData 存取
        UUID restaurantId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID ownerId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID customerId = UUID.fromString("00000000-0000-0000-0000-000000000003");
        RestaurantData restaurant = new RestaurantData(restaurantId, ownerId,
                new BlockPos(0, 60, 0), new BlockPos(10, 70, 10));
        restaurant.setReputation(35);
        restaurant.addDoor(new BlockPos(1, 60, 1));
        restaurant.addDoor(new BlockPos(2, 60, 2));
        if (restaurant.addDoor(new BlockPos(3, 60, 3))) {
            failures.add("门数量上限未生效（应最多 2 个）");
        }
        // 两层屋顶 + 椅子 + 累计积分，验证新字段也能原样存取。
        restaurant.setRoof(List.of(new BlockPos(5, 69, 5), new BlockPos(5, 74, 5)), List.of(69, 74));
        restaurant.addChair(new BlockPos(6, 60, 6));
        restaurant.setTotalEarned(20000);
        restaurant.addCashier(new BlockPos(4, 61, 4));
        restaurant.setMenu(List.of(new MenuEntry(beef, 8, 12, true)));
        restaurant.setAllowedEntityIds(List.of(pig));
        restaurant.occupySeat(new BlockPos(6, 60, 6), customerId);
        restaurant.addCustomer(customerId);
        restaurant.setSpawnCooldown(7);
        restaurant.setOpen(true);
        // 阶段 6：排队路径缓存 + 等待点占用存取
        QueuePath testPath = new QueuePath(
                new BlockPos(1, 60, 1),
                new BlockPos(4, 61, 4),
                List.of(new BlockPos(1, 60, 1), new BlockPos(2, 60, 1),
                        new BlockPos(3, 60, 1), new BlockPos(4, 61, 3)));
        restaurant.setQueuePaths(List.of(testPath));
        restaurant.occupyWaitPoint(new BlockPos(1, 60, 1), customerId);

        RestaurantManager manager = new RestaurantManager();
        manager.add(restaurant);
        CompoundTag managerSaved = manager.save(new CompoundTag());
        RestaurantManager restored = RestaurantManager.load(managerSaved);
        RestaurantData loaded = restored.get(restaurantId);
        if (restored.size() != 1 || loaded == null
                || !ownerId.equals(loaded.getOwner())
                || loaded.getReputation() != 35
                || loaded.getDoorCount() != 2
                || !loaded.getDoors().contains(new BlockPos(2, 60, 2))
                || loaded.getRoof().size() != 2
                || !loaded.getRoof().contains(new BlockPos(5, 69, 5))
                || !loaded.getRoof().contains(new BlockPos(5, 74, 5))
                || loaded.getFloorCount() != 2
                || loaded.getRoofLayers().size() != 2
                || loaded.getTotalEarned() != 20000
                || !loaded.isChair(new BlockPos(6, 60, 6))
                || loaded.getCashiers().size() != 1
                || !loaded.getCashiers().contains(new BlockPos(4, 61, 4))
                || loaded.getMenu().size() != 1
                || loaded.getMenu().get(0).getPrice() != 12
                || loaded.getAllowedEntityIds().size() != 1
                || !loaded.getAllowedEntityIds().contains(pig)
                || !customerId.equals(loaded.getSeatUser(new BlockPos(6, 60, 6)))
                || !loaded.getCustomers().contains(customerId)
                || loaded.getSpawnCooldown() != 7
                || !loaded.isOpen()
                || loaded.getQueuePaths().size() != 1
                || loaded.getQueuePaths().get(0).size() != 4
                || !loaded.getQueuePaths().get(0).getFinalPos().equals(new BlockPos(4, 61, 3))
                || !customerId.equals(loaded.getWaitPointOccupants().get(new BlockPos(1, 60, 1)))
                || loaded.countOccupantsForCashier(new BlockPos(4, 61, 4)) != 1
                || !loaded.containsPos(new BlockPos(5, 65, 5))
                || loaded.containsPos(new BlockPos(99, 65, 99))
                || restored.findNearestContaining(new BlockPos(5, 65, 5)) == null) {
            failures.add("餐厅存档读写不一致");
        } else {
            // 4b) 阶段 3：范围重叠检测与“门查找”
            if (restored.findWithDoor(new BlockPos(2, 60, 2)) != loaded) {
                failures.add("按门坐标查找餐厅失败");
            }
            if (restored.findWithDoor(new BlockPos(9, 60, 9)) != null) {
                failures.add("非门坐标不应查找到餐厅");
            }
            if (restored.findOverlapping(new BlockPos(5, 60, 5), new BlockPos(15, 70, 15), null) != loaded) {
                failures.add("经营范围重叠检测未生效");
            }
            if (restored.findOverlapping(new BlockPos(5, 60, 5), new BlockPos(15, 70, 15), restaurantId) != null) {
                failures.add("排除自己后的重叠检测不应命中");
            }
            if (restored.findOverlapping(new BlockPos(50, 60, 50), new BlockPos(60, 70, 60), null) != null) {
                failures.add("不相交的范围不应判定重叠");
            }
        }

        // 4c) 声望跟着餐厅走：同一个玩家名下两家餐厅各自存自己的声望和溢出声望
        UUID secondId = UUID.fromString("00000000-0000-0000-0000-000000000004");
        RestaurantData second = new RestaurantData(secondId, ownerId,
                new BlockPos(50, 60, 50), new BlockPos(60, 70, 60));
        second.setReputation(70);
        second.setOverflowReputation(12);
        RestaurantManager twoRestaurants = new RestaurantManager();
        twoRestaurants.add(restaurant);
        twoRestaurants.add(second);
        RestaurantManager twoRestored = RestaurantManager.load(twoRestaurants.save(new CompoundTag()));
        RestaurantData loadedFirst = twoRestored.get(restaurantId);
        RestaurantData loadedSecond = twoRestored.get(secondId);
        if (twoRestored.size() != 2 || loadedFirst == null || loadedSecond == null
                || !ownerId.equals(loadedSecond.getOwner())
                || loadedFirst.getReputation() != 35
                || loadedFirst.getOverflowReputation() != 0
                || loadedSecond.getReputation() != 70
                || loadedSecond.getOverflowReputation() != 12) {
            failures.add("同一玩家的两家餐厅没有各自独立保存声望");
        }

        // 5) 顾客状态枚举
        for (CustomerState state : CustomerState.values()) {
            if (CustomerState.byName(state.name(), null) != state) {
                failures.add("顾客状态解析失败：" + state);
                break;
            }
        }

        return failures;
    }
}
