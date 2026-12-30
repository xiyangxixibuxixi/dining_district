package cn.blockforge.generated.diningdistrict.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * 一张订单：若干 {@link OrderItem} 的集合。
 *
 * <p>既用于顾客的 PersistentData，也用于“订单票”。NBT 键为 {@code Order}。</p>
 */
public final class OrderData {
    public static final String TAG_ORDER = "Order";

    private final List<OrderItem> items = new ArrayList<>();

    public OrderData() {
    }

    public OrderData(List<OrderItem> items) {
        if (items != null) {
            for (OrderItem item : items) {
                if (item != null) {
                    this.items.add(item.copy());
                }
            }
        }
    }

    public List<OrderItem> getItems() {
        return this.items;
    }

    public boolean isEmpty() {
        return this.items.isEmpty();
    }

    public int size() {
        return this.items.size();
    }

    public void add(OrderItem item) {
        if (item != null && item.getFood() != null) {
            this.items.add(item.copy());
        }
    }

    /** 所有菜品的总价（售价 × 数量）。 */
    public int getTotalPrice() {
        int total = 0;
        for (OrderItem item : this.items) {
            total += item.getTotalPrice();
        }
        return total;
    }

    /** 所有菜品的总基础价值（基础价值 × 数量），结算算声望用。 */
    public int getTotalBase() {
        int total = 0;
        for (OrderItem item : this.items) {
            total += item.getBase() * item.getNeed();
        }
        return total;
    }

    /** 所有菜品需要提交的总份数。 */
    public int getTotalNeed() {
        int total = 0;
        for (OrderItem item : this.items) {
            total += item.getNeed();
        }
        return total;
    }

    /** 所有菜品还剩多少份没交。 */
    public int getTotalRemaining() {
        int total = 0;
        for (OrderItem item : this.items) {
            total += item.getRemaining();
        }
        return total;
    }

    public boolean isComplete() {
        for (OrderItem item : this.items) {
            if (!item.isComplete()) {
                return false;
            }
        }
        return !this.items.isEmpty();
    }

    public OrderData copy() {
        return new OrderData(this.items);
    }

    /** 转成 ListTag（供 NBT 或网络包使用）。 */
    public ListTag saveList() {
        return saveList(this.items);
    }

    public static ListTag saveList(List<OrderItem> items) {
        ListTag list = new ListTag();
        if (items != null) {
            for (OrderItem item : items) {
                if (item != null && item.getFood() != null) {
                    list.add(item.save());
                }
            }
        }
        return list;
    }

    public static List<OrderItem> loadList(ListTag list) {
        List<OrderItem> result = new ArrayList<>();
        if (list != null) {
            for (int i = 0; i < list.size(); i++) {
                CompoundTag tag = list.getCompound(i);
                OrderItem item = OrderItem.load(tag);
                if (item != null) {
                    result.add(item);
                }
            }
        }
        return result;
    }

    public static List<OrderItem> loadList(CompoundTag parent) {
        if (parent == null || !parent.contains(TAG_ORDER, Tag.TAG_LIST)) {
            return new ArrayList<>();
        }
        return loadList(parent.getList(TAG_ORDER, Tag.TAG_COMPOUND));
    }

    public static OrderData fromList(List<OrderItem> items) {
        return new OrderData(items);
    }
}
