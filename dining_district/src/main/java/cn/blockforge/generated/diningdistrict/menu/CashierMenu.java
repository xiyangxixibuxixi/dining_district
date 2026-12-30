package cn.blockforge.generated.diningdistrict.menu;

import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.data.CashierData;
import cn.blockforge.generated.diningdistrict.registry.ModBlocks;
import cn.blockforge.generated.diningdistrict.registry.ModMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * 收银机容器菜单（3 行 × 9 格，阶段 4）。
 *
 * <p>槽位直接读写收银机方块实体的物品栏；另外把收银机的显示数据
 * （餐厅声望 / 是否绑定 / 排队人数 / 是否阻塞，见 {@link CashierData}）
 * 挂到 {@code addDataSlots(...)} 上，由原版菜单同步机制每 tick 自动同步给客户端。</p>
 */
public class CashierMenu extends AbstractContainerMenu {
    private static final int CONTAINER_ROWS = 3;
    public static final int CONTAINER_SLOTS = CONTAINER_ROWS * 9;

    private final BlockPos pos;
    private final Container container;
    private final ContainerLevelAccess access;
    private final CashierData data;

    /** 服务端打开菜单时直接拿着方块实体构造。 */
    public CashierMenu(int containerId, Inventory playerInventory, CashierBlockEntity blockEntity) {
        this(containerId, playerInventory,
                new Target(blockEntity.getBlockPos(), blockEntity, blockEntity.getDisplayData()));
    }

    /** 客户端（以及按坐标打开时）根据位置找到同一台收银机。 */
    public CashierMenu(int containerId, Inventory playerInventory, BlockPos pos) {
        this(containerId, playerInventory, targetAt(playerInventory, pos));
    }

    private CashierMenu(int containerId, Inventory playerInventory, Target target) {
        super(ModMenus.CASHIER.get(), containerId);
        this.pos = target.pos();
        this.container = target.container();
        this.data = target.data();
        this.access = ContainerLevelAccess.create(playerInventory.player.level(), target.pos());

        checkContainerSize(this.container, CONTAINER_SLOTS);
        checkContainerDataCount(this.data, CashierData.COUNT);

        // 收银机自己的物品栏
        for (int row = 0; row < CONTAINER_ROWS; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(this.container, col + row * 9, 8 + col * 18, 18 + row * 18));
            }
        }

        // 玩家背包
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(playerInventory, col + row * 9 + 9, 8 + col * 18, 84 + row * 18));
            }
        }

        // 玩家快捷栏
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInventory, col, 8 + col * 18, 142));
        }

        // 把声望等 4 个显示数据挂上，由原版菜单框架自动同步。
        this.addDataSlots(this.data);
    }

    private static Target targetAt(Inventory playerInventory, BlockPos pos) {
        BlockEntity blockEntity = playerInventory.player.level().getBlockEntity(pos);
        if (blockEntity instanceof CashierBlockEntity cashier) {
            return new Target(pos, cashier, cashier.getDisplayData());
        }
        // 找不到方块实体时退回临时容器，避免客户端直接崩掉。
        return new Target(pos, new SimpleContainer(CONTAINER_SLOTS), new CashierData());
    }

    private record Target(BlockPos pos, Container container, CashierData data) {
    }

    // ------------------------------------------------------------------
    // 界面要显示的收银机状态
    // ------------------------------------------------------------------

    public int getReputation() {
        return this.data.getReputation();
    }

    public boolean isBound() {
        return this.data.isBound();
    }

    public int getQueueSize() {
        return this.data.getQueueSize();
    }

    public boolean isBlocked() {
        return this.data.isBlocked();
    }

    /** 当前累计、还没换算成矿石的进账金额。 */
    public int getPendingIncome() {
        return this.data.getPendingIncome();
    }

    /** 这家餐厅从开店到现在累计赚取的总积分。 */
    public int getTotalEarned() {
        return this.data.getTotalEarned();
    }

    /** 总积分换算成多少颗绿宝石。 */
    public int getEmeraldEquivalent() {
        return this.data.getEmeraldEquivalent();
    }

    /** 这台收银机方块的位置（界面按它读写兑换权重）。 */
    public BlockPos getPos() {
        return this.pos;
    }

    // ------------------------------------------------------------------
    // 快速移动（Shift 点击）
    // ------------------------------------------------------------------

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack result = ItemStack.EMPTY;
        Slot slot = this.slots.get(index);

        if (slot != null && slot.hasItem()) {
            ItemStack stack = slot.getItem();
            result = stack.copy();

            if (index < CONTAINER_SLOTS) {
                if (!this.moveItemStackTo(stack, CONTAINER_SLOTS, this.slots.size(), true)) {
                    return ItemStack.EMPTY;
                }
            } else if (!this.moveItemStackTo(stack, 0, CONTAINER_SLOTS, false)) {
                return ItemStack.EMPTY;
            }

            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
        }

        return result;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(this.access, player, ModBlocks.CASHIER.get());
    }
}
