package cn.blockforge.generated.diningdistrict.logic;

import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.entity.RestaurantCustomerEntity;
import cn.blockforge.generated.diningdistrict.registry.ModConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 找座位（阶段 7 + 本轮椅子设置器 / 多层扩展）。
 *
 * <p>规则：</p>
 * <ul>
 *     <li>座位不再是半砖/楼梯，而是被“椅子设置器”右键登记过的方块（任何方块类型都行，
 *     只要方块还在、上方两格能空出来让顾客坐得下）。</li>
 *     <li>座位不能被别的顾客占用。</li>
 *     <li>座位要“走得到”：从顾客当前所在位置做跨层 BFS（可以顺着台阶、楼梯、半砖上下楼），
 *     只走能站人的格子（和排队路径用同一套可走判定），座位旁边至少有一格是可达的。</li>
 *     <li>在满足以上条件的座位里，选离顾客最近的一个。</li>
 * </ul>
 *
 * <p>座位占用情况记录在 {@link RestaurantData#getSeats()} 里，登记过的椅子记录在
 * {@link RestaurantData#getChairs()} 里，都随餐厅存档保存。</p>
 */
public final class SeatFinder {
    /** 碰撞高度达到这个值就视为不可通行/不是同一层。 */
    private static final double HALF_BLOCK = 0.5D;
    /**
     * 坐姿高度补偿：坐姿高度由上一轮的 0.7 格下调到 0.6 格，也就是把顾客整体往下降 0.1 格
     * （原来的 0.2 格补偿改成 0.1 格）。现在顾客坐下来刚好贴着座面，不会显得偏高。
     */
    private static final double SIT_HEIGHT_BONUS = 0.1D;
    private static final double EPSILON = 1.0E-4D;
    private static final Direction[] HORIZONTAL = {
            Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    private SeatFinder() {
    }

    // ------------------------------------------------------------------
    // 座位判定
    // ------------------------------------------------------------------

    /**
     * 顾客坐在这个座位上的位置（方块顶面中心）。
     * 半砖顶面在 y+0.5，完整方块/楼梯顶面在 y+1.0，都按实际碰撞高度算（最高封顶 1.5 格，
     * 栅栏、墙这类高方块也能当椅子坐）。
     * 坐下时套用“坐船”姿势，模型屁股大约在实体脚上方 0.75 格；这里把实体基准位置
     * 比座面再往下放 1 格，看起来才是坐在方块上而不是站在上面；
     * 在此基础上再把坐姿整体抬高 0.1 格（坐姿高度补偿 = 0.6 格）。
     */
    public static Vec3 sitPosition(ServerLevel level, BlockPos seat) {
        BlockState state = level.getBlockState(seat);
        VoxelShape shape = state.getCollisionShape(level, seat);
        double top = shape.isEmpty() ? 1.0D : shape.max(Direction.Axis.Y);
        top = Math.max(HALF_BLOCK, Math.min(1.5D, top));
        return new Vec3(seat.getX() + 0.5D,
                seat.getY() + top - 1.0D + SIT_HEIGHT_BONUS, seat.getZ() + 0.5D);
    }

    /** 这个方块能不能当座位：必须是椅子设置器登记过的方块，方块还在且头顶两格要空。 */
    public static boolean isSeatBlock(ServerLevel level, RestaurantData restaurant, BlockPos pos) {
        if (level == null || restaurant == null || pos == null || !level.isLoaded(pos)) {
            return false;
        }
        if (!restaurant.isChair(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return false;
        }
        return collisionHeight(level, pos.above()) < HALF_BLOCK
                && collisionHeight(level, pos.above(2)) < HALF_BLOCK;
    }

    /**
     * 已经分给顾客的座位是否还有效（椅子被取消登记、方块被拆掉、头顶被堵住就失效）。
     * 区块暂时没加载时先当作有效，免得卸载区块把座位误释放。
     */
    public static boolean isSeatStillValid(ServerLevel level, RestaurantData restaurant, BlockPos pos) {
        if (level == null || restaurant == null || pos == null) {
            return false;
        }
        if (!level.isLoaded(pos)) {
            return true;
        }
        return isSeatBlock(level, restaurant, pos);
    }

    /**
     * 走到座位旁边应该站的那一格：座位四周能走、离顾客最近的一格。
     * 优先同一层的相邻格；同一层都走不到时再试试上一层/下一层的相邻格（比如椅子摆在桌子上）。
     * 顾客先导航到这一格（普通可走方块，寻路最稳），再挪到座位顶面坐下。
     */
    @Nullable
    public static BlockPos findApproachCell(ServerLevel level, RestaurantData restaurant, BlockPos seat,
                                            RestaurantCustomerEntity customer) {
        if (level == null || restaurant == null || seat == null || customer == null) {
            return null;
        }
        Set<BlockPos> cashiers = collectCashiers(level, restaurant);
        BlockPos sameLevel = findApproachCellAt(level, restaurant, seat, customer, cashiers, 0);
        if (sameLevel != null) {
            return sameLevel;
        }
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dy : new int[]{-1, 1}) {
            BlockPos candidate = findApproachCellAt(level, restaurant, seat, customer, cashiers, dy);
            if (candidate == null) {
                continue;
            }
            double distance = customer.blockPosition().distSqr(candidate);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        return best;
    }

    @Nullable
    private static BlockPos findApproachCellAt(ServerLevel level, RestaurantData restaurant, BlockPos seat,
                                               RestaurantCustomerEntity customer, Set<BlockPos> cashiers, int dy) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Direction dir : HORIZONTAL) {
            BlockPos next = new BlockPos(seat.getX() + dir.getStepX(),
                    seat.getY() + dy, seat.getZ() + dir.getStepZ());
            if (!restaurant.containsPos(next)) {
                continue;
            }
            if (!QueuePathFinder.isCellWalkable(level, next, cashiers)) {
                continue;
            }
            double distance = customer.blockPosition().distSqr(next);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = next.immutable();
            }
        }
        return best;
    }

    // ------------------------------------------------------------------
    // 找最近的空座位
    // ------------------------------------------------------------------

    /**
     * 在餐厅登记过的椅子里给这位顾客找一个闲置座位；找不到返回 null。
     * 顾客当前能走到的所有楼层都算，所以二楼只要顺着楼梯/台阶能上去，就能坐。
     */
    @Nullable
    public static BlockPos findFreeSeat(ServerLevel level, RestaurantData restaurant,
                                        RestaurantCustomerEntity customer) {
        if (level == null || restaurant == null || customer == null) {
            return null;
        }
        if (restaurant.getChairs().isEmpty()) {
            return null;
        }
        Set<BlockPos> reachable = collectReachableCells(level, restaurant, customer);
        if (reachable.isEmpty()) {
            return null;
        }
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : new ArrayList<>(restaurant.getChairs())) {
            if (pos == null || !restaurant.containsPos(pos)) {
                continue;
            }
            if (pos.getY() < level.getMinBuildHeight() || pos.getY() >= level.getMaxBuildHeight()) {
                continue;
            }
            if (restaurant.isSeatOccupied(pos)) {
                continue;
            }
            if (!level.isLoaded(pos) || !isSeatBlock(level, restaurant, pos)) {
                continue;
            }
            if (!hasReachableNeighbor(restaurant, pos, reachable)) {
                continue;
            }
            double distance = customer.distanceToSqr(Vec3.atCenterOf(pos));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.immutable();
            }
        }
        return best;
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private static double collisionHeight(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        VoxelShape shape = state.getCollisionShape(level, pos);
        return shape.isEmpty() ? 0.0D : shape.max(Direction.Axis.Y);
    }

    /** 从顾客脚下出发做跨层 BFS，收集能走到的格子（可上下 1 格，顺着楼梯/台阶去二楼）。 */
    private static Set<BlockPos> collectReachableCells(ServerLevel level, RestaurantData restaurant,
                                                       RestaurantCustomerEntity customer) {
        Set<BlockPos> cashiers = collectCashiers(level, restaurant);
        BlockPos base = customer.blockPosition();
        BlockPos start = null;
        for (BlockPos candidate : new BlockPos[]{base, base.below(), base.above()}) {
            if (restaurant.containsPos(candidate)
                    && QueuePathFinder.isCellWalkable(level, candidate, cashiers)) {
                start = candidate.immutable();
                break;
            }
        }
        Set<BlockPos> reachable = new HashSet<>();
        if (start == null) {
            return reachable;
        }
        int maxVisited = Math.max(64, ModConfig.PATH_MAX_VISITED_NODES.get());
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        reachable.add(start);
        queue.add(start);
        while (!queue.isEmpty() && reachable.size() < maxVisited) {
            BlockPos current = queue.poll();
            for (Direction dir : HORIZONTAL) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos next = new BlockPos(
                            current.getX() + dir.getStepX(),
                            current.getY() + dy,
                            current.getZ() + dir.getStepZ());
                    if (!restaurant.containsPos(next) || reachable.contains(next)) {
                        continue;
                    }
                    if (!QueuePathFinder.isCellWalkable(level, next, cashiers)) {
                        continue;
                    }
                    reachable.add(next);
                    queue.add(next);
                }
            }
        }
        return reachable;
    }

    private static boolean hasReachableNeighbor(RestaurantData restaurant, BlockPos seat, Set<BlockPos> reachable) {
        List<BlockPos> neighbors = new ArrayList<>();
        for (int dy = 0; dy <= 1; dy++) {
            for (Direction dir : HORIZONTAL) {
                neighbors.add(new BlockPos(seat.getX() + dir.getStepX(),
                        seat.getY() + (dy == 0 ? 0 : (dy == 1 ? 1 : -1)),
                        seat.getZ() + dir.getStepZ()));
            }
            if (dy == 0) {
                for (Direction dir : HORIZONTAL) {
                    neighbors.add(new BlockPos(seat.getX() + dir.getStepX(),
                            seat.getY() - 1, seat.getZ() + dir.getStepZ()));
                }
            }
        }
        for (BlockPos next : neighbors) {
            if (restaurant.containsPos(next) && reachable.contains(next)) {
                return true;
            }
        }
        return false;
    }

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
}
