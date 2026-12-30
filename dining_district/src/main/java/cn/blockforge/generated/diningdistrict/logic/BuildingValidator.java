package cn.blockforge.generated.diningdistrict.logic;

import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.registry.ModConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 餐厅建筑完整性校验（阶段 3 加强）。
 *
 * <p>一家餐厅要能创建 / 开业，必须同时满足：</p>
 * <ol>
 *     <li>屋顶是连通的至少 {@code roofMinBlocks} 块（默认 45 块），
 *     并且这次重新校验时记录的屋顶方块都还在；</li>
 *     <li>四周（北 / 南 / 西 / 东）至少要有 {@code wallMinSides} 面（默认 3 面）
 *     合格的墙：整面墙从室内地板上一层砌到屋顶下方，只要整面墙里至少 2/5 的格子
 *     被挡人的方块盖住（也就是最多允许 3/5 的格子空缺；活板门、玻璃板、栅栏、门这些
 *     带碰撞箱的不完整方块都算挡人，按钮、展示框、线、火把这类不挡人的不算），
 *     这一面就算合格的墙。</li>
 * </ol>
 *
 * <p>允许屋顶有一圈 0~2 格的屋檐挑出，所以每一面墙会依次尝试往屋顶投影内侧缩
 * 0 / 1 / 2 格的位置；留门洞的那一面只要缺口不超过 3/5 也照样算墙，
 * 缺口更大的话可以当作入口那一面（四面里至少要有 3 面合格）。</p>
 */
public final class BuildingValidator {
    /** 墙体最少高度（从地板上一层到屋顶下一层，含两端）。 */
    public static final int MIN_WALL_HEIGHT = 2;
    /** 墙相对屋顶投影边缘最多往里缩几格（照顾屋檐挑出）。 */
    private static final int MAX_WALL_INSET = 2;
    /** 找不到地板时用来表示“未知”的哨兵值。 */
    public static final int UNKNOWN_FLOOR_Y = Integer.MIN_VALUE;

    private static final int NORTH = 0;
    private static final int SOUTH = 1;
    private static final int WEST = 2;
    private static final int EAST = 3;

    /** 校验失败的原因。 */
    public enum Failure {
        /** 没失败。 */
        NONE,
        /** 还没有屋顶记录（老存档没扫过）。 */
        NO_ROOF_DATA,
        /** 屋顶连通方块数不够。 */
        ROOF_TOO_SMALL,
        /** 记录的屋顶方块少了（被拆掉或换成了别的方块）。 */
        ROOF_BROKEN,
        /** 找不到室内地板。 */
        NO_FLOOR,
        /** 合格的墙不足 {@code wallMinSides} 面。 */
        WALLS_TOO_FEW
    }

    /** 校验结果，带上用于聊天提示的计数。 */
    public static final class Result {
        private final Failure failure;
        private final int roofCount;
        private final int roofRequired;
        private final int missingRoofBlocks;
        private final int completeWalls;
        private final int requiredWalls;

        private Result(Failure failure, int roofCount, int roofRequired, int missingRoofBlocks,
                       int completeWalls, int requiredWalls) {
            this.failure = failure;
            this.roofCount = roofCount;
            this.roofRequired = roofRequired;
            this.missingRoofBlocks = missingRoofBlocks;
            this.completeWalls = completeWalls;
            this.requiredWalls = requiredWalls;
        }

        public boolean isSuccess() {
            return this.failure == Failure.NONE;
        }

        public Failure getFailure() {
            return this.failure;
        }

        public int getRoofCount() {
            return this.roofCount;
        }

        public int getRoofRequired() {
            return this.roofRequired;
        }

        public int getMissingRoofBlocks() {
            return this.missingRoofBlocks;
        }

        public int getCompleteWalls() {
            return this.completeWalls;
        }

        public int getRequiredWalls() {
            return this.requiredWalls;
        }

        /** 把失败原因翻译成一句玩家能看懂的提示；成功时返回空文本。 */
        public Component describeFailure() {
            return switch (this.failure) {
                case NONE -> Component.empty();
                case NO_ROOF_DATA -> Component.translatable(
                        "message.dining_district.building.incomplete.no_roof");
                case ROOF_TOO_SMALL -> Component.translatable(
                        "message.dining_district.building.incomplete.roof_too_small",
                        this.roofCount, this.roofRequired);
                case ROOF_BROKEN -> Component.translatable(
                        "message.dining_district.building.incomplete.roof_missing",
                        this.missingRoofBlocks, this.roofCount);
                case NO_FLOOR -> Component.translatable(
                        "message.dining_district.building.incomplete.no_floor");
                case WALLS_TOO_FEW -> Component.translatable(
                        "message.dining_district.building.incomplete.walls",
                        this.completeWalls, this.requiredWalls);
            };
        }
    }

    private BuildingValidator() {
    }

    // ------------------------------------------------------------------
    // 对外校验入口
    // ------------------------------------------------------------------

    /**
     * 营业执照刚扫完屋顶时用：屋顶已经是新扫出来的，只需要再检查墙体和地板。
     *
     * @param floorY 室内地板方块所在的 Y（未知时传 {@link #UNKNOWN_FLOOR_Y}）
     */
    public static Result validateScan(ServerLevel level, List<BlockPos> roof, BlockPos min, BlockPos max, int floorY) {
        int requiredRoof = RoofScanner.configuredMinRoofBlocks();
        int requiredWalls = configuredMinWalls();
        int roofCount = roof == null ? 0 : roof.size();
        if (roofCount < requiredRoof || min == null || max == null) {
            return new Result(Failure.ROOF_TOO_SMALL, roofCount, requiredRoof, 0, 0, requiredWalls);
        }
        // 多层建筑里每一层屋顶都至少要够大，不能只靠总块数凑数。
        int smallestLayer = smallestRoofLayerSize(roof);
        if (smallestLayer < requiredRoof) {
            return new Result(Failure.ROOF_TOO_SMALL, smallestLayer, requiredRoof, 0, 0, requiredWalls);
        }
        if (floorY == UNKNOWN_FLOOR_Y) {
            return new Result(Failure.NO_FLOOR, roofCount, requiredRoof, 0, 0, requiredWalls);
        }
        int completeWalls = countCompleteWalls(level, roof, min, max, floorY);
        if (completeWalls < requiredWalls) {
            return new Result(Failure.WALLS_TOO_FEW, roofCount, requiredRoof, 0, completeWalls, requiredWalls);
        }
        return new Result(Failure.NONE, roofCount, requiredRoof, 0, completeWalls, requiredWalls);
    }

    /**
     * 餐厅每次开业前检查建筑是否还完整。
     *
     * @param fallbackFloorY 记录里没有地板高度时，用玩家当前脚下的地板兜底；
     *                       也未知时再到室内采样推断
     */
    public static Result validateStored(ServerLevel level, RestaurantData data, int fallbackFloorY) {
        int requiredRoof = RoofScanner.configuredMinRoofBlocks();
        int requiredWalls = configuredMinWalls();
        if (data == null) {
            return new Result(Failure.NO_ROOF_DATA, 0, requiredRoof, 0, 0, requiredWalls);
        }
        List<BlockPos> roof = data.getRoof();
        BlockPos min = data.getMin();
        BlockPos max = data.getMax();
        if (roof == null || roof.isEmpty() || min == null || max == null) {
            return new Result(Failure.NO_ROOF_DATA, 0, requiredRoof, 0, 0, requiredWalls);
        }
        // 老存档的屋顶记录里可能混进了连着屋顶的墙（低 1~2 格），只按最高的那一层算；
        // 新存档按记录的每一层屋顶分别校验，任何一层少了都要失败。
        List<List<BlockPos>> layers = data.getRoofLayers();
        if (layers.isEmpty()) {
            return new Result(Failure.NO_ROOF_DATA, 0, requiredRoof, 0, 0, requiredWalls);
        }
        int roofCount = 0;
        int missing = 0;
        for (List<BlockPos> layer : layers) {
            if (layer == null || layer.size() < requiredRoof) {
                int layerCount = layer == null ? 0 : layer.size();
                return new Result(Failure.ROOF_TOO_SMALL, layerCount, requiredRoof, 0, 0, requiredWalls);
            }
            roofCount += layer.size();
            for (BlockPos pos : layer) {
                if (pos == null) {
                    missing++;
                    continue;
                }
                if (!RoofScanner.isRoofBlock(level, pos, level.getBlockState(pos))) {
                    missing++;
                }
            }
        }
        if (missing > 0) {
            return new Result(Failure.ROOF_BROKEN, roofCount, requiredRoof, missing, 0, requiredWalls);
        }

        int floorY = data.getFloorY();
        if (floorY == UNKNOWN_FLOOR_Y) {
            floorY = fallbackFloorY;
        }
        if (floorY == UNKNOWN_FLOOR_Y) {
            floorY = inferFloorY(level, roof, min, max);
        }
        if (floorY == UNKNOWN_FLOOR_Y) {
            return new Result(Failure.NO_FLOOR, roofCount, requiredRoof, 0, 0, requiredWalls);
        }
        int completeWalls = countCompleteWalls(level, roof, min, max, floorY);
        if (completeWalls < requiredWalls) {
            return new Result(Failure.WALLS_TOO_FEW, roofCount, requiredRoof, 0, completeWalls, requiredWalls);
        }
        if (data.getFloorY() == UNKNOWN_FLOOR_Y) {
            // 顺手把这次推断 / 玩家脚下得到的地板高度记住，下次校验更准。
            data.setFloorY(floorY);
        }
        return new Result(Failure.NONE, roofCount, requiredRoof, 0, completeWalls, requiredWalls);
    }

    // ------------------------------------------------------------------
    // 地板定位
    // ------------------------------------------------------------------

    /**
     * 从给定位置（一般传玩家脚所在方块）往下找第一块有碰撞箱的方块，当作室内地板。
     * 找不到返回 {@link #UNKNOWN_FLOOR_Y}。
     */
    public static int findFloorY(ServerLevel level, BlockPos origin) {
        if (level == null || origin == null) {
            return UNKNOWN_FLOOR_Y;
        }
        int bottom = level.getMinBuildHeight();
        for (int y = origin.getY(); y >= bottom; y--) {
            BlockPos pos = new BlockPos(origin.getX(), y, origin.getZ());
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() && !state.getCollisionShape(level, pos).isEmpty()) {
                return y;
            }
        }
        return UNKNOWN_FLOOR_Y;
    }

    /** 老存档没有记录地板高度时，到室内几个采样点从屋顶下方往下找地板，取最低的那个。 */
    private static int inferFloorY(ServerLevel level, List<BlockPos> roof, BlockPos min, BlockPos max) {
        Map<Long, Integer> roofBottom = roofBottomMap(roof);
        int minRoofY = Integer.MAX_VALUE;
        for (BlockPos pos : roof) {
            if (pos != null) {
                minRoofY = Math.min(minRoofY, pos.getY());
            }
        }
        if (minRoofY == Integer.MAX_VALUE) {
            return UNKNOWN_FLOOR_Y;
        }
        // 墙最多往里缩 2 格，所以从边缘再往里 3 格开始采样，避免把墙当成地板。
        int sampleInset = MAX_WALL_INSET + 1;
        int x1 = min.getX() + sampleInset;
        int x2 = max.getX() - sampleInset;
        int z1 = min.getZ() + sampleInset;
        int z2 = max.getZ() - sampleInset;
        if (x1 > x2) {
            x1 = (min.getX() + max.getX()) / 2;
            x2 = x1;
        }
        if (z1 > z2) {
            z1 = (min.getZ() + max.getZ()) / 2;
            z2 = z1;
        }
        int[][] samples = {
                {(x1 + x2) / 2, (z1 + z2) / 2},
                {x1, z1},
                {x2, z1},
                {x1, z2},
                {x2, z2}
        };
        int bottom = min.getY();
        int best = UNKNOWN_FLOOR_Y;
        for (int[] sample : samples) {
            int x = sample[0];
            int z = sample[1];
            Integer roofY = roofBottom.get(columnKey(x, z));
            int top = (roofY != null ? roofY : minRoofY) - 1;
            for (int y = top; y >= bottom; y--) {
                BlockPos pos = new BlockPos(x, y, z);
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() && !state.getCollisionShape(level, pos).isEmpty()) {
                    if (best == UNKNOWN_FLOOR_Y || y < best) {
                        best = y;
                    }
                    break;
                }
            }
        }
        return best;
    }

    // ------------------------------------------------------------------
    // 墙体校验
    // ------------------------------------------------------------------

    /** 四面墙里有几面是合格的（每面最多允许 3/5 的格子没有挡人方块）。 */
    private static int countCompleteWalls(ServerLevel level, List<BlockPos> roof,
                                          BlockPos min, BlockPos max, int floorY) {
        int roofY = roofTopY(roof);
        if (roofY == Integer.MAX_VALUE) {
            return 0;
        }
        // 所有墙都用同一个屋顶高度来量，避免某面墙上面没有屋顶时被量矮。
        int wallHeight = roofY - 1 - floorY;
        if (wallHeight < MIN_WALL_HEIGHT) {
            return 0;
        }
        int count = 0;
        for (int side = 0; side < 4; side++) {
            for (int inset = 0; inset <= MAX_WALL_INSET; inset++) {
                if (isSideAcceptable(level, min, max, floorY, wallHeight, side, inset)) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    /**
     * 检查某一面墙在指定内缩量下是否合格：整面墙的格子（宽度 × 高度）里，
     * 最多 3/5 可以没有被有碰撞箱的方块挡住（至少要有 2/5 被挡住）。
     */
    private static boolean isSideAcceptable(ServerLevel level, BlockPos min, BlockPos max,
                                            int floorY, int wallHeight, int side, int inset) {
        int x1 = min.getX() + inset;
        int x2 = max.getX() - inset;
        int z1 = min.getZ() + inset;
        int z2 = max.getZ() - inset;
        if (x2 < x1 || z2 < z1) {
            return false;
        }
        // 至少 2x2 的占地面积才围得出四面墙。
        if (x2 - x1 < 1 || z2 - z1 < 1) {
            return false;
        }
        int from = floorY + 1;
        int to = floorY + wallHeight;
        int total = 0;
        int covered = 0;
        switch (side) {
            case NORTH -> {
                for (int x = x1; x <= x2; x++) {
                    for (int y = from; y <= to; y++) {
                        total++;
                        if (isWallBlock(level, new BlockPos(x, y, z1))) {
                            covered++;
                        }
                    }
                }
            }
            case SOUTH -> {
                for (int x = x1; x <= x2; x++) {
                    for (int y = from; y <= to; y++) {
                        total++;
                        if (isWallBlock(level, new BlockPos(x, y, z2))) {
                            covered++;
                        }
                    }
                }
            }
            case WEST -> {
                for (int z = z1; z <= z2; z++) {
                    for (int y = from; y <= to; y++) {
                        total++;
                        if (isWallBlock(level, new BlockPos(x1, y, z))) {
                            covered++;
                        }
                    }
                }
            }
            case EAST -> {
                for (int z = z1; z <= z2; z++) {
                    for (int y = from; y <= to; y++) {
                        total++;
                        if (isWallBlock(level, new BlockPos(x2, y, z))) {
                            covered++;
                        }
                    }
                }
            }
            default -> {
                return false;
            }
        }
        if (total == 0) {
            return false;
        }
        // 没被挡住的格子最多 3/5（例如一个门洞、一排活板门、一段玻璃板都算被挡住）。
        return (total - covered) * 5 <= total * 3;
    }

    /** 屋顶记录里最高的那一层 Y；新扫描的屋顶只有一层，正好返回它。 */
    /** 一组屋顶坐标里，同一 Y 为一层，返回最小那一层的方块数（空列表返回 0）。 */
    private static int smallestRoofLayerSize(List<BlockPos> roof) {
        if (roof == null || roof.isEmpty()) {
            return 0;
        }
        Map<Integer, Integer> counts = new HashMap<>();
        for (BlockPos pos : roof) {
            if (pos != null) {
                counts.merge(pos.getY(), 1, Integer::sum);
            }
        }
        int smallest = Integer.MAX_VALUE;
        for (int count : counts.values()) {
            smallest = Math.min(smallest, count);
        }
        return smallest == Integer.MAX_VALUE ? 0 : smallest;
    }

    private static int roofTopY(List<BlockPos> roof) {
        int top = Integer.MIN_VALUE;
        if (roof != null) {
            for (BlockPos pos : roof) {
                if (pos != null && pos.getY() > top) {
                    top = pos.getY();
                }
            }
        }
        return top == Integer.MIN_VALUE ? Integer.MAX_VALUE : top;
    }

    /**
     * 能当墙的方块：非空气且能挡住人（有碰撞箱）。完整方块、玻璃块、玻璃板、栅栏、
     * 铁栏杆、关着的活板门这些不完整方块都能算；空气、按钮、展示框、线、火把、花、水
     * 这类挡不住人的不算，墙面空缺就靠“每面最多 3/5 空缺”来容忍。
     */
    private static boolean isWallBlock(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && !state.getCollisionShape(level, pos).isEmpty();
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    private static int configuredMinWalls() {
        int value = ModConfig.WALL_MIN_SIDES.get();
        return Math.max(3, Math.min(4, value));
    }

    /** 每个 XZ 坐标上最低的那块屋顶（斜屋顶 / 台阶屋顶也能按列找到正确的高度）。 */
    private static Map<Long, Integer> roofBottomMap(List<BlockPos> roof) {
        Map<Long, Integer> map = new HashMap<>();
        if (roof == null) {
            return map;
        }
        for (BlockPos pos : roof) {
            if (pos == null) {
                continue;
            }
            long key = columnKey(pos.getX(), pos.getZ());
            Integer current = map.get(key);
            if (current == null || pos.getY() < current) {
                map.put(key, pos.getY());
            }
        }
        return map;
    }

    private static long columnKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }
}
