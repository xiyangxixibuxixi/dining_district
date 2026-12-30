package cn.blockforge.generated.diningdistrict.data;

import net.minecraft.world.inventory.ContainerData;

/**
 * 收银机界面要同步给客户端的只读显示数据（ContainerData）。
 *
 * <p>7 个槽位依次是：当前餐厅声望、是否已绑定餐厅、队列长度、是否阻塞新点单、待结算进账、
 * 这家餐厅累计赚取的总积分、总积分换算成多少颗绿宝石。
 * 阶段 1 先提供数据容器；阶段 4 的 {@code CashierMenu} 会把它挂到
 * {@code addDataSlots(...)} 上，由服务端每 tick 从收银机方块实体刷新后同步给客户端。</p>
 */
public final class CashierData implements ContainerData {
    public static final int INDEX_REPUTATION = 0;
    public static final int INDEX_BOUND = 1;
    public static final int INDEX_QUEUE_SIZE = 2;
    public static final int INDEX_BLOCKED = 3;
    public static final int INDEX_PENDING_INCOME = 4;
    public static final int INDEX_TOTAL_EARNED = 5;
    public static final int INDEX_EMERALD_EQUIVALENT = 6;
    public static final int COUNT = 7;

    private final int[] values = new int[COUNT];

    @Override
    public int get(int index) {
        return validIndex(index) ? this.values[index] : 0;
    }

    @Override
    public void set(int index, int value) {
        if (validIndex(index)) {
            this.values[index] = value;
        }
    }

    @Override
    public int getCount() {
        return COUNT;
    }

    private static boolean validIndex(int index) {
        return index >= 0 && index < COUNT;
    }

    public int getReputation() {
        return this.values[INDEX_REPUTATION];
    }

    public void setReputation(int reputation) {
        this.values[INDEX_REPUTATION] = reputation;
    }

    public boolean isBound() {
        return this.values[INDEX_BOUND] != 0;
    }

    public void setBound(boolean bound) {
        this.values[INDEX_BOUND] = bound ? 1 : 0;
    }

    public int getQueueSize() {
        return this.values[INDEX_QUEUE_SIZE];
    }

    public void setQueueSize(int queueSize) {
        this.values[INDEX_QUEUE_SIZE] = Math.max(0, queueSize);
    }

    public boolean isBlocked() {
        return this.values[INDEX_BLOCKED] != 0;
    }

    public void setBlocked(boolean blocked) {
        this.values[INDEX_BLOCKED] = blocked ? 1 : 0;
    }

    public int getPendingIncome() {
        return Math.max(0, this.values[INDEX_PENDING_INCOME]);
    }

    public void setPendingIncome(int income) {
        this.values[INDEX_PENDING_INCOME] = Math.max(0, income);
    }

    public int getTotalEarned() {
        return Math.max(0, this.values[INDEX_TOTAL_EARNED]);
    }

    public void setTotalEarned(int totalEarned) {
        this.values[INDEX_TOTAL_EARNED] = Math.max(0, totalEarned);
    }

    public int getEmeraldEquivalent() {
        return Math.max(0, this.values[INDEX_EMERALD_EQUIVALENT]);
    }

    public void setEmeraldEquivalent(int emeraldEquivalent) {
        this.values[INDEX_EMERALD_EQUIVALENT] = Math.max(0, emeraldEquivalent);
    }

    /** 一次性写入全部显示数据。 */
    public void setAll(int reputation, boolean bound, int queueSize, boolean blocked, int pendingIncome,
                       int totalEarned, int emeraldEquivalent) {
        setReputation(reputation);
        setBound(bound);
        setQueueSize(queueSize);
        setBlocked(blocked);
        setPendingIncome(pendingIncome);
        setTotalEarned(totalEarned);
        setEmeraldEquivalent(emeraldEquivalent);
    }

    /** 从另一份数据复制（客户端/服务端之间刷新用）。 */
    public void copyFrom(CashierData other) {
        if (other == null) {
            return;
        }
        for (int i = 0; i < COUNT; i++) {
            this.values[i] = other.values[i];
        }
    }
}
