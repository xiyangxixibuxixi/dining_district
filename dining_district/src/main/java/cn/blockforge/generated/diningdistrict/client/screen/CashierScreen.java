package cn.blockforge.generated.diningdistrict.client.screen;

import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.client.ClientMineralCache;
import cn.blockforge.generated.diningdistrict.logic.MineralTable;
import cn.blockforge.generated.diningdistrict.menu.CashierMenu;
import cn.blockforge.generated.diningdistrict.network.C2SCashierWeightPacket;
import cn.blockforge.generated.diningdistrict.network.ModNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.List;

/**
 * 收银机容器界面（阶段 4 + 本轮扩展）。
 *
 * <p>左边上半部分是收银机自己的 3×9 物品栏，下半部分是玩家背包；左边右上角显示当前餐厅声望，
 * 底部显示是否已绑定餐厅、待结算进账、排队人数以及是否阻塞新点单。</p>
 *
 * <p>右边多出来一块面板：显示这家餐厅从开店到现在累计赚取了多少积分、相当于多少颗绿宝石，
 * 以及每样矿石值多少积分和这台收银机当前的兑换权重（点 - / + 调整，按住 Shift 一次调 10）。
 * 这些状态都来自服务端同步的数据，客户端只负责画出来和发请求。</p>
 */
@OnlyIn(Dist.CLIENT)
public class CashierScreen extends AbstractContainerScreen<CashierMenu> {
    private static final int MAIN_PANEL_WIDTH = 176;
    private static final int RIGHT_PANEL_X = 180;
    private static final int RIGHT_PANEL_WIDTH = 168;
    private static final int PANEL_WIDTH = RIGHT_PANEL_X + RIGHT_PANEL_WIDTH;
    private static final int PANEL_HEIGHT = 188;
    private static final int WEIGHT_ROW_START_Y = 58;
    private static final int WEIGHT_ROW_HEIGHT = 22;
    private static final int MAX_WEIGHT_ROWS = 6;

    private final List<Button> weightButtons = new ArrayList<>();
    private String weightKey = "";

    public CashierScreen(CashierMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = PANEL_WIDTH;
        this.imageHeight = PANEL_HEIGHT;
        // 玩家背包标题保持在原版位置（容器槽下面一行）。
        this.inventoryLabelY = 72;
    }

    @Override
    protected void init() {
        List<MineralTable.Entry> entries = ClientMineralCache.entries();
        int rows = Math.min(MAX_WEIGHT_ROWS, entries.size());
        this.imageHeight = Math.max(PANEL_HEIGHT,
                WEIGHT_ROW_START_Y + rows * WEIGHT_ROW_HEIGHT + 10);
        super.init();
        this.weightKey = "";
        this.weightButtons.clear();
        ensureWeightButtons();
    }

    /** 矿石价值表同步晚了也没关系：每帧检查一次，表变了就重建权重按钮。 */
    private void ensureWeightButtons() {
        List<MineralTable.Entry> entries = ClientMineralCache.entries();
        StringBuilder keyBuilder = new StringBuilder();
        for (MineralTable.Entry entry : entries) {
            keyBuilder.append(entry.id()).append('=').append(entry.value()).append(';');
        }
        String key = keyBuilder.toString();
        if (key.equals(this.weightKey)) {
            return;
        }
        this.weightKey = key;
        for (Button button : this.weightButtons) {
            this.removeWidget(button);
        }
        this.weightButtons.clear();

        BlockPos pos = this.menu.getPos();
        int count = Math.min(MAX_WEIGHT_ROWS, entries.size());
        for (int i = 0; i < count; i++) {
            MineralTable.Entry entry = entries.get(i);
            int rowX = this.leftPos + RIGHT_PANEL_X;
            int rowY = this.topPos + WEIGHT_ROW_START_Y + i * WEIGHT_ROW_HEIGHT;
            Button minus = Button.builder(Component.literal("-"),
                            button -> adjustWeight(entry.id(), -(Screen.hasShiftDown() ? 10 : 1)))
                    .bounds(rowX + 92, rowY + 3, 16, 16).build();
            Button plus = Button.builder(Component.literal("+"),
                            button -> adjustWeight(entry.id(), Screen.hasShiftDown() ? 10 : 1))
                    .bounds(rowX + 136, rowY + 3, 16, 16).build();
            this.addRenderableWidget(minus);
            this.addRenderableWidget(plus);
            this.weightButtons.add(minus);
            this.weightButtons.add(plus);
        }
    }

    private void adjustWeight(ResourceLocation mineralId, int delta) {
        if (mineralId == null) {
            return;
        }
        BlockPos pos = this.menu.getPos();
        int current = ClientMineralCache.weightOf(pos, mineralId);
        int next = Mth.clamp(current + delta,
                CashierBlockEntity.MIN_WEIGHT, CashierBlockEntity.MAX_WEIGHT);
        if (next == current) {
            return;
        }
        ClientMineralCache.setLocalWeight(pos, mineralId, next);
        ModNetwork.CHANNEL.sendToServer(new C2SCashierWeightPacket(pos, mineralId, next));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ensureWeightButtons();
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // 左边主面板：收银机物品栏 + 玩家背包 + 状态文字
        graphics.fill(x, y, x + MAIN_PANEL_WIDTH, y + this.imageHeight, 0xFFC6C6C6);
        graphics.renderOutline(x, y, MAIN_PANEL_WIDTH, this.imageHeight, 0xFF555555);

        // 右边面板：累计积分与矿石兑换权重
        int rightX = x + RIGHT_PANEL_X;
        graphics.fill(rightX, y, rightX + RIGHT_PANEL_WIDTH, y + this.imageHeight, 0xFFBEBEBE);
        graphics.renderOutline(rightX, y, RIGHT_PANEL_WIDTH, this.imageHeight, 0xFF555555);

        // 每个物品槽画一个内凹格子
        for (Slot slot : this.menu.slots) {
            int sx = x + slot.x - 1;
            int sy = y + slot.y - 1;
            graphics.fill(sx, sy, sx + 18, sy + 18, 0xFF8B8B8B);
            graphics.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0xFF373737);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(this.font, this.title,
                this.titleLabelX, this.titleLabelY, 0x404040, false);
        graphics.drawString(this.font, this.playerInventoryTitle,
                this.inventoryLabelX, this.inventoryLabelY, 0x404040, false);

        // 主面板右上角餐厅声望；未绑定时显示红色提示
        Component reputation = Component.translatable(
                "gui.dining_district.cashier.reputation", this.menu.getReputation());
        int repColor = this.menu.isBound() ? 0x1B6B1B : 0x8A1F1F;
        graphics.drawString(this.font, reputation,
                MAIN_PANEL_WIDTH - 8 - this.font.width(reputation), 6, repColor, false);

        // 底部第一行：绑定状态 + 待结算进账
        Component boundLine = this.menu.isBound()
                ? Component.translatable("gui.dining_district.cashier.bound")
                : Component.translatable("gui.dining_district.cashier.unbound");
        graphics.drawString(this.font, boundLine, 8, 168,
                this.menu.isBound() ? 0x404040 : 0x8A1F1F, false);

        Component incomeLine = Component.translatable(
                "gui.dining_district.cashier.income", this.menu.getPendingIncome());
        graphics.drawString(this.font, incomeLine,
                MAIN_PANEL_WIDTH - 8 - this.font.width(incomeLine), 168, 0x1B4F8A, false);

        // 底部第二行：排队人数 + 新点单状态
        Component queueLine = Component.translatable(
                "gui.dining_district.cashier.queue", this.menu.getQueueSize());
        graphics.drawString(this.font, queueLine, 8, 178, 0x404040, false);

        Component orderLine = this.menu.isBlocked()
                ? Component.translatable("gui.dining_district.cashier.blocked")
                : Component.translatable("gui.dining_district.cashier.normal");
        graphics.drawString(this.font, orderLine,
                MAIN_PANEL_WIDTH - 8 - this.font.width(orderLine), 178,
                this.menu.isBlocked() ? 0xAA5500 : 0x1B6B1B, false);

        renderRightPanel(graphics);
    }

    private void renderRightPanel(GuiGraphics graphics) {
        int x = RIGHT_PANEL_X;
        int maxTextWidth = RIGHT_PANEL_WIDTH - 12;

        Component panelTitle = Component.translatable("gui.dining_district.cashier.panel_title");
        graphics.drawString(this.font, fitText(panelTitle.getString(), maxTextWidth), x + 6, 6,
                0x404040, false);

        Component totalPoints = Component.translatable(
                "gui.dining_district.cashier.total_points", this.menu.getTotalEarned());
        graphics.drawString(this.font, fitText(totalPoints.getString(), maxTextWidth), x + 6, 19,
                this.menu.isBound() ? 0x1B4F8A : 0x606060, false);

        Component totalEmeralds = Component.translatable(
                "gui.dining_district.cashier.total_emeralds", this.menu.getEmeraldEquivalent());
        graphics.drawString(this.font, fitText(totalEmeralds.getString(), maxTextWidth), x + 6, 31,
                this.menu.isBound() ? 0x1B6B1B : 0x606060, false);

        Component weightTitle = Component.translatable("gui.dining_district.cashier.weights_title");
        graphics.drawString(this.font, fitText(weightTitle.getString(), maxTextWidth), x + 6, 46,
                0x404040, false);

        List<MineralTable.Entry> entries = ClientMineralCache.entries();
        if (entries.isEmpty()) {
            Component empty = Component.translatable("gui.dining_district.cashier.no_minerals");
            graphics.drawString(this.font, fitText(empty.getString(), maxTextWidth), x + 6, 62,
                    0x606060, false);
            return;
        }
        int count = Math.min(MAX_WEIGHT_ROWS, entries.size());
        BlockPos pos = this.menu.getPos();
        for (int i = 0; i < count; i++) {
            MineralTable.Entry entry = entries.get(i);
            int rowY = WEIGHT_ROW_START_Y + i * WEIGHT_ROW_HEIGHT;
            Item item = BuiltInRegistries.ITEM.get(entry.id());
            ItemStack stack = item == null ? ItemStack.EMPTY : new ItemStack(item);
            if (!stack.isEmpty()) {
                graphics.renderItem(stack, x + 4, rowY + 2);
            }
            String name = stack.isEmpty() ? entry.id().toString() : stack.getHoverName().getString();
            String valueText = Component.translatable(
                    "gui.dining_district.cashier.mineral_value", name, entry.value()).getString();
            graphics.drawString(this.font, fitText(valueText, 66), x + 22, rowY + 5, 0xFFFFFF, false);

            int weight = ClientMineralCache.weightOf(pos, entry.id());
            String weightText = String.valueOf(weight);
            int weightWidth = this.font.width(weightText);
            graphics.drawString(this.font, weightText,
                    x + 122 - weightWidth / 2, rowY + 5,
                    weight > 1 ? 0xD4A017 : 0x404040, false);
        }
    }

    private String fitText(String text, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) {
            return "";
        }
        if (this.font.width(text) <= maxWidth) {
            return text;
        }
        return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - 6)) + "...";
    }
}
