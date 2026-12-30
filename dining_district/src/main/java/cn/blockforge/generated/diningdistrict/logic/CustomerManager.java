package cn.blockforge.generated.diningdistrict.logic;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.data.CustomerState;
import cn.blockforge.generated.diningdistrict.data.MenuEntry;
import cn.blockforge.generated.diningdistrict.data.OrderData;
import cn.blockforge.generated.diningdistrict.data.OrderItem;
import cn.blockforge.generated.diningdistrict.data.QueuePath;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import cn.blockforge.generated.diningdistrict.entity.RestaurantCustomerEntity;
import cn.blockforge.generated.diningdistrict.network.S2COpenScreenPacket;
import cn.blockforge.generated.diningdistrict.network.S2COrderPreviewPacket;
import cn.blockforge.generated.diningdistrict.registry.ModConfig;
import cn.blockforge.generated.diningdistrict.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 顾客生成、路径排队与完整服务流程（阶段 6 重构 + 阶段 7 找座位与上菜）。
 *
 * <p>整个生命周期：</p>
 * <ol>
 *     <li><b>只生成自己的顾客实体</b>：白名单里的实体类型只作为外观来源写进 {@code displayEntityId}。</li>
 *     <li><b>路径缓存与等待点排队</b>：{@link QueuePathFinder} 算出“门 → 收银机最终路径点”的等待点队列，
 *     顾客从门开始连续排队，队首才能点单（详见 {@code QueuePath} / {@code QueuePathFinder}）。</li>
 *     <li><b>找座位</b>（{@link CustomerState#FIND_SEAT}）：点单确认后释放排队位置，去经营范围内找
 *     闲置的椅子（被椅子设置器登记过、且顾客走得到的方块）坐下（{@link SeatFinder}）；
 *     找不到就原地等，并把这台收银机标记为“阻塞新点单”。</li>
 *     <li><b>等待上菜</b>（{@link CustomerState#WAIT_FOOD}）：玩家拿着他点的菜右键提交，服务端扣物品、
 *     记录已交份数；头顶显示还剩几份和剩余等待秒数。超时没上齐就生气离开并扣声望。</li>
 *     <li><b>进食与结算</b>（{@link CustomerState#EATING}）：上齐后进入进食倒计时，吃完由
 *     {@link PayoutManager} 把售价换算成矿物塞进收银机并调整声望。</li>
 *     <li><b>离开</b>（LEAVING_HAPPY / LEAVING_ANGRY）：走向最近的门，走到或超时后移除。</li>
 * </ol>
 */
public final class CustomerManager {
    /** 玩家右键顾客的最远交互距离（平方）。 */
    public static final double INTERACT_DISTANCE_SQR = 6.0D * 6.0D;

    /** 每隔多少 tick 重新寻路一次。 */
    private static final int REPATH_INTERVAL = 20;
    /** 每隔多少 tick 刷新一次头顶名字。 */
    private static final int NAME_INTERVAL = 10;
    /** 每隔多少 tick 找一次空座位（没座位时不至于每 tick 都扫一遍餐厅）。 */
    private static final int SEAT_SEARCH_INTERVAL = 20;
    /** 顾客走到座位多近就算到了（水平距离平方，约 1.2 格）。 */
    private static final double SEAT_ARRIVE_DIST_SQR = 1.2D * 1.2D;
    /** 离开时最多走多少 tick（30 秒），走不到门就挪到门口再移除，免得堵在店里。 */
    private static final int LEAVE_TIMEOUT_TICKS = 600;
    /** 离开时走到离门口多近算“到门口了”（水平距离平方，约 1.2 格）。 */
    private static final double LEAVE_ARRIVE_DIST_SQR = 1.2D * 1.2D;
    /** 等待倒计时剩多少 tick 时提醒（60 秒）：放粒子 + 播原版村民拒绝音效。 */
    private static final int COUNTDOWN_WARN_TICKS = 60 * 20;

    private CustomerManager() {
    }

    // ------------------------------------------------------------------
    // 服务端 tick 入口
    // ------------------------------------------------------------------

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            tickLevel(level);
        }
    }

    private static void tickLevel(ServerLevel level) {
        RestaurantManager manager = RestaurantManager.get(level);
        if (manager.size() == 0) {
            return;
        }
        // 复制一份列表，避免 tick 过程中餐厅集合被改动导致并发修改异常。
        List<RestaurantData> restaurants = new ArrayList<>(manager.all());
        for (RestaurantData restaurant : restaurants) {
            ensurePaths(level, restaurant, manager);
            tickCustomers(level, manager, restaurant);
            tickSpawning(level, manager, restaurant);
        }
    }

    // ------------------------------------------------------------------
    // 路径缓存：计算 / 校验 / 清理失效等待点
    // ------------------------------------------------------------------

    private static void ensurePaths(ServerLevel level, RestaurantData restaurant, RestaurantManager manager) {
        boolean hasCustomers = !restaurant.getCustomers().isEmpty();
        // 打烊且店里没人时先不算路径，等开门或有人再算，省得空转。
        if (!restaurant.isOpen() && !hasCustomers && restaurant.arePathsDirty()) {
            return;
        }
        // 门或收银机所在区块没加载：保持“待重算”，等加载回来再处理。
        if (!QueuePathFinder.arePathAreasLoaded(level, restaurant)) {
            return;
        }
        long now = level.getGameTime();
        boolean dirty = restaurant.arePathsDirty();
        int interval = Math.max(1, ModConfig.PATH_RECHECK_INTERVAL.get());
        if (!dirty && now - restaurant.getLastPathValidateTick() >= interval) {
            restaurant.setLastPathValidateTick(now);
            // 定期校验缓存路径是否被新放的方块挡住、收银机是否还在。
            if (!QueuePathFinder.validatePaths(level, restaurant)) {
                restaurant.markPathsDirty();
                dirty = true;
            }
        }
        if (!dirty) {
            return;
        }
        List<QueuePath> paths = QueuePathFinder.computePaths(level, restaurant);
        Set<BlockPos> validCells = new HashSet<>();
        for (QueuePath path : paths) {
            validCells.addAll(path.getWaitPoints());
        }
        restaurant.retainWaitPoints(validCells);
        restaurant.setQueuePaths(paths);
        restaurant.clearPathsDirty();
        restaurant.setLastPathValidateTick(now);
        manager.setDirty();
    }

    // ------------------------------------------------------------------
    // 顾客总调度：按状态分派
    // ------------------------------------------------------------------

    private static void tickCustomers(ServerLevel level, RestaurantManager manager, RestaurantData restaurant) {
        List<UUID> ids = new ArrayList<>(restaurant.getCustomers());
        boolean dirty = false;
        for (UUID customerId : ids) {
            Entity entity = level.getEntity(customerId);
            if (entity == null) {
                // 实体所在的区块可能暂时没加载，先保留记录，等加载回来接着跑。
                continue;
            }
            if (!(entity instanceof RestaurantCustomerEntity customer)) {
                // 旧存档里挂在任意生物上的顾客数据：清掉并移出名单，生物恢复成普通生物。
                cleanupLegacyCustomer(restaurant, entity, customerId);
                dirty = true;
                continue;
            }
            if (!customer.isAlive()) {
                cleanupCustomer(restaurant, customerId);
                dirty = true;
                continue;
            }
            tickCustomer(level, manager, restaurant, customer);
        }
        // 清掉属于已不在餐厅名单里的顾客的占用记录，避免等待点被幽灵占用。
        Iterator<Map.Entry<BlockPos, UUID>> iterator =
                restaurant.getWaitPointOccupants().entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, UUID> entry = iterator.next();
            UUID id = entry.getValue();
            if (id == null || !restaurant.getCustomers().contains(id)) {
                iterator.remove();
                dirty = true;
            }
        }
        // 清掉失效座位：主人已经不在名单里，或者座位方块被拆/换成别的方块。
        Iterator<Map.Entry<BlockPos, UUID>> seatIterator = restaurant.getSeats().entrySet().iterator();
        while (seatIterator.hasNext()) {
            Map.Entry<BlockPos, UUID> entry = seatIterator.next();
            UUID owner = entry.getValue();
            if (owner == null || !restaurant.getCustomers().contains(owner)
                    || !SeatFinder.isSeatStillValid(level, restaurant, entry.getKey())) {
                seatIterator.remove();
                dirty = true;
            }
        }
        // 有顾客“点了单但没座位”时，把这台收银机标记成阻塞新点单，有座位后自动解除。
        if (refreshCashierBlocked(level, restaurant)) {
            dirty = true;
        }
        if (dirty) {
            manager.setDirty();
        }
    }

    private static void tickCustomer(ServerLevel level, RestaurantManager manager,
                                     RestaurantData restaurant, RestaurantCustomerEntity customer) {
        CustomerState state = customer.getState();
        if (state == null) {
            state = CustomerState.APPROACH_CASHIER;
            customer.setState(state);
        }
        // 等待倒计时从顾客开始排队那一刻就一直在走，一直到菜上齐（切进食）为止：
        // 排队、点单、找座位、等上菜共用同一份时间预算，不会因为落座而重置。
        switch (state) {
            case APPROACH_CASHIER, QUEUE, ORDERING, FIND_SEAT, WAIT_FOOD -> {
                if (tickWaitCountdown(level, manager, restaurant, customer)) {
                    return;
                }
            }
            default -> {
                if (customer.getWaitTicks() != 0) {
                    // 进食/离开期间不再计时，老存档带过来的残留计时也顺手清掉。
                    customer.setWaitTicks(0);
                }
            }
        }
        switch (state) {
            case APPROACH_CASHIER, QUEUE, ORDERING -> tickQueue(level, manager, restaurant, customer);
            case FIND_SEAT -> tickFindSeat(level, manager, restaurant, customer);
            case WAIT_FOOD -> tickWaitFood(level, manager, restaurant, customer);
            case EATING -> tickEating(level, manager, restaurant, customer);
            case LEAVING_HAPPY, LEAVING_ANGRY -> tickLeaving(level, manager, restaurant, customer);
        }
    }

    /**
     * 等待倒计时：从排队那一步就开始每 tick 扣 1，扣完就按“等太久”生气离开并扣声望。
     *
     * <p>刚生成的顾客、以及老存档里计时还是 0 的顾客，这里先给一份完整时间再开始扣，
     * 不会一进游戏就立刻判超时。</p>
     *
     * @return 这位顾客是否因为超时已经离开（调用方这一 tick 不用再往下处理了）
     */
    private static boolean tickWaitCountdown(ServerLevel level, RestaurantManager manager,
                                             RestaurantData restaurant, RestaurantCustomerEntity customer) {
        if (customer.getState() == CustomerState.WAIT_FOOD && customer.getOrder().isComplete()) {
            // 菜已经上齐了，这 tick 正要切进食，别再判超时把人赶走。
            return false;
        }
        int left = customer.getWaitTicks();
        if (left <= 0) {
            left = waitTicksFor(customer.getOrder());
        }
        left--;
        customer.setWaitTicks(left);
        if (left > 0) {
            // 只剩 1 分钟时提醒一次：周围冒生气粒子 + 原版村民拒绝的声音。
            if (left <= COUNTDOWN_WARN_TICKS && !customer.isCountdownWarned()) {
                customer.setCountdownWarned(true);
                playCountdownWarning(level, customer);
            }
            return false;
        }
        DiningDistrictMod.LOGGER.info("顾客 {} 等待超时（状态={}），生气离开",
                customer.getUUID(), customer.getState());
        leaveRestaurant(level, manager, restaurant, customer, CustomerState.LEAVING_ANGRY, true);
        return true;
    }

    /** 倒计时只剩 1 分钟：顾客周围冒一圈原版“村民生气”粒子，并播放原版村民拒绝的声音。 */
    private static void playCountdownWarning(ServerLevel level, RestaurantCustomerEntity customer) {
        if (level == null || customer == null) {
            return;
        }
        double y = customer.getY() + customer.getBbHeight() * 0.7D;
        level.sendParticles(ParticleTypes.ANGRY_VILLAGER,
                customer.getX(), y, customer.getZ(),
                12, 0.45D, 0.35D, 0.45D, 0.0D);
        level.playSound(null, customer.blockPosition(), SoundEvents.VILLAGER_NO,
                SoundSource.NEUTRAL, 1.0F, 1.0F);
    }

    private static void cleanupCustomer(RestaurantData restaurant, UUID customerId) {
        restaurant.removeCustomer(customerId);
        restaurant.releaseWaitPointsOf(customerId);
        BlockPos seat = restaurant.findSeatOfCustomer(customerId);
        if (seat != null) {
            restaurant.releaseSeat(seat);
        }
    }

    private static void cleanupLegacyCustomer(RestaurantData restaurant, Entity entity, UUID customerId) {
        cleanupCustomer(restaurant, customerId);
        if (entity != null) {
            // 旧版本把顾客状态挂在任意生物的 PersistentData 上，这里清理掉，不再由本模组控制。
            entity.getPersistentData().remove(DiningDistrictMod.MOD_ID + ":customer");
        }
    }

    // ------------------------------------------------------------------
    // 状态：排队 / 队首点单
    // ------------------------------------------------------------------

    private static void tickQueue(ServerLevel level, RestaurantManager manager,
                                  RestaurantData restaurant, RestaurantCustomerEntity customer) {
        BlockPos cashierPos = resolveCashierPos(level, restaurant, customer);
        if (cashierPos == null) {
            return;
        }
        QueuePath path = findCustomerPath(restaurant, customer);
        if (path == null || !path.getCashierPos().equals(cashierPos)) {
            // 路径/收银机变了：释放旧等待点，重新分一个靠门最近的空位。
            releaseWaitPoint(manager, restaurant, customer);
            if (!assignWaitPoint(level, manager, restaurant, customer, cashierPos)) {
                customer.getNavigation().stop();
                if (customer.getState() == CustomerState.ORDERING) {
                    customer.setState(CustomerState.QUEUE);
                }
                customer.applyName(customer.getState(), true);
                customer.incrementStuckTicks();
                int limit = Math.max(200, ModConfig.PATH_STUCK_TICKS.get() * 3);
                if (customer.getStuckTicks() >= limit) {
                    DiningDistrictMod.LOGGER.info("顾客 {} 长时间分配不到等待点，按失败离开处理",
                            customer.getUUID());
                    failAndLeave(level, manager, restaurant, customer);
                }
                return;
            }
            path = findCustomerPath(restaurant, customer);
            if (path == null) {
                return;
            }
            cashierPos = customer.getCashierPos();
        }
        if (cashierPos == null || !(level.getBlockEntity(cashierPos) instanceof CashierBlockEntity cashier)) {
            return;
        }
        int index = path.indexOf(customer.getWaitPointPos());
        if (index < 0) {
            releaseWaitPoint(manager, restaurant, customer);
            return;
        }
        customer.setWaitIndex(index);
        BlockPos targetCell = path.getWaitPoint(index);
        if (targetCell == null) {
            releaseWaitPoint(manager, restaurant, customer);
            return;
        }
        boolean front = path.isFrontIndex(index);
        Vec3 targetCenter = Vec3.atBottomCenterOf(targetCell);
        boolean arrived = isArrived(customer, targetCenter);

        // 到达当前等待点且前方等待点空出：向前移动一格（一次只走一格，保持队列形状）。
        if (arrived && !front) {
            BlockPos nextCell = path.getWaitPoint(index + 1);
            if (nextCell != null && !restaurant.isWaitPointOccupied(nextCell, customer.getUUID())) {
                if (restaurant.occupyWaitPoint(nextCell, customer.getUUID())) {
                    restaurant.releaseWaitPoint(targetCell, customer.getUUID());
                    customer.setWaitPointPos(nextCell);
                    customer.setWaitIndex(index + 1);
                    manager.setDirty();
                    index = index + 1;
                    targetCell = nextCell;
                    front = path.isFrontIndex(index);
                    targetCenter = Vec3.atBottomCenterOf(targetCell);
                    arrived = isArrived(customer, targetCenter);
                }
            }
        }

        if (!arrived) {
            if (customer.getState() == CustomerState.ORDERING) {
                customer.applyName(CustomerState.ORDERING, false);
            } else {
                customer.setStateAndName(CustomerState.APPROACH_CASHIER, false);
            }
            moveTowards(level, manager, restaurant, customer, targetCenter);
            return;
        }

        lockAtPoint(customer, cashierPos);
        customer.resetStuck();
        customer.setWaitIndex(index);

        if (!front) {
            customer.setStateAndName(CustomerState.QUEUE, false);
            return;
        }
        if (cashier.isBlocked()) {
            // 收银机被阻塞（前面有顾客点了单但暂时没座位）时，队首暂时不能点单。
            customer.setStateAndName(CustomerState.QUEUE, true);
        } else {
            customer.setStateAndName(CustomerState.ORDERING, false);
        }
    }

    @Nullable
    private static QueuePath findCustomerPath(RestaurantData restaurant, RestaurantCustomerEntity customer) {
        QueuePath path = restaurant.findPath(customer.getPathDoorPos(), customer.getCashierPos());
        if (path == null) {
            return null;
        }
        return path.indexOf(customer.getWaitPointPos()) >= 0 ? path : null;
    }

    /**
     * 给顾客分配一个等待点：从门边索引 0 开始，取“前面都有人在排”的第一格空位，
     * 这样队列永远是从门开始连续的一串，不会有人跳到中间的空位上插队。
     * 新顾客（index 0 空着）永远分到门口第一格；中途重新分配时也只会补到紧挨着队尾的那一格。
     */
    private static boolean assignWaitPoint(ServerLevel level, RestaurantManager manager, RestaurantData restaurant,
                                           RestaurantCustomerEntity customer, @Nullable BlockPos preferredCashier) {
        List<QueuePath> paths = restaurant.getQueuePaths();
        if (paths.isEmpty()) {
            return false;
        }
        Set<BlockPos> cashiers = collectCashierSet(level, restaurant);
        QueuePath chosenPath = null;
        BlockPos chosenCell = null;
        double bestDistance = Double.MAX_VALUE;
        for (QueuePath path : paths) {
            if (preferredCashier != null && !path.getCashierPos().equals(preferredCashier)) {
                continue;
            }
            BlockPos cell = findFreeQueueCell(level, restaurant, path, customer, cashiers);
            if (cell == null) {
                continue;
            }
            double distance = customer.blockPosition().distSqr(cell);
            if (distance < bestDistance) {
                bestDistance = distance;
                chosenPath = path;
                chosenCell = cell;
            }
        }
        if (chosenPath == null && preferredCashier != null) {
            // 指定的收银机前面暂时没空位时，退而求其次试试其他收银机的队列。
            return assignWaitPoint(level, manager, restaurant, customer, null);
        }
        if (chosenPath == null || chosenCell == null) {
            return false;
        }
        if (!restaurant.occupyWaitPoint(chosenCell, customer.getUUID())) {
            return false;
        }
        customer.setPathDoorPos(chosenPath.getDoorPos());
        customer.setCashierPos(chosenPath.getCashierPos());
        customer.setWaitPointPos(chosenCell);
        customer.setWaitIndex(chosenPath.indexOf(chosenCell));
        customer.setState(CustomerState.APPROACH_CASHIER);
        // 换到新的等待点：卡住计数重新开始，别把上一段路的计数带过来。
        customer.resetStuck();
        manager.setDirty();
        return true;
    }

    /**
     * 在一条路径上找能分给这位顾客的等待点：从索引 0（门口）往后扫，
     * 必须是“前面那格有人排着、这格没人、而且这格现在还能站人”的第一格。
     * 找不到就返回 null，表示这条队列暂时插不进去。
     */
    @Nullable
    private static BlockPos findFreeQueueCell(ServerLevel level, RestaurantData restaurant, QueuePath path,
                                              RestaurantCustomerEntity customer, Set<BlockPos> cashiers) {
        List<BlockPos> points = path.getWaitPoints();
        for (int i = 0; i < points.size(); i++) {
            BlockPos cell = points.get(i);
            if (cell == null) {
                continue;
            }
            if (i > 0) {
                BlockPos previous = points.get(i - 1);
                if (previous == null || !restaurant.isWaitPointOccupied(previous, customer.getUUID())) {
                    // 前面那格空着：队列在这里断了，不能跳过去站到后面插队。
                    return null;
                }
            }
            if (restaurant.isWaitPointOccupied(cell, customer.getUUID())) {
                // 这格已经有人了，继续往后找。
                continue;
            }
            if (!QueuePathFinder.isCellWalkable(level, cell, cashiers)) {
                // 这格被新放的方块堵住了，整条队列暂时不可用。
                return null;
            }
            return cell;
        }
        return null;
    }

    /** 释放顾客当前占用的等待点并清掉等待点绑定（保留收银机坐标）。 */
    public static void releaseWaitPoint(@Nullable RestaurantManager manager, @Nullable RestaurantData restaurant,
                                        @Nullable RestaurantCustomerEntity customer) {
        if (restaurant == null || customer == null) {
            return;
        }
        BlockPos cell = customer.getWaitPointPos();
        if (cell != null) {
            UUID owner = restaurant.getWaitPointOccupants().get(cell);
            if (customer.getUUID().equals(owner)) {
                restaurant.releaseWaitPoint(cell, customer.getUUID());
                if (manager != null) {
                    manager.setDirty();
                }
            }
        }
        customer.clearWaitPointAssignment();
    }

    // ------------------------------------------------------------------
    // 状态：找座位
    // ------------------------------------------------------------------

    private static void tickFindSeat(ServerLevel level, RestaurantManager manager,
                                     RestaurantData restaurant, RestaurantCustomerEntity customer) {
        if (customer.getOrder().isEmpty()) {
            // 订单数据丢了（异常情况，比如点单确认时菜单刚好没同步）：先按当前菜单补一张单；
            // 菜单也空着就退回排队状态，不在这里直接判失败离开，免得误扣餐厅声望。
            OrderData regenerated = generateOrder(restaurant, level.random, customer.getOrderMultiplier());
            if (!regenerated.isEmpty()) {
                customer.setOrder(regenerated);
                applyOrderWaitBonus(customer, regenerated);
            } else {
                releaseSeat(manager, restaurant, customer);
                releaseWaitPoint(manager, restaurant, customer);
                customer.resetStuck();
                customer.setStateAndName(CustomerState.APPROACH_CASHIER, false);
                return;
            }
        }
        BlockPos seat = customer.getSeatPos();
        if (seat != null && !SeatFinder.isSeatStillValid(level, restaurant, seat)) {
            // 座位被拆了或换成了别的方块：释放后重新找。
            releaseSeat(manager, restaurant, customer);
            seat = null;
        }
        if (seat == null) {
            if (customer.tickCount % SEAT_SEARCH_INTERVAL == 0) {
                BlockPos found = SeatFinder.findFreeSeat(level, restaurant, customer);
                if (found != null && restaurant.occupySeat(found, customer.getUUID())) {
                    // 拿到座位了，把暂时守着的队首格让出来，让后面的人继续点单。
                    releaseWaitPoint(manager, restaurant, customer);
                    customer.setSeatPos(found);
                    customer.resetSeatWait();
                    customer.setEatTicks(0);
                    customer.resetStuck();
                    manager.setDirty();
                    seat = found;
                }
            }
            if (seat == null) {
                // 没有空座位：原地等待（顺手守住队首那格，免得后面的人站上来重叠），
                // 并且这台收银机在这一 tick 末尾会被标记为“阻塞新点单”。
                holdQueueFrontCell(level, manager, restaurant, customer);
                lockInPlace(customer);
                customer.applyName(CustomerState.FIND_SEAT, true);
                customer.incrementSeatWaitTicks();
                int limit = Math.max(3600, ModConfig.SEAT_WAIT_TICKS.get());
                if (customer.getSeatWaitTicks() >= limit) {
                    // 等太久一直没座位：按失败离开处理。
                    leaveRestaurant(level, manager, restaurant, customer, CustomerState.LEAVING_ANGRY, true);
                }
                return;
            }
            customer.setStateAndName(CustomerState.FIND_SEAT, false);
        }
        if (!level.isLoaded(seat)) {
            // 座位所在区块没加载：先在原地等着。
            lockInPlace(customer);
            return;
        }
        Vec3 seatCenter = SeatFinder.sitPosition(level, seat);
        // 先走到座位旁边能站人的格子（普通方块，寻路稳定），靠近了再挪到座位顶面坐下。
        BlockPos approach = SeatFinder.findApproachCell(level, restaurant, seat, customer);
        // 已经站在座位旁边那一格、导航也走完了，同样算到座位：原版寻路推进节点比较早，
        // 贴角停下时可能略超距离容差，不补这个判断会被误判成“走不到”而离店。
        if (isSeatArrived(customer, seatCenter) || isAtCellWithFinishedPath(customer, approach)) {
            sitAtSeat(customer, seatCenter);
            // 落座不再重置等待倒计时：这份时间从排队那一刻起就在走，落座只是继续用剩下的。
            customer.setEatTicks(0);
            customer.resetStuck();
            customer.setState(CustomerState.WAIT_FOOD);
            updateWaitFoodName(customer);
            return;
        }
        customer.setStateAndName(CustomerState.FIND_SEAT, false);
        Vec3 target = approach == null ? seatCenter : Vec3.atBottomCenterOf(approach);
        moveTowards(level, manager, restaurant, customer, target);
    }

    /**
     * 找不到座位时守住队首那一格（如果还空着），让后面的人排不上来，
     * 避免两个人叠在同一格上。
     */
    private static void holdQueueFrontCell(ServerLevel level, RestaurantManager manager,
                                           RestaurantData restaurant, RestaurantCustomerEntity customer) {
        BlockPos held = customer.getWaitPointPos();
        if (held != null) {
            UUID owner = restaurant.getWaitPointOccupants().get(held);
            if (customer.getUUID().equals(owner)) {
                return;
            }
            customer.clearWaitPointAssignment();
        }
        BlockPos cashierPos = customer.getCashierPos();
        if (cashierPos == null) {
            return;
        }
        Set<BlockPos> cashiers = collectCashierSet(level, restaurant);
        BlockPos bestCell = null;
        BlockPos bestDoor = null;
        double bestDistance = Double.MAX_VALUE;
        for (QueuePath path : restaurant.getQueuePaths()) {
            if (path.isEmpty() || !path.getCashierPos().equals(cashierPos)) {
                continue;
            }
            BlockPos finalCell = path.getFinalPos();
            if (restaurant.isWaitPointOccupied(finalCell, customer.getUUID())) {
                continue;
            }
            if (!QueuePathFinder.isCellWalkable(level, finalCell, cashiers)) {
                continue;
            }
            double distance = customer.blockPosition().distSqr(finalCell);
            if (distance < bestDistance) {
                bestDistance = distance;
                bestCell = finalCell;
                bestDoor = path.getDoorPos();
            }
        }
        if (bestCell == null) {
            return;
        }
        if (restaurant.occupyWaitPoint(bestCell, customer.getUUID())) {
            customer.setPathDoorPos(bestDoor);
            customer.setWaitPointPos(bestCell);
            customer.setWaitIndex(-1);
            customer.setCashierPos(cashierPos);
            manager.setDirty();
        }
    }

    // ------------------------------------------------------------------
    // 状态：等待上菜
    // ------------------------------------------------------------------

    private static void tickWaitFood(ServerLevel level, RestaurantManager manager,
                                     RestaurantData restaurant, RestaurantCustomerEntity customer) {
        BlockPos seat = customer.getSeatPos();
        if (seat == null || !SeatFinder.isSeatStillValid(level, restaurant, seat)) {
            // 座位没了：重新去找座位，已经提交的份数还在订单里。
            // 等待倒计时继续走（不清零），超时同样由 tickWaitCountdown 判负。
            releaseSeat(manager, restaurant, customer);
            customer.setEatTicks(0);
            customer.setStateAndName(CustomerState.FIND_SEAT, false);
            return;
        }
        if (level.isLoaded(seat)) {
            lockAtSeat(customer, SeatFinder.sitPosition(level, seat));
        }
        if (customer.getOrder().isComplete()) {
            beginEating(customer);
            return;
        }
        // 倒计时统一在 tickWaitCountdown 里扣，这里只负责刷新头顶的“还剩几份 · 几秒”。
        if (customer.tickCount % NAME_INTERVAL == 0) {
            updateWaitFoodName(customer);
        }
    }

    // ------------------------------------------------------------------
    // 状态：进食与结算
    // ------------------------------------------------------------------

    private static void tickEating(ServerLevel level, RestaurantManager manager,
                                   RestaurantData restaurant, RestaurantCustomerEntity customer) {
        BlockPos seat = customer.getSeatPos();
        if (seat != null && level.isLoaded(seat)) {
            lockAtSeat(customer, SeatFinder.sitPosition(level, seat));
        }
        int eatTicks = customer.getEatTicks();
        if (eatTicks <= 0) {
            finishEating(level, manager, restaurant, customer);
            return;
        }
        customer.setEatTicks(eatTicks - 1);
        if (customer.getEatTicks() <= 0) {
            finishEating(level, manager, restaurant, customer);
            return;
        }
        if (customer.tickCount % NAME_INTERVAL == 0) {
            updateEatingName(customer);
        }
    }

    /** 菜上齐了：开始进食倒计时，头顶显示还剩几秒。 */
    private static void beginEating(RestaurantCustomerEntity customer) {
        if (customer == null) {
            return;
        }
        customer.setWaitTicks(0);
        customer.setCountdownWarned(false);
        customer.setEatTicks(eatTicksFor(customer.getOrder()));
        customer.setState(CustomerState.EATING);
        updateEatingName(customer);
    }

    /**
     * 顾客等待的总时长：基础至少 3 分钟（3600 tick），订单每多 1 份再加 25 秒（500 tick）。
     * 老存档的配置文件里可能还写着很短的 waitTicks，这里强制不低于 3 分钟。
     *
     * <p>这份时间从顾客开始排队那一刻就开始扣，排队、点单、找座位、等上菜共用
     * （见 {@link #tickWaitCountdown}）。</p>
     */
    public static int waitTicksFor(@Nullable OrderData order) {
        return Math.max(3600, ModConfig.WAIT_TICKS.get()) + extraWaitTicksFor(order);
    }

    /** 订单按份量多给的时间：第 1 份之外每多 1 份加 25 秒（默认 500 tick）。 */
    public static int extraWaitTicksFor(@Nullable OrderData order) {
        int portions = order == null ? 0 : order.getTotalNeed();
        int extraPortions = Math.max(0, portions - 1);
        int perPortion = Math.max(0, ModConfig.WAIT_TICKS_PER_PORTION.get());
        return extraPortions * perPortion;
    }

    /**
     * 点单生成后，把“按份量多出来的时间”加到顾客正在走的等待倒计时上。
     * 倒计时本身从排队时就开始，这里只做加法，不再重置。
     */
    public static void applyOrderWaitBonus(RestaurantCustomerEntity customer, @Nullable OrderData order) {
        if (customer == null) {
            return;
        }
        int bonus = extraWaitTicksFor(order);
        if (bonus <= 0) {
            return;
        }
        int current = customer.getWaitTicks();
        int updated = current <= 0 ? waitTicksFor(order) : current + bonus;
        customer.setWaitTicks(updated);
        if (updated > COUNTDOWN_WARN_TICKS) {
            // 时间又被加回 1 分钟以上了，等下次再剩 1 分钟时重新提醒一次。
            customer.setCountdownWarned(false);
        }
    }

    /**
     * 顾客用餐时长：基础时长 + 每份菜再延长一点，点得越多吃得越久。
     */
    public static int eatTicksFor(@Nullable OrderData order) {
        int base = Math.max(1, ModConfig.EAT_TICKS.get());
        int portions = order == null ? 0 : Math.max(1, order.getTotalNeed());
        int perPortion = Math.max(0, ModConfig.EAT_TICKS_PER_PORTION.get());
        return base + portions * perPortion;
    }

    /** 吃完结算：把这笔钱记进收银机的待结算进账、餐厅声望结算，然后高高兴兴离开。 */
    private static void finishEating(ServerLevel level, RestaurantManager manager,
                                     RestaurantData restaurant, RestaurantCustomerEntity customer) {
        OrderData order = customer.getOrder();
        int price = order.getTotalPrice();
        int delta = PayoutManager.reputationDelta(order);
        adjustReputation(restaurant, delta);
        // 这家餐厅从开店到现在累计赚取的总积分（界面按它显示总积分与绿宝石换算）。
        restaurant.addTotalEarned(price);
        manager.setDirty();

        BlockPos cashierPos = customer.getCashierPos();
        if (cashierPos != null && level.isLoaded(cashierPos)
                && level.getBlockEntity(cashierPos) instanceof CashierBlockEntity cashier) {
            // 现在只累计进账数字，界面直接显示；真正换算成矿石是在下次打烊时统一进行。
            cashier.addIncome(price);
            cashier.refreshDisplay(restaurant);
        }
        ServerPlayer owner = ownerOf(level, restaurant);
        if (owner != null) {
            owner.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.order_paid", price, delta));
        }
        DiningDistrictMod.LOGGER.debug("顾客 {} 用餐完成：进账 {}，声望变化 {}",
                customer.getUUID(), price, delta);
        // 吃完“叮”一声（原版钟琴音色），提示这一单结算完成。
        level.playSound(null, customer.blockPosition(), SoundEvents.NOTE_BLOCK_BELL.value(),
                SoundSource.NEUTRAL, 1.0F, 1.2F);
        leaveRestaurant(level, manager, restaurant, customer, CustomerState.LEAVING_HAPPY, false);
    }

    // ------------------------------------------------------------------
    // 状态：离开
    // ------------------------------------------------------------------

    private static void tickLeaving(ServerLevel level, RestaurantManager manager,
                                    RestaurantData restaurant, RestaurantCustomerEntity customer) {
        customer.incrementLeaveTicks();
        BlockPos doorCell = customer.getLeaveDoorPos();
        if (doorCell == null) {
            doorCell = findNearestDoorCell(level, restaurant, customer);
            if (doorCell == null) {
                finishLeaving(manager, restaurant, customer);
                return;
            }
            customer.setLeaveDoorPos(doorCell);
        }
        Vec3 target = Vec3.atBottomCenterOf(doorCell);
        // 只有真的走到门口了才移除；半路不算。
        if (isArrivedAtDoor(customer, target)) {
            finishLeaving(manager, restaurant, customer);
            return;
        }
        if (customer.getLeaveTicks() > LEAVE_TIMEOUT_TICKS) {
            // 兜底：路被彻底堵死、30 秒都走不到门口时，把人挪到门口再移除，
            // 这样不会在店里的座位旁凭空消失，也不会永远堵着。
            PathNavigation navigation = customer.getNavigation();
            if (!navigation.isDone()) {
                navigation.stop();
            }
            customer.moveTo(target.x, target.y, target.z, customer.getYRot(), 0.0F);
            finishLeaving(manager, restaurant, customer);
            return;
        }
        moveTowardsDoor(customer, target);
    }

    /** 走到门口多近算到达：水平 1.2 格以内，或者已经站在门口那一格里了。 */
    private static boolean isArrivedAtDoor(RestaurantCustomerEntity customer, Vec3 target) {
        double dx = customer.getX() - target.x;
        double dz = customer.getZ() - target.z;
        if (Math.abs(customer.getY() - target.y) <= 1.5D
                && dx * dx + dz * dz <= LEAVE_ARRIVE_DIST_SQR) {
            return true;
        }
        return isArrived(customer, target);
    }

    /**
     * 离店时往门口走。这里和 {@link #moveTowards} 的区别是：走不动不会判失败直接把人删掉，
     * 而是继续尝试寻路，实在走不到由 {@link #LEAVE_TIMEOUT_TICKS} 的兜底接管。
     */
    private static void moveTowardsDoor(RestaurantCustomerEntity customer, Vec3 target) {
        double speed = Math.max(0.1D, ModConfig.CUSTOMER_MOVE_SPEED.get());
        PathNavigation navigation = customer.getNavigation();
        boolean repath = customer.tickCount % REPATH_INTERVAL == 0 || navigation.isDone();
        if (repath) {
            navigation.stop();
            moveExactly(navigation, target, speed);
        }
    }

    @Nullable
    private static BlockPos findNearestDoorCell(ServerLevel level, RestaurantData restaurant,
                                                RestaurantCustomerEntity customer) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (QueuePath path : restaurant.getQueuePaths()) {
            BlockPos cell = path.getDoorCell();
            if (cell == null || !level.isLoaded(cell)) {
                continue;
            }
            double distance = customer.blockPosition().distSqr(cell);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = cell;
            }
        }
        if (best != null) {
            return best;
        }
        for (BlockPos door : restaurant.getDoors()) {
            if (door == null) {
                continue;
            }
            double distance = customer.blockPosition().distSqr(door);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = door;
            }
        }
        return best;
    }

    /** 让顾客离开餐厅：释放等待点和座位、按需扣声望、切到离开状态（之后由 tickLeaving 走向门）。 */
    private static void leaveRestaurant(ServerLevel level, RestaurantManager manager, RestaurantData restaurant,
                                        RestaurantCustomerEntity customer, CustomerState leavingState,
                                        boolean penalize) {
        if (customer == null || restaurant == null) {
            return;
        }
        // 坐在椅子上的顾客先站起来挪到旁边那格能站人的位置再走：
        // 直接从座位方块顶上寻路到门口经常算不出路，顾客会在座位边上卡到被移除。
        BlockPos seat = customer.getSeatPos();
        if (seat != null && level != null) {
            BlockPos standCell = SeatFinder.findApproachCell(level, restaurant, seat, customer);
            if (standCell != null) {
                PathNavigation navigation = customer.getNavigation();
                if (!navigation.isDone()) {
                    navigation.stop();
                }
                customer.setDeltaMovement(0.0D, 0.0D, 0.0D);
                customer.moveTo(standCell.getX() + 0.5D, standCell.getY(), standCell.getZ() + 0.5D,
                        customer.getYRot(), 0.0F);
            }
        }
        releaseWaitPoint(manager, restaurant, customer);
        releaseSeat(manager, restaurant, customer);
        if (penalize) {
            int penalty = Math.max(0, ModConfig.REP_FAIL_PENALTY.get());
            if (penalty > 0) {
                adjustReputation(restaurant, -penalty);
                ServerPlayer owner = ownerOf(level, restaurant);
                if (owner != null) {
                    owner.sendSystemMessage(Component.translatable(
                            "message.dining_district.customer.left_angry", penalty));
                }
            }
        }
        // 离开期间不保留任何倒计时，下次进店重新计算。
        customer.setWaitTicks(0);
        customer.setEatTicks(0);
        customer.setCountdownWarned(false);
        customer.setStateAndName(leavingState, false);
        customer.resetStuck();
        customer.resetSeatWait();
        customer.resetLeave();
        if (manager != null) {
            manager.setDirty();
        }
        DiningDistrictMod.LOGGER.debug("顾客 {} 离开餐厅：{}", customer.getUUID(), leavingState);
    }

    /** 真正把离开的顾客从餐厅名单里移除并删掉实体。 */
    private static void finishLeaving(RestaurantManager manager, RestaurantData restaurant,
                                      RestaurantCustomerEntity customer) {
        if (restaurant != null && customer != null) {
            releaseWaitPoint(manager, restaurant, customer);
            releaseSeat(manager, restaurant, customer);
            restaurant.removeCustomer(customer.getUUID());
        }
        if (manager != null) {
            manager.setDirty();
        }
        if (customer != null) {
            customer.discard();
        }
    }

    /** 卡住/找不到路太多次：按失败离开处理（已经在离开的顾客则直接移除）。 */
    private static void failAndLeave(ServerLevel level, RestaurantManager manager,
                                     RestaurantData restaurant, RestaurantCustomerEntity customer) {
        if (customer == null) {
            return;
        }
        CustomerState state = customer.getState();
        if (state != null && state.isLeaving()) {
            finishLeaving(manager, restaurant, customer);
            return;
        }
        leaveRestaurant(level, manager, restaurant, customer, CustomerState.LEAVING_ANGRY, true);
    }

    /**
     * 顾客在餐厅里受伤（被打、被烧等）：扣掉一点餐厅声望并通知店主。
     * 由 {@link RestaurantCustomerEntity#hurt} 调用，实体那边已经带了 1 秒冷却。
     */
    public static void onCustomerHurt(RestaurantCustomerEntity customer) {
        if (customer == null || customer.getRestaurantId() == null) {
            return;
        }
        if (!(customer.level() instanceof ServerLevel level)) {
            return;
        }
        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData restaurant = manager.get(customer.getRestaurantId());
        if (restaurant == null) {
            return;
        }
        int penalty = Math.max(0, ModConfig.REP_HURT_PENALTY.get());
        if (penalty <= 0) {
            return;
        }
        adjustReputation(restaurant, -penalty);
        manager.setDirty();
        ServerPlayer owner = ownerOf(level, restaurant);
        if (owner != null) {
            owner.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.hurt", penalty));
        }
        DiningDistrictMod.LOGGER.debug("顾客 {} 在店内受伤，餐厅 {} 声望 -{}",
                customer.getUUID(), restaurant.getId(), penalty);
    }

    /**
     * 调整餐厅声望。声望上限（默认 100）之后多出来的正向声望不再丢掉，
     * 而是记进“溢出声望”，之后每刷一位顾客都会换算成特殊顾客概率。
     */
    private static void adjustReputation(RestaurantData restaurant, int delta) {
        if (restaurant == null || delta == 0) {
            return;
        }
        int min = ModConfig.REP_MIN.get();
        int max = ModConfig.REP_MAX.get();
        int target = restaurant.getReputation() + delta;
        int value = Math.max(min, Math.min(max, target));
        restaurant.setReputation(value);
        if (delta > 0 && target > max) {
            // 超过上限的那部分声望转成概率积累，不浪费。
            restaurant.addOverflowReputation(target - max);
        }
    }

    @Nullable
    private static ServerPlayer ownerOf(ServerLevel level, RestaurantData restaurant) {
        if (level == null || restaurant == null || restaurant.getOwner() == null) {
            return null;
        }
        MinecraftServer server = level.getServer();
        return server == null ? null : server.getPlayerList().getPlayer(restaurant.getOwner());
    }

    // ------------------------------------------------------------------
    // 座位占用 / 收银机阻塞
    // ------------------------------------------------------------------

    /** 释放顾客占用的座位（座位坐标记录在顾客身上，也兜底按餐厅座位表查一遍）。 */
    private static void releaseSeat(@Nullable RestaurantManager manager, @Nullable RestaurantData restaurant,
                                    @Nullable RestaurantCustomerEntity customer) {
        if (restaurant == null || customer == null) {
            return;
        }
        BlockPos seat = customer.getSeatPos();
        if (seat == null) {
            seat = restaurant.findSeatOfCustomer(customer.getUUID());
        }
        if (seat != null) {
            UUID owner = restaurant.getSeatUser(seat);
            if (owner == null || owner.equals(customer.getUUID())) {
                restaurant.releaseSeat(seat);
                if (manager != null) {
                    manager.setDirty();
                }
            }
        }
        customer.clearSeat();
    }

    /**
     * 重新计算每台收银机的“阻塞新点单”标志：
     * 只要有本餐厅的顾客“已经点了单、但还没分到座位”，对应的收银机就阻塞新点单。
     * 返回是否有标志发生变化。
     */
    private static boolean refreshCashierBlocked(ServerLevel level, RestaurantData restaurant) {
        Set<BlockPos> needBlock = new HashSet<>();
        for (UUID id : restaurant.getCustomers()) {
            Entity entity = level.getEntity(id);
            if (entity instanceof RestaurantCustomerEntity c && c.isAlive()
                    && c.getState() == CustomerState.FIND_SEAT
                    && c.getSeatPos() == null) {
                BlockPos cashierPos = c.getCashierPos();
                if (cashierPos != null) {
                    needBlock.add(cashierPos);
                }
            }
        }
        Set<BlockPos> all = new HashSet<>(restaurant.getCashiers());
        all.addAll(needBlock);
        boolean changed = false;
        for (BlockPos pos : all) {
            if (pos == null || !level.isLoaded(pos)) {
                continue;
            }
            if (!(level.getBlockEntity(pos) instanceof CashierBlockEntity cashier)) {
                continue;
            }
            boolean blocked = needBlock.contains(pos);
            if (cashier.isBlocked() != blocked) {
                cashier.setBlocked(blocked);
                cashier.refreshDisplay(restaurant);
                changed = true;
            }
        }
        return changed;
    }

    private static void updateWaitFoodName(RestaurantCustomerEntity customer) {
        if (customer.getState() != CustomerState.WAIT_FOOD) {
            // 排队、找座位、离开期间不显示秒数：一律回到普通状态文字。
            customer.applyName(customer.getState(), false);
            return;
        }
        int remaining = customer.getOrder().getTotalRemaining();
        int seconds = Math.max(0, (customer.getWaitTicks() + 19) / 20);
        customer.applyTimedName(CustomerState.WAIT_FOOD, remaining, seconds);
    }

    private static void updateEatingName(RestaurantCustomerEntity customer) {
        if (customer.getState() != CustomerState.EATING) {
            customer.applyName(customer.getState(), false);
            return;
        }
        int seconds = Math.max(0, (customer.getEatTicks() + 19) / 20);
        customer.applyTimedName(CustomerState.EATING, 0, seconds);
    }

    // ------------------------------------------------------------------
    // 从门刷新顾客
    // ------------------------------------------------------------------

    private static void tickSpawning(ServerLevel level, RestaurantManager manager, RestaurantData restaurant) {
        int cooldown = restaurant.getSpawnCooldown();
        if (cooldown > 0) {
            restaurant.setSpawnCooldown(cooldown - 1);
            return;
        }
        // 只有营业中才刷新顾客；打烊后保持冷却为 0，下次营业马上就会尝试刷新。
        if (!restaurant.isOpen()) {
            return;
        }
        if (restaurant.getDoors().isEmpty() || restaurant.getAllowedEntityIds().isEmpty()) {
            return;
        }
        if (!hasAnyCashier(level, restaurant)) {
            return;
        }
        // 路径还没算好（或没有可达收银机）时不刷顾客。
        if (restaurant.arePathsDirty() || restaurant.getQueuePaths().isEmpty()) {
            return;
        }
        int maxCustomers = ModConfig.MAX_CUSTOMERS.get();
        int live = countLoadedCustomers(level, restaurant);
        if (live >= maxCustomers) {
            return;
        }

        double normalized = normalizedReputation(restaurant.getReputation());
        double chanceMin = ModConfig.SPAWN_CHANCE_MIN.get();
        double chanceMax = ModConfig.SPAWN_CHANCE_MAX.get();
        double chance = chanceMin + (chanceMax - chanceMin) * normalized;
        chance = Math.max(0.0D, Math.min(1.0D, chance));

        int interval = Math.max(20, ModConfig.SPAWN_INTERVAL_TICKS.get());
        if (level.random.nextDouble() >= chance) {
            restaurant.setSpawnCooldown(interval);
            manager.setDirty();
            return;
        }

        // 声望越高，一次刷新的数量越有概率变多（最多 maxSpawnsPerCycle）。
        int maxPerCycle = Math.max(1, ModConfig.MAX_SPAWNS_PER_CYCLE.get());
        int wanted = 1;
        for (int i = 1; i < maxPerCycle; i++) {
            if (level.random.nextDouble() < normalized) {
                wanted++;
            } else {
                break;
            }
        }
        wanted = Math.min(wanted, Math.max(0, maxCustomers - live));

        int spawned = 0;
        for (int i = 0; i < wanted; i++) {
            if (spawnFromRandomPath(level, manager, restaurant)) {
                spawned++;
            } else {
                break;
            }
        }
        if (spawned > 0) {
            DiningDistrictMod.LOGGER.debug("餐厅 {} 刷出 {} 位顾客（当前在场 {} 位）",
                    restaurant.getId(), spawned, live + spawned);
        }
        restaurant.setSpawnCooldown(interval);
        manager.setDirty();
    }

    /**
     * 自查这家餐厅现在为什么刷不出顾客。
     *
     * <p>把“营业 → 门 → 白名单 → 收银机 → 区块加载 → 排队路径 → 人数上限”这一整条链
     * 按顺序检查一遍，顺手强制重算一次路径缓存；返回最先卡住的那一环的提示文字，
     * 全部通过时返回 {@code null}。营业牌开店、{@code /restaurant check} 和
     * {@code /restaurant spawn} 失败提示都用它，玩家一看就知道该补哪一步。</p>
     */
    @Nullable
    public static Component describeSpawnBlocker(ServerLevel level, RestaurantManager manager,
                                                  RestaurantData restaurant) {
        if (level == null || restaurant == null) {
            return blocker("no_restaurant");
        }
        if (!restaurant.isOpen()) {
            return blocker("not_open");
        }
        if (restaurant.getDoors().isEmpty()) {
            return blocker("no_door");
        }
        if (restaurant.getAllowedEntityIds().isEmpty()) {
            return blocker("no_whitelist");
        }
        if (!hasAnyCashier(level, restaurant)) {
            return blocker("no_cashier");
        }
        // 强制重算一次路径，保证提示依据的是当前方块状态而不是旧缓存。
        restaurant.markPathsDirty();
        ensurePaths(level, restaurant, manager);
        if (restaurant.arePathsDirty()) {
            return blocker("area_not_loaded");
        }
        if (restaurant.getQueuePaths().isEmpty()) {
            QueuePathFinder.PathStatus status = QueuePathFinder.diagnose(level, restaurant);
            return blocker(switch (status) {
                case NO_DOOR -> "no_door";
                case AREA_NOT_LOADED -> "area_not_loaded";
                case NO_CASHIER -> "no_cashier";
                case NO_DOOR_STAND_CELL -> "no_door_stand_cell";
                case CASHIER_LEVEL_MISMATCH -> "cashier_level_mismatch";
                case OK, NO_ROUTE -> "no_route";
            });
        }
        if (countLoadedCustomers(level, restaurant) >= ModConfig.MAX_CUSTOMERS.get()) {
            return blocker("too_many_customers");
        }
        return null;
    }

    private static Component blocker(String suffix) {
        return Component.translatable("message.dining_district.spawn_blocker." + suffix);
    }

    /** 管理员强制生成顾客（/{@code restaurant spawn}），不受营业状态与声望概率限制。 */
    public static int forceSpawn(ServerLevel level, RestaurantManager manager, RestaurantData restaurant, int count) {
        if (restaurant.getDoors().isEmpty() || restaurant.getAllowedEntityIds().isEmpty()) {
            return 0;
        }
        if (!hasAnyCashier(level, restaurant)) {
            return 0;
        }
        ensurePaths(level, restaurant, manager);
        if (restaurant.arePathsDirty() || restaurant.getQueuePaths().isEmpty()) {
            return 0;
        }
        int spawned = 0;
        int attempts = Math.max(1, count);
        for (int i = 0; i < attempts; i++) {
            if (spawnFromRandomPath(level, manager, restaurant)) {
                spawned++;
            } else {
                break;
            }
        }
        return spawned;
    }

    private static boolean spawnFromRandomPath(ServerLevel level, RestaurantManager manager,
                                               RestaurantData restaurant) {
        List<QueuePath> paths = restaurant.getQueuePaths();
        if (paths.isEmpty()) {
            return false;
        }
        int start = level.random.nextInt(paths.size());
        for (int offset = 0; offset < paths.size(); offset++) {
            QueuePath path = paths.get((start + offset) % paths.size());
            if (spawnCustomer(level, manager, restaurant, path)) {
                return true;
            }
        }
        return false;
    }

    private static boolean spawnCustomer(ServerLevel level, RestaurantManager manager,
                                         RestaurantData restaurant, QueuePath path) {
        List<ResourceLocation> allowed = restaurant.getAllowedEntityIds();
        if (allowed.isEmpty()) {
            return false;
        }
        BlockPos doorCell = path.getDoorCell();
        if (doorCell == null || !level.isLoaded(doorCell)) {
            return false;
        }
        if (restaurant.isWaitPointOccupied(doorCell, null)) {
            return false;
        }
        if (!QueuePathFinder.isCellWalkable(level, doorCell, collectCashierSet(level, restaurant))) {
            restaurant.markPathsDirty();
            return false;
        }
        ResourceLocation displayId = pickDisplayEntityId(level.random, allowed);
        if (displayId == null) {
            return false;
        }
        Entity created;
        try {
            created = ModEntities.RESTAURANT_CUSTOMER.get().create(level);
        } catch (Throwable throwable) {
            DiningDistrictMod.LOGGER.warn("刷新顾客失败：创建顾客实体时出错", throwable);
            return false;
        }
        if (!(created instanceof RestaurantCustomerEntity customer)) {
            return false;
        }
        customer.moveTo(doorCell.getX() + 0.5D, doorCell.getY(), doorCell.getZ() + 0.5D,
                yawTowards(doorCell, path.getCashierPos()), 0.0F);
        customer.setRestaurantId(restaurant.getId());
        customer.setDisplayEntityId(displayId);
        customer.setCashierPos(path.getCashierPos());
        customer.setPathDoorPos(path.getDoorPos());
        customer.setWaitPointPos(doorCell);
        customer.setWaitIndex(0);
        // 等待倒计时从排队这一刻开始：先给一份基础时长（至少 3 分钟），点单后再按份量加时间。
        customer.setWaitTicks(waitTicksFor(null));
        customer.setStateAndName(CustomerState.APPROACH_CASHIER, false);
        if (!restaurant.occupyWaitPoint(doorCell, customer.getUUID())) {
            return false;
        }
        if (!level.addFreshEntity(customer)) {
            restaurant.releaseWaitPoint(doorCell, customer.getUUID());
            return false;
        }
        restaurant.addCustomer(customer.getUUID());
        // 每刷出一位顾客，就用当前积累的溢出声望概率判定一次是不是特殊顾客。
        rollSpecialCustomer(level, manager, restaurant, customer);
        manager.setDirty();
        return true;
    }

    /**
     * 用餐厅积累的溢出声望概率判定新刷出的顾客是不是“特殊顾客”。
     * 判定成功：点单份量变成原来的 3~5 倍，并立刻清空积累的概率（溢出声望归零）重新开始攒；
     * 判定失败：积累的概率保留，等后续顾客继续判定。
     */
    private static boolean rollSpecialCustomer(ServerLevel level, RestaurantManager manager,
                                               RestaurantData restaurant, RestaurantCustomerEntity customer) {
        if (level == null || restaurant == null || customer == null) {
            return false;
        }
        double chance = specialOrderChance(restaurant);
        if (chance <= 0.0D) {
            return false;
        }
        if (level.random.nextDouble() >= chance) {
            return false;
        }
        int min = Math.max(1, ModConfig.SPECIAL_ORDER_MULTIPLIER_MIN.get());
        int max = Math.max(min, ModConfig.SPECIAL_ORDER_MULTIPLIER_MAX.get());
        int multiplier = min + level.random.nextInt(max - min + 1);
        customer.setOrderMultiplier(multiplier);
        // 名字前加“★大客户（N倍）”，玩家一眼能认出特殊顾客。
        customer.applyName(customer.getState(), false);
        int clearedOverflow = restaurant.getOverflowReputation();
        restaurant.clearOverflowReputation();
        if (manager != null) {
            manager.setDirty();
        }
        ServerPlayer owner = ownerOf(level, restaurant);
        if (owner != null) {
            owner.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.special_arrived", multiplier));
        }
        DiningDistrictMod.LOGGER.debug("餐厅 {} 刷出特殊顾客 {}：点单份量 ×{}，清空积累的溢出声望 {}",
                restaurant.getId(), customer.getUUID(), multiplier, clearedOverflow);
        return true;
    }

    /**
     * 当前积攒的特殊顾客触发概率：溢出声望 × 每点换算比例，封顶到配置上限（且不超过 100%）。
     * 特殊顾客刷新后会清空溢出声望，这个概率也随之归零。
     */
    public static double specialOrderChance(@Nullable RestaurantData restaurant) {
        if (restaurant == null) {
            return 0.0D;
        }
        int overflow = restaurant.getOverflowReputation();
        if (overflow <= 0) {
            return 0.0D;
        }
        double perPoint = Math.max(0.0D, ModConfig.OVERFLOW_CHANCE_PER_POINT.get());
        double max = Math.max(0.0D, Math.min(1.0D, ModConfig.OVERFLOW_CHANCE_MAX.get()));
        return Math.max(0.0D, Math.min(max, overflow * perPoint));
    }

    private static int countLoadedCustomers(ServerLevel level, RestaurantData restaurant) {
        int count = 0;
        for (UUID customerId : restaurant.getCustomers()) {
            Entity entity = level.getEntity(customerId);
            if (entity instanceof RestaurantCustomerEntity customer && customer.isAlive()) {
                count++;
            }
        }
        return count;
    }

    /**
     * 从白名单里随机挑一个“外观来源实体类型”的 ID。
     * 只要求注册表里存在、不是玩家也不是顾客本身；外观渲染失败时客户端会回退占位模型。
     */
    @Nullable
    public static ResourceLocation pickDisplayEntityId(RandomSource random, List<ResourceLocation> allowed) {
        int size = allowed.size();
        if (size <= 0) {
            return null;
        }
        int start = random.nextInt(size);
        for (int i = 0; i < size; i++) {
            ResourceLocation id = allowed.get((start + i) % size);
            if (id == null) {
                continue;
            }
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(id);
            if (type == null) {
                continue;
            }
            if (type == EntityType.PLAYER || type == ModEntities.RESTAURANT_CUSTOMER.get()) {
                continue;
            }
            return id;
        }
        return null;
    }

    private static double normalizedReputation(int reputation) {
        int min = ModConfig.REP_MIN.get();
        int max = ModConfig.REP_MAX.get();
        if (max <= min) {
            return 0.5D;
        }
        double value = (double) (reputation - min) / (double) (max - min);
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    // ------------------------------------------------------------------
    // 队列 / 收银机查询
    // ------------------------------------------------------------------

    private static boolean hasAnyCashier(ServerLevel level, RestaurantData restaurant) {
        for (BlockPos pos : restaurant.getCashiers()) {
            if (pos != null && level.isLoaded(pos)
                    && level.getBlockEntity(pos) instanceof CashierBlockEntity) {
                return true;
            }
        }
        return false;
    }

    private static Set<BlockPos> collectCashierSet(ServerLevel level, RestaurantData restaurant) {
        Set<BlockPos> cashiers = new HashSet<>();
        for (BlockPos pos : restaurant.getCashiers()) {
            if (pos != null && level.isLoaded(pos)
                    && level.getBlockEntity(pos) instanceof CashierBlockEntity) {
                cashiers.add(pos.immutable());
            }
        }
        return cashiers;
    }

    @Nullable
    public static BlockPos findNearestCashier(ServerLevel level, RestaurantData restaurant, BlockPos from) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : restaurant.getCashiers()) {
            if (pos == null || !level.isLoaded(pos)) {
                continue;
            }
            if (!(level.getBlockEntity(pos) instanceof CashierBlockEntity)) {
                continue;
            }
            double distance = pos.distSqr(from);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos;
            }
        }
        return best;
    }

    /**
     * 找到顾客对应的收银机坐标；记录里的收银机失效时，重新从餐厅的收银机列表里挑最近的。
     */
    @Nullable
    public static BlockPos resolveCashierPos(ServerLevel level, RestaurantData restaurant,
                                             RestaurantCustomerEntity customer) {
        if (level == null || restaurant == null || customer == null) {
            return null;
        }
        BlockPos recorded = customer.getCashierPos();
        if (recorded != null && restaurant.getCashiers().contains(recorded)
                && level.isLoaded(recorded)
                && level.getBlockEntity(recorded) instanceof CashierBlockEntity) {
            return recorded;
        }
        BlockPos found = findNearestCashier(level, restaurant, customer.blockPosition());
        if (found != null) {
            customer.setCashierPos(found);
        }
        return found;
    }

    /** 这个顾客是不是排在这条路径队首（站在最终路径点上）。 */
    public static boolean isQueueHead(RestaurantCustomerEntity customer, RestaurantData restaurant) {
        if (customer == null || restaurant == null) {
            return false;
        }
        QueuePath path = findCustomerPath(restaurant, customer);
        if (path == null) {
            return false;
        }
        int index = path.indexOf(customer.getWaitPointPos());
        return index >= 0 && path.isFrontIndex(index);
    }

    // ------------------------------------------------------------------
    // 走路与就位
    // ------------------------------------------------------------------

    private static void moveTowards(ServerLevel level, RestaurantManager manager, RestaurantData restaurant,
                                    RestaurantCustomerEntity customer, Vec3 target) {
        double speed = Math.max(0.1D, ModConfig.CUSTOMER_MOVE_SPEED.get());
        PathNavigation navigation = customer.getNavigation();
        boolean repath = customer.tickCount % REPATH_INTERVAL == 0 || navigation.isDone();
        if (repath) {
            // 每 20 tick 或路径走完时都从当前位置重新算一遍，顺便丢掉被打飞/被新方块挡住后失效的旧路径。
            // 原版 PathNavigation#moveTo(x,y,z,speed) 内部用的是精度 1 的寻路：只要某个节点离目标
            // 曼哈顿距离 ≤ 1 就算“到达”，于是路径会停在目标格旁边那一格，顾客永远走不进等待点
            // （看起来就是“靠近检查点前停住，怎么打都还是卡住”）。这里改用精度 0 精确寻路。
            navigation.stop();
            moveExactly(navigation, target, speed);
        }
        double distanceSqr = customer.distanceToSqr(target);
        if (customer.getLastCheckDistance() - distanceSqr > 0.01D) {
            // 确实在靠近目标：清掉卡住计数和失败计数。
            customer.resetStuckTicks();
            customer.resetRepathAttempts();
        } else {
            // 包括原地不动和被击退（距离变大）都算没进展。
            customer.incrementStuckTicks();
        }
        customer.setLastCheckDistance(distanceSqr);
        int stuckLimit = Math.max(20, ModConfig.PATH_STUCK_TICKS.get());
        if (customer.getStuckTicks() >= stuckLimit) {
            // 连续好多秒都没靠近目标：清路径重新精确寻路一次，并让餐厅下一 tick 重算路径缓存。
            customer.resetStuckTicks();
            customer.setLastCheckDistance(Double.MAX_VALUE);
            navigation.stop();
            Path path = moveExactly(navigation, target, speed);
            boolean reachable = path != null && path.canReach();
            restaurant.markPathsDirty();
            customer.incrementRepathAttempts();
            int limit = Math.max(1, ModConfig.PATH_STUCK_RETRY_LIMIT.get());
            if (customer.getRepathAttempts() > limit) {
                // 连续多轮都靠近不了目标（目标格真的不可达）：按失败离开处理，不再无限卡住。
                DiningDistrictMod.LOGGER.info("顾客 {} 连续 {} 次无法靠近目标 {}(状态={}，可达={})，按无法到达处理",
                        customer.getUUID(), customer.getRepathAttempts(),
                        BlockPos.containing(target.x, target.y, target.z), customer.getState(), reachable);
                failAndLeave(level, manager, restaurant, customer);
            }
        }
    }

    /**
     * 精确寻路到目标方块本身：用 {@code createPath(cell, 0)}（精度 0 = 必须走到目标格）。
     * 返回算出来的路径（可能是只走到半路的部分路径），算不出路返回 null。
     */
    @Nullable
    private static Path moveExactly(PathNavigation navigation, Vec3 target, double speed) {
        BlockPos cell = BlockPos.containing(target.x, target.y, target.z);
        Path path;
        try {
            path = navigation.createPath(cell, 0);
        } catch (Throwable throwable) {
            return null;
        }
        if (path == null) {
            return null;
        }
        navigation.moveTo(path, speed);
        return path;
    }

    /** 到达等待点后停住、清掉水平速度，并面向收银机。 */
    private static void lockAtPoint(RestaurantCustomerEntity customer, BlockPos cashierPos) {
        PathNavigation navigation = customer.getNavigation();
        if (!navigation.isDone()) {
            navigation.stop();
        }
        Vec3 movement = customer.getDeltaMovement();
        customer.setDeltaMovement(0.0D, movement.y, 0.0D);
        double dx = (cashierPos.getX() + 0.5D) - customer.getX();
        double dz = (cashierPos.getZ() + 0.5D) - customer.getZ();
        if (dx * dx + dz * dz > 1.0E-4D) {
            float yaw = (float) (Math.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
            customer.setYRot(yaw);
            customer.setYHeadRot(yaw);
            customer.setYBodyRot(yaw);
        }
        customer.setXRot(0.0F);
    }

    /** 原地定住（没有座位原地等待、座位所在区块没加载时用）。 */
    private static void lockInPlace(RestaurantCustomerEntity customer) {
        PathNavigation navigation = customer.getNavigation();
        if (!navigation.isDone()) {
            navigation.stop();
        }
        Vec3 movement = customer.getDeltaMovement();
        customer.setDeltaMovement(0.0D, movement.y, 0.0D);
    }

    private static boolean isArrived(RestaurantCustomerEntity customer, Vec3 targetCenter) {
        double tolerance = Math.max(0.1D, ModConfig.PATH_ARRIVE_TOLERANCE.get());
        if (Math.abs(customer.getY() - targetCenter.y) > 1.0D) {
            return false;
        }
        double dx = customer.getX() - targetCenter.x;
        double dz = customer.getZ() - targetCenter.z;
        double distanceSqr = dx * dx + dz * dz;
        if (distanceSqr <= tolerance * tolerance) {
            return true;
        }
        PathNavigation navigation = customer.getNavigation();
        if (!navigation.isDone()) {
            return false;
        }
        BlockPos cell = BlockPos.containing(targetCenter.x, targetCenter.y, targetCenter.z);
        if (customer.blockPosition().equals(cell)) {
            // 人已经站在目标格里，只是贴角、离中心略超过容差。
            return true;
        }
        // 原版推进最后一个节点用的判定点是格子偏角（约 +0.8, +0.8，而不是正中心），
        // 贴角停下时离格中心最远能到 1 格出头，甚至刚跨到紧邻格一点。
        // 只要这条精确寻路算出来的路径确实到达了目标格（canReach），并且人离目标格中心
        // 不超过 1.2 格，也算到达，避免在目标旁边来回重算卡住。
        Path path = navigation.getPath();
        return path != null && path.canReach() && distanceSqr <= 1.2D * 1.2D;
    }

    /** 顾客是不是已经站在这一格里、并且导航路径已经走完（没有在继续走的路线）。 */
    private static boolean isAtCellWithFinishedPath(RestaurantCustomerEntity customer,
                                                    @Nullable BlockPos cell) {
        return cell != null
                && customer.getNavigation().isDone()
                && customer.blockPosition().equals(cell);
    }

    /** 顾客离座位多近算“走到座位了”（座位比普通等待点宽松一点，走上半砖/楼梯就坐下）。 */
    private static boolean isSeatArrived(RestaurantCustomerEntity customer, Vec3 seatCenter) {
        double dx = customer.getX() - seatCenter.x;
        double dz = customer.getZ() - seatCenter.z;
        double dy = customer.getY() - seatCenter.y;
        return dx * dx + dz * dz <= SEAT_ARRIVE_DIST_SQR && Math.abs(dy) <= 1.2D;
    }

    /** 走到座位旁：直接坐到座位顶面中心，停掉导航。 */
    private static void sitAtSeat(RestaurantCustomerEntity customer, Vec3 seatCenter) {
        PathNavigation navigation = customer.getNavigation();
        if (!navigation.isDone()) {
            navigation.stop();
        }
        customer.setDeltaMovement(0.0D, 0.0D, 0.0D);
        customer.moveTo(seatCenter.x, seatCenter.y, seatCenter.z, customer.getYRot(), 0.0F);
    }

    /** 坐着时每 tick 把顾客稳在座位顶面中心，防止自己挪下座位。 */
    private static void lockAtSeat(RestaurantCustomerEntity customer, Vec3 seatCenter) {
        PathNavigation navigation = customer.getNavigation();
        if (!navigation.isDone()) {
            navigation.stop();
        }
        customer.setDeltaMovement(0.0D, 0.0D, 0.0D);
        // 高度单独判断一次：坐姿高度调整后，老存档里已经坐下的顾客也要被挪到新的高度上。
        if (customer.distanceToSqr(seatCenter.x, seatCenter.y, seatCenter.z) > 0.04D
                || Math.abs(customer.getY() - seatCenter.y) > 0.02D) {
            customer.moveTo(seatCenter.x, seatCenter.y, seatCenter.z, customer.getYRot(), 0.0F);
        }
    }

    private static float yawTowards(BlockPos from, BlockPos to) {
        double dx = (to.getX() + 0.5D) - (from.getX() + 0.5D);
        double dz = (to.getZ() + 0.5D) - (from.getZ() + 0.5D);
        if (dx * dx + dz * dz < 1.0E-6D) {
            return 0.0F;
        }
        return (float) (Math.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
    }

    // ------------------------------------------------------------------
    // 右键交互：点单 / 上菜
    // ------------------------------------------------------------------

    /** 玩家右键顾客实体（兼容旧调用：按主手处理）。 */
    public static void handleCustomerInteract(ServerPlayer player, RestaurantCustomerEntity customer) {
        handleCustomerInteract(player, customer, InteractionHand.MAIN_HAND);
    }

    /**
     * 玩家右键顾客实体：
     * <ul>
     *     <li>ORDERING：队首顾客，打开“顾客点单”界面；</li>
     *     <li>WAIT_FOOD：拿订单里还缺的菜右键，就是上菜（扣 1 个物品）；</li>
     *     <li>其他状态：提示现在不需要服务。</li>
     * </ul>
     */
    public static void handleCustomerInteract(ServerPlayer player, RestaurantCustomerEntity customer,
                                              InteractionHand hand) {
        if (player == null || customer == null) {
            return;
        }
        if (player.distanceToSqr(customer) > INTERACT_DISTANCE_SQR) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.too_far"));
            return;
        }
        CustomerState state = customer.getState();
        if (state == CustomerState.ORDERING) {
            handleOrderInteract(player, customer);
            return;
        }
        if (state == CustomerState.WAIT_FOOD) {
            tryDeliverFood(player, customer, hand);
            return;
        }
        player.sendSystemMessage(Component.translatable(
                "message.dining_district.customer.not_need_service"));
    }

    /** 队首顾客点单：校验后把订单发给客户端显示“顾客点单”界面。 */
    private static void handleOrderInteract(ServerPlayer player, RestaurantCustomerEntity customer) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        UUID restaurantId = customer.getRestaurantId();
        RestaurantData restaurant = restaurantId == null
                ? null : RestaurantManager.get(level).get(restaurantId);
        if (restaurant == null) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.no_restaurant"));
            return;
        }
        BlockPos cashierPos = resolveCashierPos(level, restaurant, customer);
        if (cashierPos == null || !isQueueHead(customer, restaurant)) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.not_ordering"));
            return;
        }
        if (!restaurant.hasEnabledMenu()) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.menu_missing"));
            return;
        }
        OrderData order = customer.getOrder();
        if (order.isEmpty()) {
            order = generateOrder(restaurant, level.random, customer.getOrderMultiplier());
            if (order.isEmpty()) {
                player.sendSystemMessage(Component.translatable(
                        "message.dining_district.customer.menu_missing"));
                return;
            }
            customer.setOrder(order);
            // 点单确定份量后，把“每多 1 份加 25 秒”的时间加到正在走的等待倒计时上。
            applyOrderWaitBonus(customer, order);
        }
        S2COrderPreviewPacket.sendToPlayer(player, customer.getId(), order);
        S2COpenScreenPacket.openCustomerOrder(player, customer.getId());
    }

    /** 上菜：玩家手里拿着订单里还缺的菜，扣 1 个并记一份已交；交齐就进进食。 */
    private static void tryDeliverFood(ServerPlayer player, RestaurantCustomerEntity customer,
                                       InteractionHand hand) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData restaurant = customer.getRestaurantId() == null
                ? null : manager.get(customer.getRestaurantId());
        OrderData order = customer.getOrder();
        if (restaurant == null || order.isEmpty()) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.no_restaurant"));
            return;
        }
        InteractionHand useHand = pickDeliveryHand(player, hand, order);
        if (useHand == null) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.wrong_food", describeRemainingOrder(order)));
            return;
        }
        ItemStack stack = player.getItemInHand(useHand);
        ResourceLocation foodId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        OrderItem target = null;
        for (OrderItem item : order.getItems()) {
            if (item.getRemaining() > 0 && item.getFood().equals(foodId)) {
                target = item;
                break;
            }
        }
        if (target == null) {
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.wrong_food", describeRemainingOrder(order)));
            return;
        }
        stack.shrink(1);
        target.deliverOne();
        manager.setDirty();
        if (order.isComplete()) {
            beginEating(customer);
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.food_all_delivered"));
        } else {
            updateWaitFoodName(customer);
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.food_delivered", order.getTotalRemaining()));
        }
    }

    /** 在主手/副手里找哪只手拿着订单还缺的菜；都没有返回 null。 */
    @Nullable
    private static InteractionHand pickDeliveryHand(ServerPlayer player, InteractionHand preferred, OrderData order) {
        InteractionHand other = preferred == InteractionHand.MAIN_HAND
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (isWantedFood(player.getItemInHand(preferred), order)) {
            return preferred;
        }
        if (isWantedFood(player.getItemInHand(other), order)) {
            return other;
        }
        return null;
    }

    private static boolean isWantedFood(ItemStack stack, OrderData order) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            return false;
        }
        for (OrderItem item : order.getItems()) {
            if (item.getRemaining() > 0 && item.getFood().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** 拼一段“还差哪些菜”的文字，用于上错菜时的提示。 */
    private static String describeRemainingOrder(OrderData order) {
        StringBuilder builder = new StringBuilder();
        for (OrderItem item : order.getItems()) {
            int remaining = item.getRemaining();
            if (remaining <= 0) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append("、");
            }
            builder.append(foodName(item.getFood())).append(" ×").append(remaining);
        }
        return builder.length() == 0 ? "-" : builder.toString();
    }

    private static String foodName(ResourceLocation foodId) {
        if (foodId == null) {
            return "?";
        }
        Item item = BuiltInRegistries.ITEM.get(foodId);
        if (item == null) {
            return foodId.toString();
        }
        return new ItemStack(item).getHoverName().getString();
    }

    /**
     * 从餐厅启用中的菜单里随机挑 1~3 道菜（受配置的上下限约束），每道 1~2 份，
     * 生成一张订单。菜单为空时返回空订单。
     */
    public static OrderData generateOrder(RestaurantData restaurant, RandomSource random) {
        return generateOrder(restaurant, random, 1);
    }

    /**
     * 同上，但每道菜的份量再乘以 {@code portionMultiplier}：
     * 普通顾客传 1，特殊顾客传 3~5，因此特殊顾客的总份量是原来的 3~5 倍。
     */
    public static OrderData generateOrder(RestaurantData restaurant, RandomSource random, int portionMultiplier) {
        OrderData order = new OrderData();
        if (restaurant == null || random == null) {
            return order;
        }
        List<MenuEntry> enabled = restaurant.getEnabledMenu();
        if (enabled.isEmpty()) {
            return order;
        }
        int multiplier = Math.max(1, portionMultiplier);
        int minDishes = Math.max(1, ModConfig.ORDER_MIN_DISHES.get());
        int maxDishes = Math.max(minDishes, ModConfig.ORDER_MAX_DISHES.get());
        int possibleMax = Math.min(maxDishes, enabled.size());
        int possibleMin = Math.min(minDishes, possibleMax);
        int dishCount = possibleMin;
        if (possibleMax > possibleMin) {
            dishCount += random.nextInt(possibleMax - possibleMin + 1);
        }
        List<MenuEntry> pool = new ArrayList<>(enabled);
        for (int i = 0; i < dishCount && !pool.isEmpty(); i++) {
            MenuEntry entry = pool.remove(random.nextInt(pool.size()));
            int count = (1 + random.nextInt(2)) * multiplier;
            order.add(OrderItem.fromMenuEntry(entry, count));
        }
        return order;
    }
}
