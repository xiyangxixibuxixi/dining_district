package cn.blockforge.generated.diningdistrict.block;

import cn.blockforge.generated.diningdistrict.data.CashierData;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.logic.MineralTable;
import cn.blockforge.generated.diningdistrict.logic.RestaurantBinder;
import cn.blockforge.generated.diningdistrict.menu.CashierMenu;
import cn.blockforge.generated.diningdistrict.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 收银机方块实体（阶段 4）。
 *
 * <p>保存内容（见 PLAN.md 的数据模型）：</p>
 * <ul>
 *     <li>27 格物品栏（3 行 × 9 格，普通容器，玩家空手右键打开存取）；</li>
 *     <li>待结算进账 {@code PendingIncome}：顾客买单时只累加数字，界面直接显示；
 *     餐厅打烊时再统一换算成等价面值的矿石塞进物品栏；</li>
 *     <li>绑定餐厅 UUID {@code Restaurant}（自动绑定经营范围内最近的餐厅，多个收银机共享同一份声望）；</li>
 *     <li>阻塞新点单标志 {@code Blocked}（下一阶段没有空座位时置位）。</li>
 * </ul>
 *
 * <p>阶段 6 重构后，排队队列不再存在收银机方块实体里（旧的 {@code Queue} NBT 读档时直接忽略），
 * 而是集中在 {@code RestaurantData} 的路径缓存与等待点占用表里；这里的“排队人数”由
 * {@code RestaurantData#countOccupantsForCashier} 统计。</p>
 *
 * <p>所有数据都由服务端修改并持久化；界面上的声望 / 是否绑定 / 排队人数 / 是否阻塞 / 待结算进账
 * 通过 {@link CashierData}（ContainerData）同步给客户端。</p>
 */
public class CashierBlockEntity extends BlockEntity implements Container, MenuProvider {
    /** 收银机物品栏格数：3 行 × 9 格。 */
    public static final int CONTAINER_SIZE = 27;
    /** 每隔多少 tick 重新检查一次餐厅绑定并刷新界面显示数据。 */
    private static final int REFRESH_INTERVAL = 20;

    private static final String TAG_ITEMS = "Items";
    private static final String TAG_RESTAURANT = "Restaurant";
    private static final String TAG_BLOCKED = "Blocked";
    private static final String TAG_PENDING_INCOME = "PendingIncome";
    private static final String TAG_EXCHANGE_WEIGHTS = "ExchangeWeights";

    /** 兑换权重允许范围：默认 1，越高结算时越优先兑换这种矿石。 */
    public static final int MIN_WEIGHT = 1;
    public static final int MAX_WEIGHT = 999;

    private final NonNullList<ItemStack> items = NonNullList.withSize(CONTAINER_SIZE, ItemStack.EMPTY);

    @Nullable
    private UUID restaurantId;
    private boolean blocked;
    /** 已经进账、但还没换算成矿石放进物品栏的金额；打烊时统一结算。 */
    private int pendingIncome;
    /** 这台收银机自己设置的矿石兑换权重：矿石 ID -> 权重（没设置过的按 1 算）。 */
    private final Map<ResourceLocation, Integer> exchangeWeights = new LinkedHashMap<>();

    /** 给收银机界面同步的显示数据（服务端每 20 tick 刷新一次）。 */
    private final CashierData displayData = new CashierData();
    private int tickCounter;

    public CashierBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.CASHIER.get(), pos, state);
    }

    // ------------------------------------------------------------------
    // 服务端 tick：自动绑定餐厅 + 刷新显示数据
    // ------------------------------------------------------------------

    public static void serverTick(Level level, BlockPos pos, BlockState state, CashierBlockEntity cashier) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (cashier.tickCounter++ % REFRESH_INTERVAL != 0) {
            return;
        }
        RestaurantData restaurant = RestaurantBinder.bind(serverLevel, cashier);
        cashier.refreshDisplay(restaurant);
    }

    /** 根据当前绑定情况刷新界面显示数据（声望、是否绑定、排队人数、是否阻塞、待结算进账、累计积分）。 */
    public void refreshDisplay(@Nullable RestaurantData restaurant) {
        boolean bound = restaurant != null;
        int queueSize = bound ? restaurant.countOccupantsForCashier(this.getBlockPos()) : 0;
        int totalEarned = bound ? restaurant.getTotalEarned() : 0;
        int emeraldValue = Math.max(1, MineralTable.configuredEmeraldValue());
        int emeraldCount = totalEarned / emeraldValue;
        this.displayData.setAll(
                bound ? restaurant.getReputation() : 0,
                bound,
                queueSize,
                this.blocked,
                this.pendingIncome,
                totalEarned,
                emeraldCount);
    }

    public CashierData getDisplayData() {
        return this.displayData;
    }

    // ------------------------------------------------------------------
    // 矿石兑换权重
    // ------------------------------------------------------------------

    public static int clampWeight(int weight) {
        return Math.max(MIN_WEIGHT, Math.min(MAX_WEIGHT, weight));
    }

    /** 这台收银机对某样矿石设置的兑换权重；没设置过按 1 算。 */
    public int getExchangeWeight(ResourceLocation mineralId) {
        if (mineralId == null) {
            return MIN_WEIGHT;
        }
        return clampWeight(this.exchangeWeights.getOrDefault(mineralId, MIN_WEIGHT));
    }

    /** 设置某样矿石的兑换权重（超出范围自动夹到 1~999）。 */
    public void setExchangeWeight(ResourceLocation mineralId, int weight) {
        if (mineralId == null) {
            return;
        }
        int clamped = clampWeight(weight);
        Integer current = this.exchangeWeights.get(mineralId);
        if (current != null && current == clamped) {
            return;
        }
        this.exchangeWeights.put(mineralId, clamped);
        this.setChanged();
    }

    /** 只读的权重表（结算时用）。 */
    public Map<ResourceLocation, Integer> getExchangeWeights() {
        return Collections.unmodifiableMap(this.exchangeWeights);
    }

    // ------------------------------------------------------------------
    // 待结算进账
    // ------------------------------------------------------------------

    /** 当前累计、还没换算成矿石的进账金额。 */
    public int getPendingIncome() {
        return this.pendingIncome;
    }

    /** 顾客买单时只记一笔进账数字，等打烊才换算成矿石。 */
    public void addIncome(int amount) {
        if (amount <= 0) {
            return;
        }
        this.pendingIncome += amount;
        this.setChanged();
    }

    /** 结算后清零（或读档时恢复）。 */
    public void setPendingIncome(int value) {
        int next = Math.max(0, value);
        if (this.pendingIncome != next) {
            this.pendingIncome = next;
            this.setChanged();
        }
    }

    // ------------------------------------------------------------------
    // 绑定餐厅 / 队列 / 阻塞标志
    // ------------------------------------------------------------------

    @Nullable
    public UUID getRestaurantId() {
        return this.restaurantId;
    }

    /** 修改绑定的餐厅 UUID；没变化时不会标记存档脏。 */
    public void setRestaurantId(@Nullable UUID restaurantId) {
        if (Objects.equals(this.restaurantId, restaurantId)) {
            return;
        }
        this.restaurantId = restaurantId;
        this.setChanged();
    }

    public boolean isBlocked() {
        return this.blocked;
    }

    public void setBlocked(boolean blocked) {
        if (this.blocked != blocked) {
            this.blocked = blocked;
            this.setChanged();
        }
    }

    // ------------------------------------------------------------------
    // Container：27 格物品栏
    // ------------------------------------------------------------------

    @Override
    public int getContainerSize() {
        return CONTAINER_SIZE;
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack stack : this.items) {
            if (!stack.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return validSlot(slot) ? this.items.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (!validSlot(slot) || amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = this.items.get(slot);
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = stack.split(amount);
        if (removed.isEmpty()) {
            return ItemStack.EMPTY;
        }
        this.setChanged();
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (!validSlot(slot)) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = this.items.get(slot);
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        this.items.set(slot, ItemStack.EMPTY);
        return stack;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (!validSlot(slot)) {
            return;
        }
        ItemStack value = stack == null ? ItemStack.EMPTY : stack;
        if (!value.isEmpty() && value.getCount() > this.getMaxStackSize()) {
            value.setCount(this.getMaxStackSize());
        }
        this.items.set(slot, value);
        this.setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return Container.stillValidBlockEntity(this, player);
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return validSlot(slot);
    }

    @Override
    public void clearContent() {
        for (int i = 0; i < this.items.size(); i++) {
            this.items.set(i, ItemStack.EMPTY);
        }
        this.setChanged();
    }

    private static boolean validSlot(int slot) {
        return slot >= 0 && slot < CONTAINER_SIZE;
    }

    // ------------------------------------------------------------------
    // MenuProvider：空手右键打开容器界面
    // ------------------------------------------------------------------

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.dining_district.cashier");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new CashierMenu(containerId, playerInventory, this);
    }

    // ------------------------------------------------------------------
    // NBT 读写
    // ------------------------------------------------------------------

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ContainerHelper.saveAllItems(tag, this.items, true);
        if (this.restaurantId != null) {
            tag.putUUID(TAG_RESTAURANT, this.restaurantId);
        } else {
            tag.remove(TAG_RESTAURANT);
        }
        tag.putBoolean(TAG_BLOCKED, this.blocked);
        tag.putInt(TAG_PENDING_INCOME, this.pendingIncome);
        ListTag weightList = new ListTag();
        for (Map.Entry<ResourceLocation, Integer> entry : this.exchangeWeights.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            CompoundTag weightTag = new CompoundTag();
            weightTag.putString("Item", entry.getKey().toString());
            weightTag.putInt("Weight", clampWeight(entry.getValue()));
            weightList.add(weightTag);
        }
        tag.put(TAG_EXCHANGE_WEIGHTS, weightList);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        for (int i = 0; i < this.items.size(); i++) {
            this.items.set(i, ItemStack.EMPTY);
        }
        ContainerHelper.loadAllItems(tag, this.items);
        this.restaurantId = tag.hasUUID(TAG_RESTAURANT) ? tag.getUUID(TAG_RESTAURANT) : null;
        this.blocked = tag.getBoolean(TAG_BLOCKED);
        this.pendingIncome = Math.max(0, tag.getInt(TAG_PENDING_INCOME));
        this.exchangeWeights.clear();
        ListTag weightList = tag.getList(TAG_EXCHANGE_WEIGHTS, Tag.TAG_COMPOUND);
        for (int i = 0; i < weightList.size(); i++) {
            CompoundTag weightTag = weightList.getCompound(i);
            ResourceLocation id = ResourceLocation.tryParse(weightTag.getString("Item"));
            if (id != null) {
                this.exchangeWeights.put(id, clampWeight(weightTag.getInt("Weight")));
            }
        }
        // 读档后先按“未绑定”刷新一次，第一次 tick 会重新检查并绑定餐厅。
        this.refreshDisplay(null);
    }
}
