package cn.blockforge.generated.diningdistrict.data;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 菜单道具的 NBT 读写工具。
 *
 * <p>NBT 结构（见 PLAN.md）：</p>
 * <pre>{@code
 * { Entries: [ { Food: "minecraft:cooked_beef", Base: 8, Price: 12, Enabled: 1b } ] }
 * }</pre>
 *
 * <p>阶段 1 负责读写；阶段 5 的菜单编辑界面会调用这些方法。</p>
 */
public final class MenuData {
    private static final String TAG_ENTRIES = "Entries";

    /** 一份菜单最多保存多少道菜。 */
    public static final int MAX_ENTRIES = 256;

    private MenuData() {
    }

    /** 读取菜单条目列表；非法条目自动跳过。 */
    public static List<MenuEntry> read(ItemStack stack) {
        List<MenuEntry> result = new ArrayList<>();
        if (stack == null || stack.isEmpty()) {
            return result;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG_ENTRIES, Tag.TAG_LIST)) {
            return result;
        }
        ListTag list = tag.getList(TAG_ENTRIES, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && result.size() < MAX_ENTRIES; i++) {
            MenuEntry entry = MenuEntry.load(list.getCompound(i));
            if (entry != null) {
                result.add(entry);
            }
        }
        return result;
    }

    /** 覆盖写入菜单条目列表。 */
    public static void write(ItemStack stack, Collection<MenuEntry> entries) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        ListTag list = new ListTag();
        if (entries != null) {
            for (MenuEntry entry : entries) {
                if (entry == null || entry.getFood() == null) {
                    continue;
                }
                if (list.size() >= MAX_ENTRIES) {
                    break;
                }
                CompoundTag saved = entry.save();
                if (saved != null) {
                    list.add(saved);
                }
            }
        }
        stack.getOrCreateTag().put(TAG_ENTRIES, list);
    }

    public static boolean contains(ItemStack stack, ResourceLocation food) {
        if (food == null) {
            return false;
        }
        for (MenuEntry entry : read(stack)) {
            if (food.equals(entry.getFood())) {
                return true;
            }
        }
        return false;
    }

    /** 加入或更新（同一食物 ID 保留原条目并更新数值）。 */
    public static boolean addOrUpdate(ItemStack stack, MenuEntry entry) {
        if (stack == null || stack.isEmpty() || entry == null || entry.getFood() == null) {
            return false;
        }
        List<MenuEntry> current = read(stack);
        boolean replaced = false;
        for (int i = 0; i < current.size(); i++) {
            if (current.get(i).getFood().equals(entry.getFood())) {
                current.set(i, entry.copy());
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            if (current.size() >= MAX_ENTRIES) {
                return false;
            }
            current.add(entry.copy());
        }
        write(stack, current);
        return true;
    }

    /** 移除某道菜；返回是否真的移除了。 */
    public static boolean remove(ItemStack stack, ResourceLocation food) {
        if (stack == null || stack.isEmpty() || food == null) {
            return false;
        }
        List<MenuEntry> current = read(stack);
        if (!current.removeIf(entry -> food.equals(entry.getFood()))) {
            return false;
        }
        write(stack, current);
        return true;
    }

    /** 修改某道菜的售价；返回是否找到并修改。 */
    public static boolean setPrice(ItemStack stack, ResourceLocation food, int price) {
        if (stack == null || stack.isEmpty() || food == null) {
            return false;
        }
        List<MenuEntry> current = read(stack);
        for (MenuEntry entry : current) {
            if (food.equals(entry.getFood())) {
                entry.setPrice(price);
                write(stack, current);
                return true;
            }
        }
        return false;
    }

    /** 启用或禁用某道菜；返回是否找到并修改。 */
    public static boolean setEnabled(ItemStack stack, ResourceLocation food, boolean enabled) {
        if (stack == null || stack.isEmpty() || food == null) {
            return false;
        }
        List<MenuEntry> current = read(stack);
        for (MenuEntry entry : current) {
            if (food.equals(entry.getFood())) {
                entry.setEnabled(enabled);
                write(stack, current);
                return true;
            }
        }
        return false;
    }

    /** 只返回启用中的菜品（顾客点单时使用）。 */
    public static List<MenuEntry> enabledEntries(ItemStack stack) {
        List<MenuEntry> result = new ArrayList<>();
        for (MenuEntry entry : read(stack)) {
            if (entry.isEnabled()) {
                result.add(entry);
            }
        }
        return result;
    }

    /** 清空菜单（删除 NBT 键）。 */
    public static void clear(ItemStack stack) {
        if (stack != null && stack.hasTag()) {
            stack.getTag().remove(TAG_ENTRIES);
        }
    }

    /** 查询某个物品的基础价值（饱食度）；不是食物返回 -1。 */
    public static int baseValueOf(ResourceLocation food) {
        if (food == null) {
            return -1;
        }
        Item item = BuiltInRegistries.ITEM.get(food);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return -1;
        }
        FoodProperties properties = item.getFoodProperties();
        return properties == null ? -1 : properties.getNutrition();
    }

    /** 查询一个物品堆的基础价值（饱食度）；不是食物返回 -1。 */
    public static int baseValueOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return -1;
        }
        FoodProperties properties = stack.getItem().getFoodProperties();
        return properties == null ? -1 : properties.getNutrition();
    }

    /** 查询一个物品堆是否是食物。 */
    public static boolean isFood(ItemStack stack) {
        return baseValueOf(stack) >= 0;
    }

    /** 查询某个物品 ID 是否存在且可食用。 */
    public static boolean isFood(ResourceLocation food) {
        return baseValueOf(food) >= 0;
    }
}
