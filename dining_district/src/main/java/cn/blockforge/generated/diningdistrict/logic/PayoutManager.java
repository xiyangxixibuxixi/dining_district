package cn.blockforge.generated.diningdistrict.logic;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.data.OrderData;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.registry.ModConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 订单结算：把累计进账换算成等价面值的矿石放进收银机，并计算声望变化（阶段 7）。
 *
 * <h3>进账与结算流程</h3>
 * <ol>
 *     <li>顾客用完餐时只把订单售价累加到收银机的“待结算进账”（{@code PendingIncome}），
 *     收银机界面直接显示这个数字；</li>
 *     <li>餐厅打烊（营业牌或 {@code /restaurant open false}）时，把每台收银机的累计进账
 *     换算成等价面值的矿石塞进物品栏，放不下就掉在收银机旁边（不会凭空消失），然后把累计清零。</li>
 * </ol>
 *
 * <h3>报酬换算</h3>
 * <ol>
 *     <li>读配置里的矿物价值表（{@code mineralValues}，如 {@code minecraft:emerald=10}）。</li>
 *     <li>每台收银机可以单独设置每种矿石的兑换权重：按权重从高到低排，权重一样的按价值
 *     从高到低排，然后贪心换钱；总额 = 待结算进账（至少 1），能换几个大面额就换几个，
 *     剩下的用更小面额补；算下来一个都给不出来时用兜底矿物（默认绿宝石）补足。</li>
 * </ol>
 *
 * <h3>声望</h3>
 * <p>完成订单：{@code REP_COMPLETE_BASE - round((订单总售价 - 订单总基础价值) × PRICE_REP_FACTOR)}。
 * 卖得比基础价值贵会扣声望，卖得便宜会加声望；调价本身不改声望，只在结算这一刻算一次。</p>
 */
public final class PayoutManager {
    private PayoutManager() {
    }

    /** 一种能用来付报酬的矿物。 */
    private static final class Mineral {
        final Item item;
        final int value;
        final int weight;

        Mineral(Item item, int value, int weight) {
            this.item = item;
            this.value = Math.max(1, value);
            this.weight = Math.max(1, weight);
        }
    }

    // ------------------------------------------------------------------
    // 换算
    // ------------------------------------------------------------------

    /** 把一笔进账换算成要放进收银机的一叠叠等价面值矿物（至少 1 个物品，默认权重都是 1）。 */
    public static List<ItemStack> computePayout(int amount) {
        return computePayout(amount, null);
    }

    /**
     * 把一笔进账按指定收银机的兑换权重换算成矿石。
     * 权重高的矿石优先兑换；权重一样时仍然按面额从大到小贪心换算。
     */
    public static List<ItemStack> computePayout(int amount,
                                                 @Nullable java.util.Map<ResourceLocation, Integer> weights) {
        List<Mineral> minerals = collectPayoutMinerals(weights);
        List<ItemStack> result = new ArrayList<>();
        if (minerals.isEmpty()) {
            return result;
        }
        int remaining = Math.max(1, amount);
        for (Mineral mineral : minerals) {
            int count = remaining / mineral.value;
            if (count <= 0) {
                continue;
            }
            remaining -= count * mineral.value;
            pushStacks(result, mineral.item, count);
            if (remaining <= 0) {
                break;
            }
        }
        if (remaining > 0) {
            // 贪心换算后还有零头：用面额最小的那种矿石补足（向上取整）。
            Mineral cheapest = minerals.get(0);
            for (Mineral mineral : minerals) {
                if (mineral.value < cheapest.value) {
                    cheapest = mineral;
                }
            }
            int extra = (remaining + cheapest.value - 1) / cheapest.value;
            pushStacks(result, cheapest.item, Math.max(1, extra));
        }
        return result;
    }

    /**
     * 把一台收银机里累计的待结算进账换算成矿石放进它的物品栏，并把累计清零。
     * 返回这次结算掉的进账金额（0 表示没有待结算进账）。
     */
    public static int settle(ServerLevel level, CashierBlockEntity cashier) {
        if (level == null || cashier == null) {
            return 0;
        }
        int income = cashier.getPendingIncome();
        if (income <= 0) {
            return 0;
        }
        cashier.setPendingIncome(0);
        List<ItemStack> stacks = computePayout(income, cashier.getExchangeWeights());
        int added = 0;
        StringBuilder detail = DiningDistrictMod.LOGGER.isDebugEnabled() ? new StringBuilder() : null;
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            added += stack.getCount();
            if (detail != null) {
                if (detail.length() > 0) {
                    detail.append(", ");
                }
                detail.append(stack.getCount()).append('x')
                        .append(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            }
            ItemStack left = insertIntoCashier(cashier, stack);
            if (!left.isEmpty()) {
                Containers.dropItemStack(level,
                        cashier.getBlockPos().getX() + 0.5D,
                        cashier.getBlockPos().getY() + 1.0D,
                        cashier.getBlockPos().getZ() + 0.5D,
                        left);
            }
        }
        if (detail != null) {
            DiningDistrictMod.LOGGER.debug("收银机结算：待结算进账={}，放入 {} 个矿石（{}）",
                    income, added, detail);
        }
        return income;
    }

    /**
     * 结算一家餐厅名下所有已加载的收银机，返回这次一共结算掉的进账金额。
     * 区块没加载的收银机先保留累计，等下次打烊再结算。
     */
    public static int settleRestaurant(ServerLevel level, @Nullable RestaurantData restaurant) {
        if (level == null || restaurant == null) {
            return 0;
        }
        int total = 0;
        for (BlockPos pos : new ArrayList<>(restaurant.getCashiers())) {
            if (pos == null || !level.isLoaded(pos)) {
                continue;
            }
            if (level.getBlockEntity(pos) instanceof CashierBlockEntity cashier) {
                int settled = settle(level, cashier);
                if (settled > 0) {
                    total += settled;
                    cashier.refreshDisplay(restaurant);
                }
            }
        }
        return total;
    }

    // ------------------------------------------------------------------
    // 声望公式
    // ------------------------------------------------------------------

    /** 完成订单应加（或扣）的声望值；可能为负数。 */
    public static int reputationDelta(@Nullable OrderData order) {
        int base = ModConfig.REP_COMPLETE_BASE.get();
        if (order == null) {
            return base;
        }
        int priceDiff = order.getTotalPrice() - order.getTotalBase();
        int correction = (int) Math.round(priceDiff * ModConfig.PRICE_REP_FACTOR.get());
        return base - correction;
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private static List<Mineral> collectPayoutMinerals(
            @Nullable java.util.Map<ResourceLocation, Integer> weights) {
        List<Mineral> list = new ArrayList<>();
        for (MineralTable.Entry entry : MineralTable.configured()) {
            Item item = BuiltInRegistries.ITEM.get(entry.id());
            if (item == null || item == Items.AIR) {
                continue;
            }
            int weight = weights == null ? 1 : weights.getOrDefault(entry.id(), 1);
            list.add(new Mineral(item, entry.value(), weight));
        }
        if (list.isEmpty()) {
            // 价值表是空的（配置被删光/写错）：兜底用一种矿物，按面额 1 支付。
            return new ArrayList<>(List.of(new Mineral(fallbackMineral(), 1, 1)));
        }
        // 权重高的矿石优先兑换；权重一样时按面额从大到小，保持原来的贪心顺序。
        list.sort(Comparator
                .comparingInt((Mineral mineral) -> mineral.weight).reversed()
                .thenComparing(Comparator.comparingInt((Mineral mineral) -> mineral.value).reversed())
                .thenComparing(mineral -> BuiltInRegistries.ITEM.getKey(mineral.item).toString()));
        return list;
    }

    private static Item fallbackMineral() {
        ResourceLocation id = ResourceLocation.tryParse(ModConfig.FALLBACK_MINERAL.get());
        Item item = id == null ? null : BuiltInRegistries.ITEM.get(id);
        return item == null || item == Items.AIR ? Items.EMERALD : item;
    }

    /** 把 count 个同种物品按最大堆叠数拆成一叠叠塞进结果列表。 */
    private static void pushStacks(List<ItemStack> out, Item item, int count) {
        int maxStack = Math.max(1, new ItemStack(item).getMaxStackSize());
        int left = count;
        while (left > 0) {
            int give = Math.min(left, maxStack);
            out.add(new ItemStack(item, give));
            left -= give;
        }
    }

    /** 把一叠物品塞进收银机物品栏：先叠到已有同类格子上，再找空格；返回没塞进去的部分。 */
    private static ItemStack insertIntoCashier(CashierBlockEntity cashier, ItemStack stack) {
        ItemStack left = stack.copy();
        int size = cashier.getContainerSize();
        for (int slot = 0; slot < size && !left.isEmpty(); slot++) {
            ItemStack existing = cashier.getItem(slot);
            if (existing.isEmpty() || !ItemStack.isSameItemSameTags(existing, left)) {
                continue;
            }
            int room = Math.min(cashier.getMaxStackSize(), existing.getMaxStackSize()) - existing.getCount();
            if (room <= 0) {
                continue;
            }
            int move = Math.min(room, left.getCount());
            existing.grow(move);
            left.shrink(move);
            cashier.setItem(slot, existing);
        }
        for (int slot = 0; slot < size && !left.isEmpty(); slot++) {
            if (!cashier.getItem(slot).isEmpty()) {
                continue;
            }
            int move = Math.min(left.getCount(), left.getMaxStackSize());
            ItemStack put = left.copy();
            put.setCount(move);
            left.shrink(move);
            cashier.setItem(slot, put);
        }
        return left;
    }
}
