package cn.blockforge.generated.diningdistrict.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 顾客白名单道具的 NBT 读写工具。
 *
 * <p>数据结构（见 PLAN.md）：</p>
 * <pre>{@code
 * { AllowedEntityIds: ["minecraft:pig", "modid:goblin"] }
 * }</pre>
 *
 * <p>阶段 1 只负责读写；阶段 2 的勾选界面会调用 {@link #set(ItemStack, ResourceLocation, boolean)}。</p>
 */
public final class WhitelistData {
    /** 允许生成为顾客的实体类型 ID 列表。 */
    private static final String TAG_ALLOWED = "AllowedEntityIds";

    /** 单个白名单最多保存多少种生物，防止 NBT 被恶意写爆。 */
    public static final int MAX_ENTRIES = 4096;

    private WhitelistData() {
    }

    /** 读取白名单列表（去重、忽略无法解析的 ID）。 */
    public static List<ResourceLocation> read(ItemStack stack) {
        List<ResourceLocation> result = new ArrayList<>();
        if (stack == null || stack.isEmpty()) {
            return result;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG_ALLOWED, Tag.TAG_LIST)) {
            return result;
        }
        ListTag list = tag.getList(TAG_ALLOWED, Tag.TAG_STRING);
        for (int i = 0; i < list.size() && result.size() < MAX_ENTRIES; i++) {
            ResourceLocation id = ResourceLocation.tryParse(list.getString(i));
            if (id != null && !result.contains(id)) {
                result.add(id);
            }
        }
        return result;
    }

    /** 覆盖写入白名单列表（自动去重并限制数量）。 */
    public static void write(ItemStack stack, Collection<ResourceLocation> ids) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        ListTag list = new ListTag();
        if (ids != null) {
            for (ResourceLocation id : new LinkedHashSet<>(ids)) {
                if (id == null) {
                    continue;
                }
                if (list.size() >= MAX_ENTRIES) {
                    break;
                }
                list.add(StringTag.valueOf(id.toString()));
            }
        }
        stack.getOrCreateTag().put(TAG_ALLOWED, list);
    }

    public static boolean contains(ItemStack stack, ResourceLocation id) {
        return id != null && read(stack).contains(id);
    }

    /**
     * 勾选或取消勾选某个实体类型。
     *
     * @return 数据是否真的发生了变化
     */
    public static boolean set(ItemStack stack, ResourceLocation id, boolean allowed) {
        if (stack == null || stack.isEmpty() || id == null) {
            return false;
        }
        List<ResourceLocation> current = read(stack);
        boolean present = current.contains(id);
        if (allowed == present) {
            return false;
        }
        if (allowed) {
            if (current.size() >= MAX_ENTRIES) {
                return false;
            }
            current.add(id);
        } else {
            current.remove(id);
        }
        write(stack, current);
        return true;
    }

    /** 清空白名单（删除 NBT 键）。 */
    public static void clear(ItemStack stack) {
        if (stack != null && stack.hasTag()) {
            stack.getTag().remove(TAG_ALLOWED);
        }
    }
}
