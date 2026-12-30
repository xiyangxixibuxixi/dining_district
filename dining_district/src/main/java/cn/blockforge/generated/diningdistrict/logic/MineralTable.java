package cn.blockforge.generated.diningdistrict.logic;

import cn.blockforge.generated.diningdistrict.registry.ModConfig;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 矿石价值表（服务端权威）。
 *
 * <p>从服务端配置 {@code mineralValues} 读出一张“物品 ID → 积分价值”的表，
 * 收银机结算、界面显示、客户端同步都用同一份解析规则（格式为 {@code 物品ID=价值}）。</p>
 */
public final class MineralTable {
    /** 一条矿石价值记录：物品 ID 与它值多少积分。 */
    public record Entry(ResourceLocation id, int value) {
    }

    /** 配置里没有写绿宝石时，界面换算绿宝石用的兜底价值（和默认配置一致：10 积分 = 1 颗绿宝石）。 */
    public static final int DEFAULT_EMERALD_VALUE = 10;

    private MineralTable() {
    }

    /**
     * 解析当前配置里的矿石价值表，按价值从高到低排序；读不到配置时返回空表。
     * 只在服务端调用（会读取服务端配置）。
     */
    public static List<Entry> configured() {
        List<Entry> list = new ArrayList<>();
        List<? extends String> raw;
        try {
            raw = ModConfig.MINERAL_VALUES.get();
        } catch (Throwable ignored) {
            return list;
        }
        if (raw == null) {
            return list;
        }
        for (String entry : raw) {
            if (entry == null) {
                continue;
            }
            int split = entry.lastIndexOf('=');
            if (split <= 0 || split >= entry.length() - 1) {
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(entry.substring(0, split).trim());
            if (id == null) {
                continue;
            }
            int value;
            try {
                value = Integer.parseInt(entry.substring(split + 1).trim());
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (value <= 0) {
                continue;
            }
            list.add(new Entry(id, value));
        }
        // 价值从高到低，同价值的按物品 ID 排一下，保证界面与结算顺序稳定。
        list.sort(Comparator.comparingInt(Entry::value).reversed()
                .thenComparing(entry -> entry.id().toString()));
        return list;
    }

    /** 1 颗绿宝石等于多少积分：取配置里的绿宝石价值，没有配置时按默认 10 算。 */
    public static int configuredEmeraldValue() {
        for (Entry entry : configured()) {
            if ("minecraft:emerald".equals(entry.id().toString())) {
                return Math.max(1, entry.value());
            }
        }
        return DEFAULT_EMERALD_VALUE;
    }
}
