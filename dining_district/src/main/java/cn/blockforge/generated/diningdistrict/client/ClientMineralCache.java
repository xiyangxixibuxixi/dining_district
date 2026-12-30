package cn.blockforge.generated.diningdistrict.client;

import cn.blockforge.generated.diningdistrict.logic.MineralTable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端缓存：服务端同步过来的矿石价值表，以及当前打开的收银机的兑换权重。
 *
 * <p>这个类只装普通数据（ID / 数字），服务端和客户端都能安全加载；界面和物品悬停提示
 * 都从这里读，避免客户端去碰服务端配置。</p>
 */
public final class ClientMineralCache {
    private static List<MineralTable.Entry> entries = new ArrayList<>();
    private static BlockPos weightPos;
    private static Map<ResourceLocation, Integer> weights = new HashMap<>();

    private ClientMineralCache() {
    }

    /** 收到服务端同步的矿石价值表。 */
    public static void setEntries(List<MineralTable.Entry> list) {
        List<MineralTable.Entry> copy = new ArrayList<>();
        if (list != null) {
            for (MineralTable.Entry entry : list) {
                if (entry != null && entry.id() != null && entry.value() > 0) {
                    copy.add(entry);
                }
            }
        }
        entries = copy;
    }

    public static List<MineralTable.Entry> entries() {
        return entries;
    }

    /** 收到服务端同步的某台收银机的兑换权重。 */
    public static void setWeights(BlockPos pos, Map<ResourceLocation, Integer> map) {
        weightPos = pos == null ? null : pos.immutable();
        Map<ResourceLocation, Integer> copy = new HashMap<>();
        if (map != null) {
            for (Map.Entry<ResourceLocation, Integer> entry : map.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    copy.put(entry.getKey(), Math.max(1, entry.getValue()));
                }
            }
        }
        weights = copy;
    }

    public static int weightOf(BlockPos pos, ResourceLocation id) {
        if (pos == null || id == null || weightPos == null || !weightPos.equals(pos)) {
            return 1;
        }
        return Math.max(1, weights.getOrDefault(id, 1));
    }

    /** 客户端先改一下本地缓存让界面立刻有反应，服务端回包后会覆盖成权威值。 */
    public static void setLocalWeight(BlockPos pos, ResourceLocation id, int weight) {
        if (pos == null || id == null) {
            return;
        }
        if (weightPos == null || !weightPos.equals(pos)) {
            weightPos = pos.immutable();
            weights = new HashMap<>();
        }
        weights.put(id, Math.max(1, weight));
    }

    /** 1 颗绿宝石等于多少积分（按已同步的价值表算，没有时用默认 10）。 */
    public static int emeraldValue() {
        for (MineralTable.Entry entry : entries) {
            if ("minecraft:emerald".equals(entry.id().toString())) {
                return Math.max(1, entry.value());
            }
        }
        return MineralTable.DEFAULT_EMERALD_VALUE;
    }
}
