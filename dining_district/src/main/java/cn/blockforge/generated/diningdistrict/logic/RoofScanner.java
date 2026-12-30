package cn.blockforge.generated.diningdistrict.logic;

import cn.blockforge.generated.diningdistrict.registry.ModConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 屋顶扫描器（阶段 3）。
 *
 * <p>规则（对应 PLAN.md 的保守假设）：</p>
 * <ol>
 *     <li>从玩家脚上方 1 格开始往上找，最多找 {@code roofScanHeight} 格，第一块
 *     “可当屋顶的方块”（完整方块 / 半砖 / 台阶）且它下方可通行，就是屋顶起点。</li>
 *     <li>以屋顶起点做 6 向 BFS，只连可当屋顶的方块；连通数至少
 *     {@code roofMinBlocks}（默认 45 块）才成功，最多数到 {@code roofMaxBlocks} 防卡顿。</li>
 *     <li>扫完第一层屋顶后，从这层屋顶上方继续往上找；只要还能识别出下一层合格屋顶，
 *     就当作下一层楼，一直重复直到再也找不到屋顶为止（最多 16 层，防死循环）。</li>
 *     <li>经营范围 AABB：XZ 取所有楼层屋顶投影的最小/最大坐标；Y 从最低一层屋顶下方
 *     {@code territoryHeight} 格，到最高一层屋顶。</li>
 *     <li>屋顶扫完以后还要通过 {@link BuildingValidator} 的“至少 3 面合格的墙”校验，
 *     才算真正识别成功。</li>
 * </ol>
 *
 * <p>为避免把和屋顶连着的墙也算进屋顶数量，BFS 只认同起始屋顶所在的那一层
 * （y 方向限制在 1 格范围内，不往上也不往下走）。台阶、半砖、活板门这类不完整
 * 方块本身就位于同一层里，所以照样能被数进屋顶。</p>
 */
public final class RoofScanner {
    /** 屋顶扫描失败的原因。 */
    public enum Failure {
        /** 没失败。 */
        NONE,
        /** 往上找了一圈都没发现屋顶。 */
        NO_ROOF,
        /** 找到屋顶了，但连通方块不够多。 */
        TOO_SMALL
    }

    /** 屋顶连通方块数的硬下限：无论配置文件里写多少，至少要有 45 块。 */
    public static final int MIN_ROOF_BLOCKS = 45;

    /** 最多识别多少层楼，防止异常建筑一直往上扫。 */
    private static final int MAX_FLOORS = 16;

    /** 屋顶计数只在这一层的高度范围内（y 偏差 0 格），防止把墙面算成屋顶。 */
    private static final int ROOF_Y_TOLERANCE = 0;

    private RoofScanner() {
    }

    /** 实际生效的屋顶最小连通数：配置值，但不会低于 45 块（兼容旧配置里留下的 15）。 */
    public static int configuredMinRoofBlocks() {
        return Math.max(MIN_ROOF_BLOCKS, ModConfig.ROOF_MIN_BLOCKS.get());
    }

    /** 扫描结果；失败时 {@code min/max} 为 null，仍会带上已找到的屋顶和数量便于提示。 */
    public static final class Result {
        private final Failure failure;
        private final List<BlockPos> roof;
        private final List<Integer> floorRoofYs;
        private final BlockPos min;
        private final BlockPos max;
        private final int roofCount;
        private final int required;
        private final int scanHeight;

        private Result(Failure failure, List<BlockPos> roof, List<Integer> floorRoofYs,
                       @Nullable BlockPos min, @Nullable BlockPos max,
                       int roofCount, int required, int scanHeight) {
            this.failure = failure;
            this.roof = Collections.unmodifiableList(roof);
            this.floorRoofYs = Collections.unmodifiableList(floorRoofYs);
            this.min = min;
            this.max = max;
            this.roofCount = roofCount;
            this.required = required;
            this.scanHeight = scanHeight;
        }

        private static Result fail(Failure failure, int required, int scanHeight) {
            return new Result(failure, new ArrayList<>(), new ArrayList<>(),
                    null, null, 0, required, scanHeight);
        }

        public boolean isSuccess() {
            return this.failure == Failure.NONE && this.min != null && this.max != null;
        }

        public Failure getFailure() {
            return this.failure;
        }

        /** 屋顶方块坐标列表（成功时用于写入餐厅数据）。 */
        public List<BlockPos> getRoof() {
            return this.roof;
        }

        @Nullable
        public BlockPos getMin() {
            return this.min;
        }

        @Nullable
        public BlockPos getMax() {
            return this.max;
        }

        public int getRoofCount() {
            return this.roofCount;
        }

        /** 每一层屋顶所在的 Y（从下到上）；识别到几层就有几个元素。 */
        public List<Integer> getFloorRoofYs() {
            return this.floorRoofYs;
        }

        /** 识别到的楼层总数（至少有屋顶成功时至少 1 层）。 */
        public int getFloorCount() {
            return this.floorRoofYs.size();
        }

        public int getRequired() {
            return this.required;
        }

        public int getScanHeight() {
            return this.scanHeight;
        }
    }

    /** 用当前模组配置扫描玩家脚下的建筑。 */
    public static Result scan(ServerLevel level, BlockPos origin) {
        return scan(level, origin,
                ModConfig.ROOF_SCAN_HEIGHT.get(),
                configuredMinRoofBlocks(),
                ModConfig.ROOF_MAX_BLOCKS.get(),
                ModConfig.TERRITORY_HEIGHT.get());
    }

    /**
     * 按显式参数扫描屋顶，方便测试或以后被命令调用。
     *
     * @param origin           扫描起点（一般传玩家脚的位置）
     * @param scanHeight       向上找屋顶的最大格数
     * @param minBlocks        屋顶至少需要多少块
     * @param maxBlocks        BFS 最多数多少块
     * @param territoryHeight  经营范围从屋顶向下延伸多少格
     */
    public static Result scan(ServerLevel level, BlockPos origin,
                              int scanHeight, int minBlocks, int maxBlocks, int territoryHeight) {
        if (level == null || origin == null) {
            return Result.fail(Failure.NO_ROOF, minBlocks, scanHeight);
        }

        List<BlockPos> roof = new ArrayList<>();
        List<Integer> floorRoofYs = new ArrayList<>();
        int searchBaseY = origin.getY();
        // 从第一层开始，每识别出一层屋顶就穿过屋顶继续往上找下一层，直到找不到为止。
        while (floorRoofYs.size() < MAX_FLOORS) {
            BlockPos searchOrigin = new BlockPos(origin.getX(), searchBaseY, origin.getZ());
            BlockPos roofStart = findRoofStart(level, searchOrigin, scanHeight);
            if (roofStart == null) {
                break;
            }
            List<BlockPos> layer = floodFillRoof(level, roofStart, Math.max(1, maxBlocks));
            int layerTopY = roofStart.getY();
            for (BlockPos pos : layer) {
                layerTopY = Math.max(layerTopY, pos.getY());
            }
            if (layer.size() < minBlocks) {
                if (floorRoofYs.isEmpty()) {
                    // 第一层就太小：和以前一样直接报屋顶太小。
                    return new Result(Failure.TOO_SMALL, layer, new ArrayList<>(),
                            null, null, layer.size(), minBlocks, scanHeight);
                }
                // 楼上误认到的小桌子/小棚子：不算一层，继续往上找真正的屋顶。
                searchBaseY = layerTopY;
                continue;
            }
            floorRoofYs.add(layerTopY);
            roof.addAll(layer);
            searchBaseY = layerTopY;
        }
        if (floorRoofYs.isEmpty()) {
            return Result.fail(Failure.NO_ROOF, minBlocks, scanHeight);
        }

        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        int minRoofY = Integer.MAX_VALUE;
        int maxRoofY = Integer.MIN_VALUE;
        for (BlockPos pos : roof) {
            minX = Math.min(minX, pos.getX());
            maxX = Math.max(maxX, pos.getX());
            minZ = Math.min(minZ, pos.getZ());
            maxZ = Math.max(maxZ, pos.getZ());
            minRoofY = Math.min(minRoofY, pos.getY());
            maxRoofY = Math.max(maxRoofY, pos.getY());
        }

        int minY = Math.max(level.getMinBuildHeight(), minRoofY - territoryHeight);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, maxRoofY);
        BlockPos min = new BlockPos(minX, minY, minZ);
        BlockPos max = new BlockPos(maxX, maxY, maxZ);
        return new Result(Failure.NONE, roof, floorRoofYs,
                min, max, roof.size(), minBlocks, scanHeight);
    }

    // ------------------------------------------------------------------
    // 找屋顶起点：从玩家往上一格一格找第一块可当屋顶的方块
    // ------------------------------------------------------------------

    @Nullable
    private static BlockPos findRoofStart(ServerLevel level, BlockPos origin, int scanHeight) {
        int startY = Math.max(level.getMinBuildHeight(), origin.getY() + 1);
        int topY = Math.min(level.getMaxBuildHeight() - 1, origin.getY() + Math.max(1, scanHeight));
        for (int y = startY; y <= topY; y++) {
            BlockPos pos = new BlockPos(origin.getX(), y, origin.getZ());
            BlockState state = level.getBlockState(pos);
            if (isRoofBlock(level, pos, state) && isPassableBelow(level, pos)) {
                return pos;
            }
        }
        return null;
    }

    /** 这个方块能不能当屋顶：完整方块、半砖或台阶。 */
    static boolean isRoofBlock(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir()) {
            return false;
        }
        if (state.is(BlockTags.SLABS) || state.is(BlockTags.STAIRS)) {
            return true;
        }
        return state.isSolid() && state.isCollisionShapeFullBlock(level, pos);
    }

    /** 屋顶下面是不是可以通行（空气或者没有碰撞箱的方块，例如火把、草）。 */
    private static boolean isPassableBelow(ServerLevel level, BlockPos pos) {
        BlockPos below = pos.below();
        BlockState state = level.getBlockState(below);
        return state.isAir() || state.getCollisionShape(level, below).isEmpty();
    }

    // ------------------------------------------------------------------
    // 6 向 BFS 连通的屋顶
    // ------------------------------------------------------------------

    private static List<BlockPos> floodFillRoof(ServerLevel level, BlockPos start, int maxBlocks) {
        int baseY = start.getY();
        int lowestY = baseY - ROOF_Y_TOLERANCE;

        List<BlockPos> roof = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        visited.add(start);
        queue.add(start);

        while (!queue.isEmpty() && roof.size() < maxBlocks) {
            BlockPos current = queue.poll();
            roof.add(current);

            for (Direction direction : Direction.values()) {
                BlockPos next = current.relative(direction);
                if (next.getY() > baseY || next.getY() < lowestY) {
                    // 屋顶只数起始那一层：不往上爬墙，也不往下把屋里的墙算进来。
                    continue;
                }
                if (!visited.add(next)) {
                    continue;
                }
                BlockState state = level.getBlockState(next);
                if (!isRoofBlock(level, next, state)) {
                    continue;
                }
                queue.add(next);
            }
        }
        return roof;
    }
}
