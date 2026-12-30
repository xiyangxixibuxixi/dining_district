package cn.blockforge.generated.diningdistrict.data;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一条“门 → 收银机最终路径点”的排队路径缓存（阶段 6 重构）。
 *
 * <p>一条路径由三部分组成：</p>
 * <ul>
 *     <li>{@code doorPos}：营业执照登记的门方块坐标（和 {@link #getDoorCell()} 可能差 1~2 格，
 *     因为门方块本身可能是实心的，真正站人的是第一格可走的位置）；</li>
 *     <li>{@code cashierPos}：这条路径服务的收银机坐标；</li>
 *     <li>{@code waitPoints}：有序等待点列表，索引 0 最靠近门（顾客从这里进门），
 *     索引最大的是收银机旁边的最终路径点（队首点）。每个等待点容量 1，占用情况存在
 *     {@link RestaurantData#getWaitPointOccupants()} 里，统一记录顾客 UUID。</li>
 * </ul>
 *
 * <p>路径本身由 {@code QueuePathFinder} 用 BFS 在方块网格上算出来，会随餐厅数据一起存档；
 * 读档后会被标记为待重算，等所在区块加载后再校验一次。</p>
 */
public final class QueuePath {
    private static final String TAG_DOOR = "Door";
    private static final String TAG_CASHIER = "Cashier";
    private static final String TAG_FINAL = "Final";
    private static final String TAG_POINTS = "Points";

    private final BlockPos doorPos;
    private final BlockPos cashierPos;
    private final BlockPos finalPos;
    private final List<BlockPos> waitPoints;

    public QueuePath(BlockPos doorPos, BlockPos cashierPos, List<BlockPos> waitPoints) {
        this.doorPos = doorPos == null ? BlockPos.ZERO : doorPos.immutable();
        this.cashierPos = cashierPos == null ? BlockPos.ZERO : cashierPos.immutable();
        List<BlockPos> copy = new ArrayList<>();
        if (waitPoints != null) {
            for (BlockPos pos : waitPoints) {
                if (pos != null) {
                    copy.add(pos.immutable());
                }
            }
        }
        this.waitPoints = Collections.unmodifiableList(copy);
        this.finalPos = copy.isEmpty() ? this.doorPos : copy.get(copy.size() - 1);
    }

    public BlockPos getDoorPos() {
        return this.doorPos;
    }

    public BlockPos getCashierPos() {
        return this.cashierPos;
    }

    public BlockPos getFinalPos() {
        return this.finalPos;
    }

    public List<BlockPos> getWaitPoints() {
        return this.waitPoints;
    }

    public int size() {
        return this.waitPoints.size();
    }

    public boolean isEmpty() {
        return this.waitPoints.isEmpty();
    }

    /** 等待点索引；不在这条路径上时返回 -1。 */
    public int indexOf(@Nullable BlockPos pos) {
        return pos == null ? -1 : this.waitPoints.indexOf(pos);
    }

    @Nullable
    public BlockPos getWaitPoint(int index) {
        return index >= 0 && index < this.waitPoints.size() ? this.waitPoints.get(index) : null;
    }

    /** 最靠近门的等待点（顾客进门后站的第一个位置）。 */
    @Nullable
    public BlockPos getDoorCell() {
        return this.waitPoints.isEmpty() ? null : this.waitPoints.get(0);
    }

    public boolean isFrontIndex(int index) {
        return !this.waitPoints.isEmpty() && index == this.waitPoints.size() - 1;
    }

    public boolean matches(BlockPos door, BlockPos cashier) {
        return door != null && cashier != null
                && this.doorPos.equals(door) && this.cashierPos.equals(cashier);
    }

    // ------------------------------------------------------------------
    // NBT 读写
    // ------------------------------------------------------------------

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        putPos(tag, TAG_DOOR, this.doorPos);
        putPos(tag, TAG_CASHIER, this.cashierPos);
        putPos(tag, TAG_FINAL, this.finalPos);
        ListTag list = new ListTag();
        for (BlockPos pos : this.waitPoints) {
            list.add(new IntArrayTag(new int[]{pos.getX(), pos.getY(), pos.getZ()}));
        }
        tag.put(TAG_POINTS, list);
        return tag;
    }

    /** 从 NBT 读一条路径；数据损坏或没有等待点时返回 null。 */
    @Nullable
    public static QueuePath load(CompoundTag tag) {
        if (tag == null) {
            return null;
        }
        BlockPos door = getPos(tag, TAG_DOOR);
        BlockPos cashier = getPos(tag, TAG_CASHIER);
        if (door == null || cashier == null) {
            return null;
        }
        ListTag list = tag.getList(TAG_POINTS, Tag.TAG_INT_ARRAY);
        List<BlockPos> points = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            int[] arr = list.getIntArray(i);
            if (arr.length == 3) {
                points.add(new BlockPos(arr[0], arr[1], arr[2]));
            }
        }
        if (points.isEmpty()) {
            return null;
        }
        return new QueuePath(door, cashier, points);
    }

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
}
