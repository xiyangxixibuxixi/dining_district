package cn.blockforge.generated.diningdistrict.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * 菜单里的一道菜。
 *
 * <p>NBT 结构（见 PLAN.md）：</p>
 * <pre>{@code
 * { Food: "minecraft:cooked_beef", Base: 8, Price: 12, Enabled: 1b }
 * }</pre>
 *
 * <p>Base 是食物饱食度（FoodProperties#getNutrition），Price 是玩家设定的售价，
 * 默认等于 Base。售价与基础价值的差额只会在订单结算时影响声望，调价本身不改声望。</p>
 */
public final class MenuEntry {
    /** 售价允许范围。 */
    public static final int MIN_PRICE = 0;
    public static final int MAX_PRICE = 9999;

    private static final String TAG_FOOD = "Food";
    private static final String TAG_BASE = "Base";
    private static final String TAG_PRICE = "Price";
    private static final String TAG_ENABLED = "Enabled";

    private final ResourceLocation food;
    private final int base;
    private int price;
    private boolean enabled;

    public MenuEntry(ResourceLocation food, int base, int price, boolean enabled) {
        this.food = food;
        this.base = Math.max(0, base);
        this.price = clampPrice(price);
        this.enabled = enabled;
    }

    /** 使用默认售价（= 基础价值）创建一条启用中的菜单。 */
    public static MenuEntry of(ResourceLocation food, int base) {
        return new MenuEntry(food, base, base, true);
    }

    public static int clampPrice(int price) {
        return Math.max(MIN_PRICE, Math.min(MAX_PRICE, price));
    }

    public ResourceLocation getFood() {
        return this.food;
    }

    public int getBase() {
        return this.base;
    }

    public int getPrice() {
        return this.price;
    }

    public void setPrice(int price) {
        this.price = clampPrice(price);
    }

    public boolean isEnabled() {
        return this.enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public MenuEntry copy() {
        return new MenuEntry(this.food, this.base, this.price, this.enabled);
    }

    /** 保存为 NBT；如果 food 为空则返回 null（调用方负责跳过）。 */
    public CompoundTag save() {
        if (this.food == null) {
            return null;
        }
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_FOOD, this.food.toString());
        tag.putInt(TAG_BASE, this.base);
        tag.putInt(TAG_PRICE, clampPrice(this.price));
        tag.putBoolean(TAG_ENABLED, this.enabled);
        return tag;
    }

    /** 从 NBT 读取；格式不合法或食物 ID 解析失败时返回 null。 */
    public static MenuEntry load(CompoundTag tag) {
        if (tag == null || !tag.contains(TAG_FOOD, net.minecraft.nbt.Tag.TAG_STRING)) {
            return null;
        }
        ResourceLocation food = ResourceLocation.tryParse(tag.getString(TAG_FOOD));
        if (food == null) {
            return null;
        }
        int base = Math.max(0, tag.getInt(TAG_BASE));
        int price = clampPrice(tag.getInt(TAG_PRICE));
        boolean enabled = tag.getBoolean(TAG_ENABLED);
        return new MenuEntry(food, base, price, enabled);
    }

    @Override
    public String toString() {
        return "MenuEntry{food=" + this.food + ", base=" + this.base
                + ", price=" + this.price + ", enabled=" + this.enabled + '}';
    }
}
