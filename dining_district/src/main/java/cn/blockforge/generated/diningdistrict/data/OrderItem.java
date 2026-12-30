package cn.blockforge.generated.diningdistrict.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/**
 * 订单里的一道菜：顾客要什么、数量多少、已经交了几份。
 *
 * <p>NBT 结构（见 PLAN.md）：</p>
 * <pre>{@code
 * { Food: "minecraft:cooked_beef", Price: 12, Base: 8, Need: 2, Delivered: 0 }
 * }</pre>
 */
public final class OrderItem {
    private static final String TAG_FOOD = "Food";
    private static final String TAG_PRICE = "Price";
    private static final String TAG_BASE = "Base";
    private static final String TAG_NEED = "Need";
    private static final String TAG_DELIVERED = "Delivered";

    private final ResourceLocation food;
    private final int price;
    private final int base;
    private final int need;
    private int delivered;

    public OrderItem(ResourceLocation food, int price, int base, int need) {
        this(food, price, base, need, 0);
    }

    public OrderItem(ResourceLocation food, int price, int base, int need, int delivered) {
        this.food = food;
        this.price = Math.max(0, price);
        this.base = Math.max(0, base);
        this.need = Math.max(1, need);
        this.delivered = Math.max(0, Math.min(this.need, delivered));
    }

    public static OrderItem fromMenuEntry(MenuEntry entry, int count) {
        return new OrderItem(entry.getFood(), entry.getPrice(), entry.getBase(), count);
    }

    public ResourceLocation getFood() {
        return this.food;
    }

    public int getPrice() {
        return this.price;
    }

    public int getBase() {
        return this.base;
    }

    public int getNeed() {
        return this.need;
    }

    public int getDelivered() {
        return this.delivered;
    }

    public int getRemaining() {
        return Math.max(0, this.need - this.delivered);
    }

    public boolean isComplete() {
        return this.delivered >= this.need;
    }

    /** 提交一份食物，返回剩余份数；已交齐时不再减少。 */
    public int deliverOne() {
        if (this.delivered < this.need) {
            this.delivered++;
        }
        return getRemaining();
    }

    public int getTotalPrice() {
        return this.price * this.need;
    }

    public OrderItem copy() {
        return new OrderItem(this.food, this.price, this.base, this.need, this.delivered);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_FOOD, this.food.toString());
        tag.putInt(TAG_PRICE, this.price);
        tag.putInt(TAG_BASE, this.base);
        tag.putInt(TAG_NEED, this.need);
        tag.putInt(TAG_DELIVERED, this.delivered);
        return tag;
    }

    public static OrderItem load(CompoundTag tag) {
        if (tag == null || !tag.contains(TAG_FOOD, Tag.TAG_STRING)) {
            return null;
        }
        ResourceLocation food = ResourceLocation.tryParse(tag.getString(TAG_FOOD));
        if (food == null) {
            return null;
        }
        return new OrderItem(
                food,
                tag.getInt(TAG_PRICE),
                tag.getInt(TAG_BASE),
                Math.max(1, tag.getInt(TAG_NEED)),
                tag.getInt(TAG_DELIVERED));
    }

    @Override
    public String toString() {
        return "OrderItem{food=" + this.food + ", price=" + this.price + ", base=" + this.base
                + ", need=" + this.need + ", delivered=" + this.delivered + '}';
    }
}
