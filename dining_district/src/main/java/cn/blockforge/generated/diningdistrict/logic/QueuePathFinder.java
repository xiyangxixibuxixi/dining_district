package cn.blockforge.generated.diningdistrict.logic;

import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.data.QueuePath;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.registry.ModConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 门到收银机最短路径与等待点队列的计算（阶段 6 重构）。
 *
 * <h3>规则</h3>
 * <ul>
 *     <li>在方块网格上做 BFS（四方向同层移动）：不允许跨越高度差 ≥ 0.5 格的台阶，
 *     所以整条路径都在同一个 Y 平面上。</li>
 *     <li>可走方块：脚部方块不能有“高度 &gt; 0.5 格”的碰撞形状（半砖、地毯、按钮、压力板、
 *     红石线这类低矮方块可以通过；完整方块、栅栏、墙、收银机、楼梯本体都会被挡掉）；
 *     下方要有同层支撑（支撑面离当前层 0.5~1.0 格，例如完整方块顶面或台阶顶面）。</li>
 *     <li>收银机筛选：与门口站人格的垂直高差超过配置 {@code maxCashierHeightDifference}
 *     （默认 3 格）的收银机忽略；高差在配置范围内时不再要求收银机和门绝对同层，
 *     而是把最终路径点落在“门所在的那一层”上收银机的 4 个水平邻格里，选“可站、可达、
 *     不是收银机方块、离门最近”的一格，顾客站在收银机旁边那一层就能交互；
 *     收银机本身永远不能当路径点；有多个可用收银机时选“门到最终路径点路径最短”的那一个。</li>
 *     <li>等待点队列：把 BFS 路径上的每个方块按顺序当作等待点，索引越大越靠近收银机，
 *     最后一个就是最终路径点（队首）。</li>
 * </ul>
 *
 * <p>没有可达路径的收银机不参与生成和排队。</p>
 */
public final class QueuePathFinder {
    /** 碰撞高度达到这个值就视为“不可通行/不可跨越的障碍”。 */
    private static final double HALF_BLOCK = 0.5D;
    private static final double EPSILON = 1.0E-4D;
    /** 顾客身高 1.8 格，头顶那格留给他的空间是 2 - 1.8 = 0.2 格，下面 0.8 格必须空。 */
    private static final double CUSTOMER_HEAD_ROOM = 0.8D;
    private static final Direction[] HORIZONTAL = {
            Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };
    /** 在登记的门方块周围多大的水平范围里找“能站人的门口格”。 */
    private static final int DOOR_SEARCH_RADIUS = 2;
    /** 垂直方向往上找几格（门楣、门框上半格都算）。 */
    private static final int DOOR_SEARCH_UP = 2;
    /** 垂直方向往下找几格（门框挂高、门上方被点到都靠这个兜住）。 */
    private static final int DOOR_SEARCH_DOWN = 2;
    /** 每个门最多拿几个候选格去做 BFS，避免门口一大片草地时算太久。 */
    private static final int MAX_DOOR_CANDIDATES = 12;

    /**
     * 排队路径算不出来时的原因（给玩家看的诊断结果，翻译在语言文件里）。
     */
    public enum PathStatus {
        /** 有可用的门到收银机路径。 */
        OK,
        /** 还没登记门，或者门所在区块没加载。 */
        NO_DOOR,
        /** 门或收银机所在区块还没加载，暂时没法算。 */
        AREA_NOT_LOADED,
        /** 经营范围内没有已绑定的收银机。 */
        NO_CASHIER,
        /** 门附近找不到能站人的格子（门口被方块堵住 / 门的位置不对）。 */
        NO_DOOR_STAND_CELL,
        /** 门和收银机的垂直高差超过配置（默认 3 格），顾客够不着。 */
        CASHIER_LEVEL_MISMATCH,
        /** 门到收银机之间没有可通行路线（被方块挡住、或路线超出经营范围）。 */
        NO_ROUTE
    }

    private QueuePathFinder() {
    }

    // ------------------------------------------------------------------
    // 对外入口
    // ------------------------------------------------------------------

    /** 重新计算这家餐厅所有门的排队路径（每个门最多一条最优路径）。 */
    public static List<QueuePath> computePaths(ServerLevel level, RestaurantData restaurant) {
        return compute(level, restaurant, null);
    }

    /**
     * 自查这家餐厅为什么算不出排队路径。
     * 返回 {@link PathStatus#OK} 表示路径正常；其它值对应具体的失败原因，
     * 由调用方翻译成玩家能看懂的提示（营业牌开店时、{@code /restaurant check} 都会用到）。
     */
    public static PathStatus diagnose(ServerLevel level, RestaurantData restaurant) {
        if (level == null || restaurant == null || restaurant.getDoors().isEmpty()) {
            return PathStatus.NO_DOOR;
        }
        if (!arePathAreasLoaded(level, restaurant)) {
            return PathStatus.AREA_NOT_LOADED;
        }
        if (restaurant.getCashiers().isEmpty() || collectCashiers(level, restaurant).isEmpty()) {
            return PathStatus.NO_CASHIER;
        }
        Diagnostics diagnostics = new Diagnostics();
        List<QueuePath> paths = compute(level, restaurant, diagnostics);
        if (!paths.isEmpty()) {
            return PathStatus.OK;
        }
        if (!diagnostics.anyDoorCell) {
            return PathStatus.NO_DOOR_STAND_CELL;
        }
        if (!diagnostics.anyHeightAllowedCashier) {
            return PathStatus.CASHIER_LEVEL_MISMATCH;
        }
        return PathStatus.NO_ROUTE;
    }

    /** 计算过程中顺手记下的失败原因，只给 {@link #diagnose} 用。 */
    private static final class Diagnostics {
        private boolean anyDoorCell;
        private boolean anyHeightAllowedCashier;
    }

    private static List<QueuePath> compute(ServerLevel level, RestaurantData restaurant,
                                           @Nullable Diagnostics diagnostics) {
        List<QueuePath> result = new ArrayList<>();
        if (level == null || restaurant == null || restaurant.getDoors().isEmpty()) {
            return result;
        }
        Set<BlockPos> allCashiers = collectCashiers(level, restaurant);
        if (allCashiers.isEmpty()) {
            return result;
        }
        int maxHeightDiff = Math.max(0, ModConfig.MAX_CASHIER_HEIGHT_DIFFERENCE.get());
        for (BlockPos door : restaurant.getDoors()) {
            if (door == null || !level.isLoaded(door)) {
                continue;
            }
            for (BlockPos doorCell : findDoorCells(level, restaurant, door, allCashiers)) {
                if (diagnostics != null) {
                    diagnostics.anyDoorCell = true;
                }
                // 路径本身只能走门口这一层，但收银机不要求和门绝对同层：
                // 只要和门口站人格的垂直高差在配置范围内（默认 3 格）就参与筛选。
                List<BlockPos> usableCashiers = new ArrayList<>();
                for (BlockPos cashier : allCashiers) {
                    if (Math.abs(cashier.getY() - doorCell.getY()) > maxHeightDiff) {
                        continue;
                    }
                    usableCashiers.add(cashier);
                }
                if (usableCashiers.isEmpty()) {
                    continue;
                }
                if (diagnostics != null) {
                    diagnostics.anyHeightAllowedCashier = true;
                }
                QueuePath candidate = computePathFrom(level, restaurant, door, doorCell,
                        usableCashiers, allCashiers, maxHeightDiff);
                if (candidate == null) {
                    continue;
                }
                // 候选格已经按“离门越近越优先”排好序，第一个能走通的就是最合适的进门位置。
                result.add(candidate);
                break;
            }
        }
        return result;
    }

    /**
     * 校验缓存的路径是否仍然有效；返回 false 表示需要重算。
     * 涉及未加载区块时按“暂时有效”处理，避免区块卸载导致反复重算。
     */
    public static boolean validatePaths(ServerLevel level, RestaurantData restaurant) {
        if (level == null || restaurant == null) {
            return true;
        }
        for (BlockPos door : restaurant.getDoors()) {
            if (door != null && !level.isLoaded(door)) {
                return true;
            }
        }
        for (BlockPos cashier : restaurant.getCashiers()) {
            if (cashier != null && !level.isLoaded(cashier)) {
                return true;
            }
        }
        Set<BlockPos> cashiers = collectCashiers(level, restaurant);
        for (QueuePath path : restaurant.getQueuePaths()) {
            if (path == null || path.isEmpty()) {
                return false;
            }
            if (!restaurant.hasDoor(path.getDoorPos())) {
                return false;
            }
            if (!cashiers.contains(path.getCashierPos())) {
                return false;
            }
            if (!path.getFinalPos().equals(path.getWaitPoints().get(path.size() - 1))) {
                return false;
            }
            if (!isHorizontalNeighbor(path.getFinalPos(), path.getCashierPos())) {
                return false;
            }
            int maxHeightDiff = Math.max(0, ModConfig.MAX_CASHIER_HEIGHT_DIFFERENCE.get());
            if (Math.abs(path.getFinalPos().getY() - path.getCashierPos().getY()) > maxHeightDiff) {
                return false;
            }
            for (BlockPos cell : path.getWaitPoints()) {
                if (!level.isLoaded(cell)) {
                    return true;
                }
                if (!isCellWalkable(level, cell, cashiers)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 门和收银机所在的区块是否都已经加载（没加载就暂不计算路径）。 */
    public static boolean arePathAreasLoaded(ServerLevel level, RestaurantData restaurant) {
        if (level == null || restaurant == null) {
            return false;
        }
        for (BlockPos door : restaurant.getDoors()) {
            if (door != null && !level.isLoaded(door)) {
                return false;
            }
        }
        for (BlockPos cashier : restaurant.getCashiers()) {
            if (cashier != null && !level.isLoaded(cashier)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 一个方块坐标能不能作为等待点/路径点。
     *
     * @param cashiers 该餐厅所有收银机坐标（收银机方块及其所在格都不能走）
     */
    public static boolean isCellWalkable(ServerLevel level, BlockPos pos, Set<BlockPos> cashiers) {
        if (level == null || pos == null || !level.isLoaded(pos)) {
            return false;
        }
        if (cashiers != null && cashiers.contains(pos)) {
            return false;
        }
        if (level.getBlockEntity(pos) instanceof CashierBlockEntity) {
            return false;
        }
        // 脚部方块必须低矮到能踩上去：地毯、按钮、压力板这类高度 < 0.5 格，
        // 半砖（正好 0.5 格）也能走，这样用半砖铺的台阶/斜坡也能通到二楼。
        if (collisionHeight(level, pos) > HALF_BLOCK + EPSILON) {
            return false;
        }
        // 头顶那格要给 1.8 格高的顾客留够空间：碰撞形状不能压到顾客头顶（约 0.8 格）以下。
        // 原来只判断碰撞高度 < 0.5，会把“头顶挂着低矮方块”的格子也算成可走，
        // 但原版寻路走不进去，顾客就会停在这个格子旁边。
        if (!hasHeadRoom(level, pos.above())) {
            return false;
        }
        // 下方需要有同层可站立支撑（高度差 < 0.5 格）
        return hasFloorSupport(level, pos.below());
    }

    // ------------------------------------------------------------------
    // 路径计算内部实现
    // ------------------------------------------------------------------

    private static Set<BlockPos> collectCashiers(ServerLevel level, RestaurantData restaurant) {
        Set<BlockPos> cashiers = new HashSet<>();
        for (BlockPos pos : restaurant.getCashiers()) {
            if (pos != null && level.isLoaded(pos)
                    && level.getBlockEntity(pos) instanceof CashierBlockEntity) {
                cashiers.add(pos.immutable());
            }
        }
        return cashiers;
    }

    /**
     * 门口能站人的方块（候选按优先级排列，越靠前越像“顾客进门站的那一格”）。
     *
     * <p>门是玩家 Shift + 右键某方块登记的，点到的可能是门板、门框、门楣、门口地板，
     * 甚至门外侧的地面——以前只试固定的几个偏移（同层邻格 / 上方 1 格 / 下方一层的邻格），
     * 只要玩家点到门楣、门框上半格或者门外的一格，就一个候选都找不到，路径为空，
     * 顾客自然怎么都不从门里刷出来。</p>
     *
     * <p>现在改成在门方块周围水平 ±{@link #DOOR_SEARCH_RADIUS} 格、上下
     * -{@link #DOOR_SEARCH_DOWN}~+{@link #DOOR_SEARCH_UP} 格的范围内，
     * 收集所有“在经营范围内、脚和头都能站”的格子，再按离登记的门方块由近到远排序。</p>
     */
    private static List<BlockPos> findDoorCells(ServerLevel level, RestaurantData restaurant,
                                                BlockPos door, Set<BlockPos> cashiers) {
        List<BlockPos> cells = new ArrayList<>();
        for (int dx = -DOOR_SEARCH_RADIUS; dx <= DOOR_SEARCH_RADIUS; dx++) {
            for (int dz = -DOOR_SEARCH_RADIUS; dz <= DOOR_SEARCH_RADIUS; dz++) {
                for (int dy = -DOOR_SEARCH_DOWN; dy <= DOOR_SEARCH_UP; dy++) {
                    tryAddDoorCell(cells, level, restaurant, door.offset(dx, dy, dz), cashiers);
                }
            }
        }
        if (cells.size() > 1) {
            cells.sort(Comparator
                    .comparingInt((BlockPos pos) -> pos.distManhattan(door))
                    .thenComparingDouble(pos -> pos.distSqr(door)));
        }
        if (cells.size() > MAX_DOOR_CANDIDATES) {
            return new ArrayList<>(cells.subList(0, MAX_DOOR_CANDIDATES));
        }
        return cells;
    }

    private static void tryAddDoorCell(List<BlockPos> cells, ServerLevel level, RestaurantData restaurant,
                                       BlockPos pos, Set<BlockPos> cashiers) {
        if (pos == null || cells.contains(pos)) {
            return;
        }
        // 门口站人位置必须在经营范围内，否则顾客一生成就跑到人家地界外去了。
        if (!restaurant.containsPos(pos)) {
            return;
        }
        if (!isCellWalkable(level, pos, cashiers)) {
            return;
        }
        cells.add(pos.immutable());
    }

    /**
     * 从某个门可站格出发，在同层平面上 BFS，挑出最优收银机并生成完整路径。
     *
     * @param maxHeightDiff 收银机允许与门口站人格相差的最大垂直格数
     */
    @Nullable
    private static QueuePath computePathFrom(ServerLevel level, RestaurantData restaurant,
                                             BlockPos door, BlockPos doorCell,
                                             List<BlockPos> usableCashiers,
                                             Set<BlockPos> allCashiers, int maxHeightDiff) {
        Map<BlockPos, BlockPos> parent = new HashMap<>();
        Map<BlockPos, Integer> distance = new HashMap<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        parent.put(doorCell, null);
        distance.put(doorCell, 0);
        queue.add(doorCell);

        int maxVisited = Math.max(64, ModConfig.PATH_MAX_VISITED_NODES.get());
        while (!queue.isEmpty() && distance.size() < maxVisited) {
            BlockPos current = queue.poll();
            int currentDistance = distance.get(current);
            for (Direction dir : HORIZONTAL) {
                BlockPos next = current.relative(dir);
                if (next.getY() != doorCell.getY()) {
                    continue;
                }
                if (!restaurant.containsPos(next)) {
                    continue;
                }
                if (distance.containsKey(next)) {
                    continue;
                }
                if (!isCellWalkable(level, next, allCashiers)) {
                    continue;
                }
                parent.put(next, current);
                distance.put(next, currentDistance + 1);
                queue.add(next);
            }
        }

        // 每台收银机：在 4 个水平邻格里选离门最近的一格作为最终路径点。
        // 收银机可能高/低于门口这一层（比如架在高 2 格的位置），所以候选格统一取
        // “门所在高度层”上收银机正旁边的那一格：它既能被同层 BFS 走到，又和收银机
        // 保持不超过 maxHeightDiff 的垂直高差，顾客站在这里就能和收银机交互，
        // 不会站到收银机方块上，也不用跨半格高及以上的障碍。
        BlockPos bestFinal = null;
        BlockPos bestCashier = null;
        int bestPathLength = Integer.MAX_VALUE;
        double bestDistanceSqr = Double.MAX_VALUE;
        for (BlockPos cashier : usableCashiers) {
            BlockPos finalCell = null;
            double finalDistSqr = Double.MAX_VALUE;
            int finalPathLength = Integer.MAX_VALUE;
            for (Direction dir : HORIZONTAL) {
                BlockPos candidate = new BlockPos(
                        cashier.getX() + dir.getStepX(),
                        doorCell.getY(),
                        cashier.getZ() + dir.getStepZ());
                if (Math.abs(candidate.getY() - cashier.getY()) > maxHeightDiff) {
                    continue;
                }
                Integer pathLength = distance.get(candidate);
                if (pathLength == null) {
                    continue;
                }
                if (!isCellWalkable(level, candidate, allCashiers)) {
                    continue;
                }
                double distSqr = candidate.distSqr(doorCell);
                if (distSqr < finalDistSqr - EPSILON
                        || (Math.abs(distSqr - finalDistSqr) <= EPSILON
                        && pathLength < finalPathLength)) {
                    finalDistSqr = distSqr;
                    finalPathLength = pathLength;
                    finalCell = candidate;
                }
            }
            if (finalCell == null) {
                continue;
            }
            // 多台收银机时选路径最短的；一样长就选离门更近的。
            if (bestFinal == null
                    || finalPathLength < bestPathLength
                    || (finalPathLength == bestPathLength
                    && finalDistSqr < bestDistanceSqr - EPSILON)) {
                bestFinal = finalCell;
                bestCashier = cashier;
                bestPathLength = finalPathLength;
                bestDistanceSqr = finalDistSqr;
            }
        }

        if (bestFinal == null || bestCashier == null) {
            return null;
        }

        // 回溯出从门到最终路径点的完整方块序列。
        LinkedList<BlockPos> points = new LinkedList<>();
        BlockPos cursor = bestFinal;
        while (cursor != null) {
            points.addFirst(cursor);
            cursor = parent.get(cursor);
        }
        if (points.isEmpty() || !points.getFirst().equals(doorCell)) {
            return null;
        }
        return new QueuePath(door, bestCashier, new ArrayList<>(points));
    }

    /**
     * 两个坐标是不是水平相邻（只比 X/Z，允许收银机和最终路径点不在同一高度层，
     * 垂直高差由调用方另按 {@code maxCashierHeightDifference} 判断）。
     */
    private static boolean isHorizontalNeighbor(BlockPos a, BlockPos b) {
        if (a == null || b == null) {
            return false;
        }
        int dx = Math.abs(a.getX() - b.getX());
        int dz = Math.abs(a.getZ() - b.getZ());
        return dx + dz == 1;
    }

    /** 方块碰撞形状在 Y 轴上的最大高度；无碰撞返回 0。 */
    private static double collisionHeight(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return 0.0D;
        }
        return shape.max(Direction.Axis.Y);
    }

    /**
     * 顾客身高 1.8 格、脚在格子底面，头顶那格只剩 0.8 格可用空间；
     * 那格里的碰撞形状必须完全在 0.8 格以上（通常是空的）才算留够空间。
     */
    private static boolean hasHeadRoom(ServerLevel level, BlockPos headPos) {
        BlockState state = level.getBlockState(headPos);
        VoxelShape shape = state.getCollisionShape(level, headPos);
        if (shape.isEmpty()) {
            return true;
        }
        return shape.min(Direction.Axis.Y) >= CUSTOMER_HEAD_ROOM - EPSILON;
    }

    /**
     * 下方方块顶面能不能当作“同层地板”：
     * 顶面高度要 > 0.5（半砖会形成 0.5 格台阶，不算同层）且 ≤ 1.0（栅栏/墙这类 1.5 格高的不算支撑）。
     */
    private static boolean hasFloorSupport(ServerLevel level, BlockPos below) {
        BlockState state = level.getBlockState(below);
        VoxelShape shape = state.getCollisionShape(level, below);
        if (shape.isEmpty()) {
            return false;
        }
        double top = shape.max(Direction.Axis.Y);
        return top > HALF_BLOCK && top <= 1.0D + EPSILON;
    }
}
