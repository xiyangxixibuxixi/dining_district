package cn.blockforge.generated.diningdistrict.data;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 一家餐厅的全部持久化数据（对应一个营业执照）。
 *
 * <p>NBT 结构（见 PLAN.md）：</p>
 * <pre>{@code
 * { Id: <uuid>, Owner: <uuid>, Reputation: 20,
 *   Roof: [[x,y,z], ...], Doors: [[x,y,z], ...],
 *   Min: [x,y,z], Max: [x,y,z], FloorY: 63,
 *   Menu: [ { Food, Base, Price, Enabled } ],
 *   Allowed: ["minecraft:pig", ...],
 *   Cashiers: [[x,y,z], ...],
 *   Seats: [ { Pos: [x,y,z], User: "<customerUuid>" } ],
 *   Customers: ["<uuid>", ...],
 *   SpawnCooldown: 0 }
 * }</pre>
 *
 * <p>阶段 1 只做数据容器与读写；屋顶扫描、门设置、座位寻找等逻辑分别在阶段 3/7 实现。</p>
 */
public final class RestaurantData {
    /** 一家餐厅最多 2 个门。 */
    public static final int MAX_DOORS = 2;

    private static final String TAG_ID = "Id";
    private static final String TAG_OWNER = "Owner";
    private static final String TAG_REPUTATION = "Reputation";
    private static final String TAG_OVERFLOW_REPUTATION = "OverflowReputation";
    private static final String TAG_ROOF = "Roof";
    private static final String TAG_DOORS = "Doors";
    private static final String TAG_MIN = "Min";
    private static final String TAG_MAX = "Max";
    private static final String TAG_FLOOR_Y = "FloorY";
    private static final String TAG_MENU = "Menu";
    private static final String TAG_ALLOWED = "Allowed";
    private static final String TAG_CASHIERS = "Cashiers";
    private static final String TAG_SEATS = "Seats";
    private static final String TAG_CUSTOMERS = "Customers";
    private static final String TAG_SPAWN_COOLDOWN = "SpawnCooldown";
    private static final String TAG_OPEN = "Open";
    private static final String TAG_QUEUE_PATHS = "QueuePaths";
    private static final String TAG_WAIT_OCCUPANTS = "WaitOccupants";
    private static final String TAG_TOTAL_EARNED = "TotalEarned";
    private static final String TAG_FLOOR_ROOF_YS = "FloorRoofYs";
    private static final String TAG_CHAIRS = "Chairs";

    private final UUID id;
    private final UUID owner;

    private int reputation;
    /**
     * 声望达到上限后“溢出”出来的声望点数：不会消失，而是按配置换算成下一位特殊顾客的触发概率，
     * 每次真的刷出特殊顾客时清零重新积累。
     */
    private int overflowReputation;
    /** 这家餐厅从开店到现在累计赚取的所有积分（只增不减，界面按它换算绿宝石）。 */
    private int totalEarned;
    private BlockPos min;
    private BlockPos max;
    /**
     * 识别时记录的室内地板方块 Y（踩在地板上的那一层）；老存档没有这个字段时为
     * {@code Integer.MIN_VALUE}，开业校验时会用玩家脚下的地板兜底或到室内采样推断。
     */
    private int floorY = Integer.MIN_VALUE;

    private final List<BlockPos> roof = new ArrayList<>();
    /** 每一层屋顶所在的 Y（从下到上）；老存档没有这个字段时为空，按单层处理。 */
    private final List<Integer> floorRoofYs = new ArrayList<>();
    private final List<BlockPos> doors = new ArrayList<>();
    /** 被椅子设置器右键登记过的椅子坐标（顾客现在只坐这些椅子）。 */
    private final List<BlockPos> chairs = new ArrayList<>();
    private final List<MenuEntry> menu = new ArrayList<>();
    private final List<ResourceLocation> allowedEntityIds = new ArrayList<>();
    private final List<BlockPos> cashiers = new ArrayList<>();
    /** 已占用的座位：座位坐标 -> 顾客 UUID。 */
    private final Map<BlockPos, UUID> seats = new LinkedHashMap<>();
    private final Set<UUID> customers = new LinkedHashSet<>();

    private int spawnCooldown;
    /** 是否正在营业：只有营业中才会从门刷新新顾客（营业牌切换）。默认打烊。 */
    private boolean open;

    /**
     * 排队路径缓存（阶段 6 重构）：每个门最多一条“门 → 收银机最终路径点”的最优路径，
     * 路径上的方块就是等待点队列。随餐厅存档一起保存，读档后标记为待重算。
     */
    private final List<QueuePath> queuePaths = new ArrayList<>();
    /**
     * 等待点占用表：等待点方块坐标 -> 占用它的顾客 UUID。
     * 全局按坐标记录，避免两条门路径共用同一个格子时被重复占位。
     */
    private final Map<BlockPos, UUID> waitPointOccupants = new LinkedHashMap<>();
    /** 路径缓存是否需要重算（运行期标记，不写入存档）。 */
    private transient boolean pathsDirty = true;
    /** 上次校验缓存路径的 world game time（运行期标记，不写入存档）。 */
    private transient long lastPathValidateTick;

    public RestaurantData(UUID id, UUID owner, BlockPos min, BlockPos max) {
        this.id = id;
        this.owner = owner;
        setTerritory(min, max);
    }

    // ------------------------------------------------------------------
    // 基本字段
    // ------------------------------------------------------------------

    public UUID getId() {
        return this.id;
    }

    public UUID getOwner() {
        return this.owner;
    }

    public int getReputation() {
        return this.reputation;
    }

    public void setReputation(int reputation) {
        this.reputation = reputation;
    }

    /** 已积累的溢出声望点数（换算成下一位特殊顾客的概率，刷出特殊顾客后清零）。 */
    public int getOverflowReputation() {
        return this.overflowReputation;
    }

    public void setOverflowReputation(int overflowReputation) {
        this.overflowReputation = Math.max(0, overflowReputation);
    }

    /** 累加溢出声望；负数或 0 不处理。 */
    public void addOverflowReputation(int amount) {
        if (amount > 0) {
            this.overflowReputation += amount;
        }
    }

    /** 特殊顾客刷新后清空积累的概率（相当于清空溢出声望）。 */
    public void clearOverflowReputation() {
        this.overflowReputation = 0;
    }

    /** 这家餐厅从开店到现在累计赚取的所有积分。 */
    public int getTotalEarned() {
        return Math.max(0, this.totalEarned);
    }

    public void setTotalEarned(int totalEarned) {
        this.totalEarned = Math.max(0, totalEarned);
    }

    /** 顾客买单时把本次订单的积分累加进累计总积分（防溢出）。 */
    public void addTotalEarned(int amount) {
        if (amount <= 0) {
            return;
        }
        long sum = (long) this.totalEarned + amount;
        this.totalEarned = (int) Math.min(Integer.MAX_VALUE, sum);
    }

    public int getSpawnCooldown() {
        return this.spawnCooldown;
    }

    public void setSpawnCooldown(int spawnCooldown) {
        this.spawnCooldown = Math.max(0, spawnCooldown);
    }

    /** 这家餐厅现在是否营业中。 */
    public boolean isOpen() {
        return this.open;
    }

    /** 切换营业 / 打烊状态；只有营业中才会从门刷新顾客。 */
    public void setOpen(boolean open) {
        if (this.open != open) {
            this.open = open;
            this.markPathsDirty();
        }
    }

    // ------------------------------------------------------------------
    // 经营范围和屋顶 / 门
    // ------------------------------------------------------------------

    @Nullable
    public BlockPos getMin() {
        return this.min;
    }

    @Nullable
    public BlockPos getMax() {
        return this.max;
    }

    /** 设置经营范围 AABB（自动把两角规范成 min <= max）。 */
    public void setTerritory(BlockPos a, BlockPos b) {
        // 经营范围变了，旧的排队路径需要重算。
        if (a == null || b == null) {
            this.min = null;
            this.max = null;
            return;
        }
        this.min = new BlockPos(
                Math.min(a.getX(), b.getX()),
                Math.min(a.getY(), b.getY()),
                Math.min(a.getZ(), b.getZ()));
        this.max = new BlockPos(
                Math.max(a.getX(), b.getX()),
                Math.max(a.getY(), b.getY()),
                Math.max(a.getZ(), b.getZ()));
        this.markPathsDirty();
    }

    /** 识别时记录的室内地板 Y；{@code Integer.MIN_VALUE} 表示还没记录。 */
    public int getFloorY() {
        return this.floorY;
    }

    public boolean hasFloorY() {
        return this.floorY != Integer.MIN_VALUE;
    }

    public void setFloorY(int floorY) {
        this.floorY = floorY;
    }

    /** 坐标是否落在经营范围内（AABB 闭区间）。 */
    public boolean containsPos(BlockPos pos) {
        if (pos == null || this.min == null || this.max == null) {
            return false;
        }
        return pos.getX() >= this.min.getX() && pos.getX() <= this.max.getX()
                && pos.getY() >= this.min.getY() && pos.getY() <= this.max.getY()
                && pos.getZ() >= this.min.getZ() && pos.getZ() <= this.max.getZ();
    }

    public List<BlockPos> getRoof() {
        return this.roof;
    }

    public void setRoof(Collection<BlockPos> positions) {
        setRoof(positions, null);
    }

    /** 写入所有楼层的屋顶方块，以及每层屋顶所在的 Y（从下到上）。 */
    public void setRoof(Collection<BlockPos> positions, @Nullable Collection<Integer> floorYs) {
        this.roof.clear();
        if (positions != null) {
            for (BlockPos pos : positions) {
                if (pos != null) {
                    this.roof.add(pos.immutable());
                }
            }
        }
        this.floorRoofYs.clear();
        if (floorYs != null) {
            for (Integer y : floorYs) {
                if (y != null && !this.floorRoofYs.contains(y)) {
                    this.floorRoofYs.add(y);
                }
            }
        }
        this.markPathsDirty();
    }

    /** 每层屋顶所在的 Y（从下到上）；老存档可能为空。 */
    public List<Integer> getFloorRoofYs() {
        return this.floorRoofYs;
    }

    /** 这家餐厅识别到几层；老存档没有分层记录时按 1 层算。 */
    public int getFloorCount() {
        if (!this.floorRoofYs.isEmpty()) {
            return this.floorRoofYs.size();
        }
        return this.roof.isEmpty() ? 0 : 1;
    }

    /**
     * 按楼层的屋顶分组：新存档按记录的每层屋顶 Y 分组；
     * 老存档没有分层记录时只取最高的一层（和以前只认最高屋顶的校验逻辑一致）。
     */
    public List<List<BlockPos>> getRoofLayers() {
        List<List<BlockPos>> layers = new ArrayList<>();
        if (this.roof.isEmpty()) {
            return layers;
        }
        if (!this.floorRoofYs.isEmpty()) {
            for (Integer y : this.floorRoofYs) {
                if (y == null) {
                    continue;
                }
                List<BlockPos> layer = new ArrayList<>();
                for (BlockPos pos : this.roof) {
                    if (pos != null && pos.getY() == y) {
                        layer.add(pos);
                    }
                }
                if (!layer.isEmpty()) {
                    layers.add(layer);
                }
            }
            if (!layers.isEmpty()) {
                return layers;
            }
        }
        int top = Integer.MIN_VALUE;
        for (BlockPos pos : this.roof) {
            if (pos != null && pos.getY() > top) {
                top = pos.getY();
            }
        }
        List<BlockPos> topLayer = new ArrayList<>();
        for (BlockPos pos : this.roof) {
            if (pos != null && pos.getY() == top) {
                topLayer.add(pos);
            }
        }
        if (!topLayer.isEmpty()) {
            layers.add(topLayer);
        }
        return layers;
    }

    public List<BlockPos> getDoors() {
        return this.doors;
    }

    public int getDoorCount() {
        return this.doors.size();
    }

    public boolean hasDoor(BlockPos pos) {
        return pos != null && this.doors.contains(pos);
    }

    /** 添加一个门；已达到上限或已存在时返回 false。 */
    public boolean addDoor(BlockPos pos) {
        if (pos == null || this.doors.contains(pos) || this.doors.size() >= MAX_DOORS) {
            return false;
        }
        this.doors.add(pos.immutable());
        this.markPathsDirty();
        return true;
    }

    /** 取消一个门；返回是否真的移除了。 */
    public boolean removeDoor(BlockPos pos) {
        boolean removed = pos != null && this.doors.remove(pos);
        if (removed) {
            this.markPathsDirty();
        }
        return removed;
    }

    // ------------------------------------------------------------------
    // 椅子（被椅子设置器右键登记，顾客只坐这些方块）
    // ------------------------------------------------------------------

    public List<BlockPos> getChairs() {
        return this.chairs;
    }

    public boolean isChair(BlockPos pos) {
        return pos != null && this.chairs.contains(pos);
    }

    /** 把某个方块登记成椅子；已经是椅子时返回 false。 */
    public boolean addChair(BlockPos pos) {
        if (pos == null || this.chairs.contains(pos)) {
            return false;
        }
        this.chairs.add(pos.immutable());
        return true;
    }

    /** 取消某个方块的椅子登记；返回是否真的移除了。 */
    public boolean removeChair(BlockPos pos) {
        return pos != null && this.chairs.remove(pos);
    }

    // ------------------------------------------------------------------
    // 菜单 / 白名单 / 收银机
    // ------------------------------------------------------------------

    public List<MenuEntry> getMenu() {
        return this.menu;
    }

    public void setMenu(Collection<MenuEntry> entries) {
        this.menu.clear();
        if (entries != null) {
            for (MenuEntry entry : entries) {
                if (entry != null && entry.getFood() != null) {
                    this.menu.add(entry.copy());
                }
            }
        }
    }

    /** 只返回启用中的菜品（顾客点单时用）。 */
    public List<MenuEntry> getEnabledMenu() {
        List<MenuEntry> result = new ArrayList<>();
        for (MenuEntry entry : this.menu) {
            if (entry != null && entry.isEnabled() && entry.getFood() != null) {
                result.add(entry);
            }
        }
        return result;
    }

    /** 这家餐厅有没有已经绑定、且至少有一道启用中的菜（没有时不许点单）。 */
    public boolean hasEnabledMenu() {
        for (MenuEntry entry : this.menu) {
            if (entry != null && entry.isEnabled() && entry.getFood() != null) {
                return true;
            }
        }
        return false;
    }

    public List<ResourceLocation> getAllowedEntityIds() {
        return this.allowedEntityIds;
    }

    public void setAllowedEntityIds(Collection<ResourceLocation> ids) {
        this.allowedEntityIds.clear();
        if (ids != null) {
            for (ResourceLocation id : ids) {
                if (id != null && !this.allowedEntityIds.contains(id)) {
                    this.allowedEntityIds.add(id);
                }
            }
        }
    }

    public List<BlockPos> getCashiers() {
        return this.cashiers;
    }

    public boolean addCashier(BlockPos pos) {
        if (pos == null || this.cashiers.contains(pos)) {
            return false;
        }
        this.cashiers.add(pos.immutable());
        this.markPathsDirty();
        return true;
    }

    public boolean removeCashier(BlockPos pos) {
        boolean removed = pos != null && this.cashiers.remove(pos);
        if (removed) {
            this.markPathsDirty();
        }
        return removed;
    }

    // ------------------------------------------------------------------
    // 座位 / 顾客
    // ------------------------------------------------------------------

    public Map<BlockPos, UUID> getSeats() {
        return this.seats;
    }

    /** 占用座位；座位已被占用时返回 false。 */
    public boolean occupySeat(BlockPos seatPos, UUID customerId) {
        if (seatPos == null || customerId == null || this.seats.containsKey(seatPos)) {
            return false;
        }
        this.seats.put(seatPos.immutable(), customerId);
        return true;
    }

    public boolean isSeatOccupied(BlockPos seatPos) {
        return seatPos != null && this.seats.containsKey(seatPos);
    }

    @Nullable
    public UUID getSeatUser(BlockPos seatPos) {
        return seatPos == null ? null : this.seats.get(seatPos);
    }

    public void releaseSeat(BlockPos seatPos) {
        if (seatPos != null) {
            this.seats.remove(seatPos);
        }
    }

    /** 找到某个顾客占用的座位；没有则返回 null。 */
    @Nullable
    public BlockPos findSeatOfCustomer(UUID customerId) {
        if (customerId == null) {
            return null;
        }
        for (Map.Entry<BlockPos, UUID> entry : this.seats.entrySet()) {
            if (customerId.equals(entry.getValue())) {
                return entry.getKey();
            }
        }
        return null;
    }

    public Set<UUID> getCustomers() {
        return this.customers;
    }

    public boolean addCustomer(UUID customerId) {
        return customerId != null && this.customers.add(customerId);
    }

    public boolean removeCustomer(UUID customerId) {
        return customerId != null && this.customers.remove(customerId);
    }

    // ------------------------------------------------------------------
    // 排队路径缓存 / 等待点占用（阶段 6 重构）
    // ------------------------------------------------------------------

    public List<QueuePath> getQueuePaths() {
        return this.queuePaths;
    }

    public void setQueuePaths(Collection<QueuePath> paths) {
        this.queuePaths.clear();
        if (paths != null) {
            for (QueuePath path : paths) {
                if (path != null && !path.isEmpty()) {
                    this.queuePaths.add(path);
                }
            }
        }
    }

    public boolean arePathsDirty() {
        return this.pathsDirty;
    }

    public void markPathsDirty() {
        this.pathsDirty = true;
    }

    public void clearPathsDirty() {
        this.pathsDirty = false;
    }

    public long getLastPathValidateTick() {
        return this.lastPathValidateTick;
    }

    public void setLastPathValidateTick(long tick) {
        this.lastPathValidateTick = tick;
    }

    /** 等待点占用表（等待点坐标 -> 顾客 UUID），修改后记得让餐厅存档变脏。 */
    public Map<BlockPos, UUID> getWaitPointOccupants() {
        return this.waitPointOccupants;
    }

    /** 找一条指定门 + 收银机的路径；没有返回 null。 */
    @Nullable
    public QueuePath findPath(BlockPos door, BlockPos cashier) {
        if (door == null || cashier == null) {
            return null;
        }
        for (QueuePath path : this.queuePaths) {
            if (path.matches(door, cashier)) {
                return path;
            }
        }
        return null;
    }

    /** 找一个包含指定等待点的路径；没有返回 null。 */
    @Nullable
    public QueuePath findPathContaining(BlockPos waitPoint) {
        if (waitPoint == null) {
            return null;
        }
        for (QueuePath path : this.queuePaths) {
            if (path.indexOf(waitPoint) >= 0) {
                return path;
            }
        }
        return null;
    }

    /** 等待点是否被别的顾客占用（ignore 传自己 UUID 时不算被占）。 */
    public boolean isWaitPointOccupied(BlockPos pos, @Nullable UUID ignore) {
        if (pos == null) {
            return false;
        }
        UUID owner = this.waitPointOccupants.get(pos);
        return owner != null && !owner.equals(ignore);
    }

    /** 占用一个等待点；已经被别的顾客占用时返回 false。 */
    public boolean occupyWaitPoint(BlockPos pos, UUID customerId) {
        if (pos == null || customerId == null) {
            return false;
        }
        BlockPos key = pos.immutable();
        UUID owner = this.waitPointOccupants.get(key);
        if (owner != null && !owner.equals(customerId)) {
            return false;
        }
        this.waitPointOccupants.put(key, customerId);
        return true;
    }

    /** 释放某个顾客对某个等待点的占用（不是他占的就不动）。 */
    public void releaseWaitPoint(BlockPos pos, UUID customerId) {
        if (pos == null || customerId == null) {
            return;
        }
        UUID owner = this.waitPointOccupants.get(pos);
        if (customerId.equals(owner)) {
            this.waitPointOccupants.remove(pos);
        }
    }

    /** 释放某个顾客占用的所有等待点。 */
    public void releaseWaitPointsOf(UUID customerId) {
        if (customerId == null) {
            return;
        }
        this.waitPointOccupants.entrySet().removeIf(entry -> customerId.equals(entry.getValue()));
    }

    /** 只保留仍然存在于当前路径里的占用记录（路径重算后清理掉失效的格子）。 */
    public void retainWaitPoints(Collection<BlockPos> validCells) {
        if (validCells == null) {
            this.waitPointOccupants.clear();
            return;
        }
        this.waitPointOccupants.keySet().removeIf(pos -> !validCells.contains(pos));
    }

    /** 统计某台收银机前面排队的人数（占用中的等待点数）。 */
    public int countOccupantsForCashier(BlockPos cashierPos) {
        if (cashierPos == null) {
            return 0;
        }
        int count = 0;
        for (QueuePath path : this.queuePaths) {
            if (!path.getCashierPos().equals(cashierPos)) {
                continue;
            }
            for (BlockPos cell : path.getWaitPoints()) {
                if (this.waitPointOccupants.containsKey(cell)) {
                    count++;
                }
            }
        }
        return count;
    }

    // ------------------------------------------------------------------
    // NBT 读写
    // ------------------------------------------------------------------

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID(TAG_ID, this.id);
        tag.putUUID(TAG_OWNER, this.owner);
        tag.putInt(TAG_REPUTATION, this.reputation);
        tag.putInt(TAG_OVERFLOW_REPUTATION, this.overflowReputation);
        tag.putInt(TAG_TOTAL_EARNED, this.totalEarned);
        tag.put(TAG_ROOF, writePosList(this.roof));
        int[] roofYs = new int[this.floorRoofYs.size()];
        for (int i = 0; i < roofYs.length; i++) {
            roofYs[i] = this.floorRoofYs.get(i);
        }
        tag.putIntArray(TAG_FLOOR_ROOF_YS, roofYs);
        tag.put(TAG_DOORS, writePosList(this.doors));
        tag.put(TAG_CHAIRS, writePosList(this.chairs));
        putPos(tag, TAG_MIN, this.min);
        putPos(tag, TAG_MAX, this.max);
        if (this.floorY != Integer.MIN_VALUE) {
            tag.putInt(TAG_FLOOR_Y, this.floorY);
        }

        ListTag menuList = new ListTag();
        for (MenuEntry entry : this.menu) {
            CompoundTag saved = entry.save();
            if (saved != null) {
                menuList.add(saved);
            }
        }
        tag.put(TAG_MENU, menuList);

        ListTag allowedList = new ListTag();
        for (ResourceLocation id : this.allowedEntityIds) {
            allowedList.add(StringTag.valueOf(id.toString()));
        }
        tag.put(TAG_ALLOWED, allowedList);

        tag.put(TAG_CASHIERS, writePosList(this.cashiers));

        ListTag seatList = new ListTag();
        for (Map.Entry<BlockPos, UUID> entry : this.seats.entrySet()) {
            CompoundTag seatTag = new CompoundTag();
            putPos(seatTag, "Pos", entry.getKey());
            if (entry.getValue() != null) {
                seatTag.putUUID("User", entry.getValue());
            }
            seatList.add(seatTag);
        }
        tag.put(TAG_SEATS, seatList);

        ListTag customerList = new ListTag();
        for (UUID customerId : this.customers) {
            customerList.add(StringTag.valueOf(customerId.toString()));
        }
        tag.put(TAG_CUSTOMERS, customerList);

        tag.putInt(TAG_SPAWN_COOLDOWN, this.spawnCooldown);
        tag.putBoolean(TAG_OPEN, this.open);

        ListTag pathList = new ListTag();
        for (QueuePath path : this.queuePaths) {
            pathList.add(path.save());
        }
        tag.put(TAG_QUEUE_PATHS, pathList);

        ListTag occupantList = new ListTag();
        for (Map.Entry<BlockPos, UUID> entry : this.waitPointOccupants.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            CompoundTag occupantTag = new CompoundTag();
            putPos(occupantTag, "Pos", entry.getKey());
            occupantTag.putUUID("User", entry.getValue());
            occupantList.add(occupantTag);
        }
        tag.put(TAG_WAIT_OCCUPANTS, occupantList);
        return tag;
    }

    /**
     * 从 NBT 读取餐厅数据；Id 缺失或格式错误时返回 null。
     */
    @Nullable
    public static RestaurantData load(CompoundTag tag) {
        if (tag == null || !tag.hasUUID(TAG_ID) || !tag.hasUUID(TAG_OWNER)) {
            return null;
        }
        UUID id = tag.getUUID(TAG_ID);
        UUID owner = tag.getUUID(TAG_OWNER);
        BlockPos min = getPos(tag, TAG_MIN);
        BlockPos max = getPos(tag, TAG_MAX);
        RestaurantData data = new RestaurantData(id, owner, min, max);
        // 老存档没有 FloorY 字段，保持“未知”，开业校验时会自动推断。
        data.floorY = tag.contains(TAG_FLOOR_Y) ? tag.getInt(TAG_FLOOR_Y) : Integer.MIN_VALUE;
        data.reputation = tag.getInt(TAG_REPUTATION);
        // 老存档没有这个字段，按 0 处理，下次声望溢出时重新开始积累。
        data.overflowReputation = Math.max(0, tag.getInt(TAG_OVERFLOW_REPUTATION));
        data.totalEarned = Math.max(0, tag.getInt(TAG_TOTAL_EARNED));
        data.roof.clear();
        data.roof.addAll(readPosList(tag.getList(TAG_ROOF, Tag.TAG_INT_ARRAY)));
        data.floorRoofYs.clear();
        for (int y : tag.getIntArray(TAG_FLOOR_ROOF_YS)) {
            if (!data.floorRoofYs.contains(y)) {
                data.floorRoofYs.add(y);
            }
        }
        data.doors.clear();
        data.doors.addAll(readPosList(tag.getList(TAG_DOORS, Tag.TAG_INT_ARRAY)));
        data.chairs.clear();
        data.chairs.addAll(readPosList(tag.getList(TAG_CHAIRS, Tag.TAG_INT_ARRAY)));

        ListTag menuList = tag.getList(TAG_MENU, Tag.TAG_COMPOUND);
        for (int i = 0; i < menuList.size(); i++) {
            MenuEntry entry = MenuEntry.load(menuList.getCompound(i));
            if (entry != null) {
                data.menu.add(entry);
            }
        }

        ListTag allowedList = tag.getList(TAG_ALLOWED, Tag.TAG_STRING);
        for (int i = 0; i < allowedList.size(); i++) {
            ResourceLocation rl = ResourceLocation.tryParse(allowedList.getString(i));
            if (rl != null && !data.allowedEntityIds.contains(rl)) {
                data.allowedEntityIds.add(rl);
            }
        }

        data.cashiers.clear();
        data.cashiers.addAll(readPosList(tag.getList(TAG_CASHIERS, Tag.TAG_INT_ARRAY)));

        ListTag seatList = tag.getList(TAG_SEATS, Tag.TAG_COMPOUND);
        for (int i = 0; i < seatList.size(); i++) {
            CompoundTag seatTag = seatList.getCompound(i);
            BlockPos seatPos = getPos(seatTag, "Pos");
            if (seatPos != null && seatTag.hasUUID("User")) {
                data.seats.put(seatPos, seatTag.getUUID("User"));
            }
        }

        ListTag customerList = tag.getList(TAG_CUSTOMERS, Tag.TAG_STRING);
        for (int i = 0; i < customerList.size(); i++) {
            try {
                data.customers.add(UUID.fromString(customerList.getString(i)));
            } catch (IllegalArgumentException ignored) {
                // 跳过损坏的 UUID
            }
        }

        data.spawnCooldown = Math.max(0, tag.getInt(TAG_SPAWN_COOLDOWN));
        // 老存档没有 Open 字段时按打烊处理，玩家拿营业牌右键一次就开始营业。
        data.open = tag.getBoolean(TAG_OPEN);

        // 排队路径与等待点占用：读档后先标记待重算，等区块加载后由 CustomerManager 校验/重建。
        ListTag pathList = tag.getList(TAG_QUEUE_PATHS, Tag.TAG_COMPOUND);
        for (int i = 0; i < pathList.size(); i++) {
            QueuePath path = QueuePath.load(pathList.getCompound(i));
            if (path != null) {
                data.queuePaths.add(path);
            }
        }
        ListTag occupantList = tag.getList(TAG_WAIT_OCCUPANTS, Tag.TAG_COMPOUND);
        for (int i = 0; i < occupantList.size(); i++) {
            CompoundTag occupantTag = occupantList.getCompound(i);
            BlockPos pos = getPos(occupantTag, "Pos");
            if (pos != null && occupantTag.hasUUID("User")) {
                data.waitPointOccupants.put(pos, occupantTag.getUUID("User"));
            }
        }
        data.pathsDirty = true;
        return data;
    }

    // ------------------------------------------------------------------
    // NBT 小工具（位置用 int[3] 存，节省空间）
    // ------------------------------------------------------------------

    private static void putPos(CompoundTag tag, String key, BlockPos pos) {
        if (pos == null) {
            tag.remove(key);
        } else {
            tag.putIntArray(key, new int[]{pos.getX(), pos.getY(), pos.getZ()});
        }
    }

    @Nullable
    private static BlockPos getPos(CompoundTag tag, String key) {
        int[] arr = tag.getIntArray(key);
        return arr.length == 3 ? new BlockPos(arr[0], arr[1], arr[2]) : null;
    }

    private static ListTag writePosList(Collection<BlockPos> positions) {
        ListTag list = new ListTag();
        if (positions != null) {
            for (BlockPos pos : positions) {
                if (pos != null) {
                    list.add(new IntArrayTag(new int[]{pos.getX(), pos.getY(), pos.getZ()}));
                }
            }
        }
        return list;
    }

    private static List<BlockPos> readPosList(ListTag list) {
        List<BlockPos> result = new ArrayList<>();
        if (list != null) {
            for (int i = 0; i < list.size(); i++) {
                int[] arr = list.getIntArray(i);
                if (arr.length == 3) {
                    result.add(new BlockPos(arr[0], arr[1], arr[2]));
                }
            }
        }
        return result;
    }
}
