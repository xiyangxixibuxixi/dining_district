package cn.blockforge.generated.diningdistrict.client.screen;

import cn.blockforge.generated.diningdistrict.client.ClientMineralCache;
import cn.blockforge.generated.diningdistrict.data.MenuData;
import cn.blockforge.generated.diningdistrict.data.MenuEntry;
import cn.blockforge.generated.diningdistrict.logic.MineralTable;
import cn.blockforge.generated.diningdistrict.network.C2SMenuEditPacket;
import cn.blockforge.generated.diningdistrict.network.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 菜单编辑界面（阶段 5）。
 *
 * <p>左列是手里菜单已经记录的菜品：点一行选中它，再用下方按钮调价（-10 / -1 / +1 / +10）、
 * 切换启用状态或移除；右列是背包里所有能吃的食物，点一下就把这道菜加进菜单，
 * 基础价值取食物的饱食度，售价默认等于基础价值。</p>
 *
 * <p>这里所有操作都只是向服务端发请求；服务端校验并改写物品 NBT 后，会用
 * {@code S2CMenuSyncPacket} 把权威菜单发回来刷新列表。</p>
 */
@OnlyIn(Dist.CLIENT)
public class MenuEditorScreen extends Screen {
    private static final int ENTRY_ROW_HEIGHT = 22;
    private static final int FOOD_ROW_HEIGHT = 20;
    private static final int BUTTON_HEIGHT = 18;

    /** 服务端同步过来的菜单内容。 */
    private static final List<MenuEntry> SYNCED_ENTRIES = new ArrayList<>();

    private final InteractionHand hand;

    @Nullable
    private ResourceLocation selectedFood;
    private int entryScroll;
    private int foodScroll;
    private int oreScroll;
    private boolean feedbackError = true;
    private Component feedback;

    // 布局
    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;
    private int entryX;
    private int entryWidth;
    private int foodX;
    private int foodWidth;
    private int oreX;
    private int oreWidth;
    private int listTop;
    private int listBottom;
    private int listHeight;

    private Button toggleButton;

    public MenuEditorScreen(InteractionHand hand) {
        super(Component.translatable("gui.dining_district.menu.title"));
        this.hand = hand == null ? InteractionHand.MAIN_HAND : hand;
    }

    /** 收到服务端同步的菜单：覆盖本地列表。 */
    public static void applySync(List<MenuEntry> entries) {
        SYNCED_ENTRIES.clear();
        if (entries != null) {
            for (MenuEntry entry : entries) {
                if (entry != null && entry.getFood() != null && SYNCED_ENTRIES.size() < MenuData.MAX_ENTRIES) {
                    SYNCED_ENTRIES.add(entry.copy());
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 初始化界面
    // ------------------------------------------------------------------

    @Override
    protected void init() {
        this.panelWidth = Math.min(Math.max(240, this.width - 16), 560);
        this.panelHeight = Math.min(Math.max(180, this.height - 16), 230);
        this.panelLeft = (this.width - this.panelWidth) / 2;
        this.panelTop = (this.height - this.panelHeight) / 2;

        int innerLeft = this.panelLeft + 8;
        int innerWidth = this.panelWidth - 16;
        this.oreWidth = Math.max(56, (int) (innerWidth * 0.22D));
        int restWidth = Math.max(100, innerWidth - this.oreWidth - 16);
        this.entryWidth = Math.max(70, (int) (restWidth * 0.62D));
        this.foodWidth = Math.max(40, restWidth - this.entryWidth);
        this.entryX = innerLeft;
        this.foodX = innerLeft + this.entryWidth + 8;
        this.oreX = this.foodX + this.foodWidth + 8;
        this.listTop = this.panelTop + 44;
        this.listBottom = this.panelTop + this.panelHeight - 56;
        this.listHeight = Math.max(ENTRY_ROW_HEIGHT, this.listBottom - this.listTop);

        // 底部操作按钮：调价 / 开关 / 移除
        int actionY = this.panelTop + this.panelHeight - 50;
        int toggleWidth = 58;
        int removeWidth = 46;
        int priceWidth = Math.max(26, (innerWidth - toggleWidth - removeWidth - 20) / 4);
        int x = innerLeft;
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dining_district.menu.minus_big"),
                        button -> this.adjustPrice(-10))
                .bounds(x, actionY, priceWidth, BUTTON_HEIGHT).build());
        x += priceWidth + 4;
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dining_district.menu.minus"),
                        button -> this.adjustPrice(-1))
                .bounds(x, actionY, priceWidth, BUTTON_HEIGHT).build());
        x += priceWidth + 4;
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dining_district.menu.plus"),
                        button -> this.adjustPrice(1))
                .bounds(x, actionY, priceWidth, BUTTON_HEIGHT).build());
        x += priceWidth + 4;
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dining_district.menu.plus_big"),
                        button -> this.adjustPrice(10))
                .bounds(x, actionY, priceWidth, BUTTON_HEIGHT).build());
        x += priceWidth + 4;
        this.toggleButton = Button.builder(
                        Component.translatable("gui.dining_district.menu.toggle_none"),
                        button -> this.toggleSelected())
                .bounds(x, actionY, toggleWidth, BUTTON_HEIGHT).build();
        this.addRenderableWidget(this.toggleButton);
        x += toggleWidth + 4;
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dining_district.menu.remove"),
                        button -> this.removeSelected())
                .bounds(x, actionY, removeWidth, BUTTON_HEIGHT).build());

        // 完成按钮
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dining_district.menu.close"),
                        button -> this.onClose())
                .bounds(this.panelLeft + this.panelWidth - 60 - 8,
                        this.panelTop + this.panelHeight - 24, 60, BUTTON_HEIGHT).build());
    }

    // ------------------------------------------------------------------
    // 请求操作（都只是发请求，结果以服务端回包为准）
    // ------------------------------------------------------------------

    @Nullable
    private MenuEntry selectedEntry() {
        if (this.selectedFood == null) {
            return null;
        }
        for (MenuEntry entry : SYNCED_ENTRIES) {
            if (this.selectedFood.equals(entry.getFood())) {
                return entry;
            }
        }
        // 选中的菜已经被移除（或服务端同步后不在了）：清掉选择。
        this.selectedFood = null;
        return null;
    }

    private void setFeedback(Component text, boolean error) {
        this.feedback = text;
        this.feedbackError = error;
    }

    private void adjustPrice(int delta) {
        MenuEntry entry = this.selectedEntry();
        if (entry == null) {
            this.setFeedback(Component.translatable("gui.dining_district.menu.select_first"), true);
            return;
        }
        int newPrice = MenuEntry.clampPrice(entry.getPrice() + delta);
        if (newPrice == entry.getPrice()) {
            this.setFeedback(Component.translatable(newPrice <= MenuEntry.MIN_PRICE
                    ? "gui.dining_district.menu.price_min"
                    : "gui.dining_district.menu.price_max"), true);
            return;
        }
        // 本地先改一下让按钮立刻有反馈；服务端回包会覆盖成权威数值。
        entry.setPrice(newPrice);
        this.setFeedback(null, false);
        ModNetwork.CHANNEL.sendToServer(C2SMenuEditPacket.setPrice(this.hand, entry.getFood(), newPrice));
    }

    private void toggleSelected() {
        MenuEntry entry = this.selectedEntry();
        if (entry == null) {
            this.setFeedback(Component.translatable("gui.dining_district.menu.select_first"), true);
            return;
        }
        boolean next = !entry.isEnabled();
        entry.setEnabled(next);
        this.setFeedback(null, false);
        ModNetwork.CHANNEL.sendToServer(C2SMenuEditPacket.setEnabled(this.hand, entry.getFood(), next));
    }

    private void removeSelected() {
        MenuEntry entry = this.selectedEntry();
        if (entry == null) {
            this.setFeedback(Component.translatable("gui.dining_district.menu.select_first"), true);
            return;
        }
        ResourceLocation food = entry.getFood();
        SYNCED_ENTRIES.remove(entry);
        this.selectedFood = null;
        this.setFeedback(null, false);
        ModNetwork.CHANNEL.sendToServer(C2SMenuEditPacket.remove(this.hand, food));
    }

    private void addFromBackpack(int slot) {
        this.setFeedback(null, false);
        ModNetwork.CHANNEL.sendToServer(C2SMenuEditPacket.addFromSlot(this.hand, slot));
    }

    // ------------------------------------------------------------------
    // 背包里的可食用物品
    // ------------------------------------------------------------------

    /** 背包里可以加进菜单的食物，每种只列一行（保留第一个格子）。 */
    private List<BackpackItem> collectBackpackFood() {
        List<BackpackItem> result = new ArrayList<>();
        Minecraft minecraft = this.minecraft;
        if (minecraft == null || minecraft.player == null) {
            return result;
        }
        Inventory inventory = minecraft.player.getInventory();
        int size = Math.min(36, inventory.getContainerSize());
        Set<Item> seen = new HashSet<>();
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || !MenuData.isFood(stack)) {
                continue;
            }
            if (seen.add(stack.getItem())) {
                result.add(new BackpackItem(slot, stack));
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);

        // 每帧校正选择与滚动，防止同步后越界
        this.selectedEntry();
        List<BackpackItem> backpack = this.collectBackpackFood();
        List<MineralTable.Entry> minerals = ClientMineralCache.entries();
        clampScrolling(SYNCED_ENTRIES.size(), backpack.size(), minerals.size());

        int x = this.panelLeft;
        int y = this.panelTop;
        graphics.fill(x, y, x + this.panelWidth, y + this.panelHeight, 0xF0101010);
        graphics.renderOutline(x, y, this.panelWidth, this.panelHeight, 0xFF9A9A9A);
        graphics.drawCenteredString(this.font, this.title, x + this.panelWidth / 2, y + 8, 0xFFFFFF);

        // 反馈 / 操作提示
        Component tip = this.feedback != null
                ? this.feedback
                : Component.translatable("gui.dining_district.menu.hint");
        graphics.drawString(this.font, fitText(tip.getString(), this.panelWidth - 16),
                x + 8, y + 22, this.feedback != null && this.feedbackError ? 0xFF7070 : 0xA0A0A0, false);

        // 三列标题：菜单菜品 / 背包食物 / 矿石积分
        graphics.drawString(this.font,
                Component.translatable("gui.dining_district.menu.entries_header", SYNCED_ENTRIES.size()),
                this.entryX, y + 34, 0xFFFFFF, false);
        graphics.drawString(this.font,
                Component.translatable("gui.dining_district.menu.food_header"),
                this.foodX, y + 34, 0xFFFFFF, false);
        graphics.drawString(this.font,
                Component.translatable("gui.dining_district.menu.ore_header"),
                this.oreX, y + 34, 0xFFFFFF, false);

        // 列表底框
        graphics.fill(this.entryX, this.listTop,
                this.entryX + this.entryWidth, this.listBottom, 0x50000000);
        graphics.renderOutline(this.entryX, this.listTop,
                this.entryWidth, this.listHeight, 0xFF505050);
        graphics.fill(this.foodX, this.listTop,
                this.foodX + this.foodWidth, this.listBottom, 0x50000000);
        graphics.renderOutline(this.foodX, this.listTop,
                this.foodWidth, this.listHeight, 0xFF505050);
        graphics.fill(this.oreX, this.listTop,
                this.oreX + this.oreWidth, this.listBottom, 0x50000000);
        graphics.renderOutline(this.oreX, this.listTop,
                this.oreWidth, this.listHeight, 0xFF505050);

        // 列表内容在裁剪区里画，避免溢出面板
        graphics.flush();
        graphics.enableScissor(this.entryX, this.listTop, this.oreX + this.oreWidth, this.listBottom);
        renderEntryList(graphics, mouseX, mouseY);
        renderFoodList(graphics, backpack, mouseX, mouseY);
        renderOreList(graphics, minerals);
        graphics.flush();
        graphics.disableScissor();

        renderScrollbar(graphics, this.entryX, this.entryWidth, SYNCED_ENTRIES.size(),
                ENTRY_ROW_HEIGHT, this.entryScroll);
        renderScrollbar(graphics, this.foodX, this.foodWidth, backpack.size(),
                FOOD_ROW_HEIGHT, this.foodScroll);
        renderScrollbar(graphics, this.oreX, this.oreWidth, minerals.size(),
                FOOD_ROW_HEIGHT, this.oreScroll);

        // 底部提示
        graphics.drawString(this.font,
                fitText(Component.translatable("gui.dining_district.menu.footer").getString(),
                        Math.max(0, this.panelWidth - 16 - 60 - 12)),
                x + 8, y + this.panelHeight - 19, 0x909090, false);

        // 开关按钮的文字要跟着选中的菜品走
        if (this.toggleButton != null) {
            MenuEntry selected = this.selectedEntry();
            this.toggleButton.setMessage(selected == null
                    ? Component.translatable("gui.dining_district.menu.toggle_none")
                    : Component.translatable(selected.isEnabled()
                    ? "gui.dining_district.menu.toggle_on"
                    : "gui.dining_district.menu.toggle_off"));
        }

        // 按钮最后画，盖在面板之上
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderEntryList(GuiGraphics graphics, int mouseX, int mouseY) {
        if (SYNCED_ENTRIES.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.dining_district.menu.empty_entries"),
                    this.entryX + this.entryWidth / 2,
                    this.listTop + Math.max(4, this.listHeight / 2 - 4), 0x909090);
            return;
        }
        for (int i = this.entryScroll; i < SYNCED_ENTRIES.size(); i++) {
            int rowY = this.listTop + (i - this.entryScroll) * ENTRY_ROW_HEIGHT;
            if (rowY + ENTRY_ROW_HEIGHT > this.listBottom) {
                break;
            }
            MenuEntry entry = SYNCED_ENTRIES.get(i);
            boolean hovered = mouseX >= this.entryX && mouseX < this.entryX + this.entryWidth
                    && mouseY >= rowY && mouseY < rowY + ENTRY_ROW_HEIGHT
                    && mouseY >= this.listTop && mouseY < this.listBottom;
            boolean selected = entry.getFood().equals(this.selectedFood);
            if (selected) {
                graphics.fill(this.entryX, rowY, this.entryX + this.entryWidth,
                        rowY + ENTRY_ROW_HEIGHT - 1, 0x50FFD060);
                graphics.renderOutline(this.entryX, rowY, this.entryWidth, ENTRY_ROW_HEIGHT - 1, 0xFFFFD060);
            } else if (hovered) {
                graphics.fill(this.entryX, rowY, this.entryX + this.entryWidth,
                        rowY + ENTRY_ROW_HEIGHT - 1, 0x40FFFFFF);
            }

            Item item = BuiltInRegistries.ITEM.get(entry.getFood());
            ItemStack stack = item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
            if (!stack.isEmpty()) {
                graphics.renderItem(stack, this.entryX + 2, rowY + 3);
            }
            int textX = this.entryX + 22;

            String stateText = Component.translatable(entry.isEnabled()
                    ? "gui.dining_district.menu.on"
                    : "gui.dining_district.menu.off").getString();
            int stateWidth = this.font.width(stateText);
            graphics.drawString(this.font, stateText,
                    this.entryX + this.entryWidth - stateWidth - 5, rowY + 2,
                    entry.isEnabled() ? 0x70E070 : 0xD06060, false);

            String name = stack.isEmpty() ? entry.getFood().toString() : stack.getHoverName().getString();
            graphics.drawString(this.font,
                    fitText(name, this.entryX + this.entryWidth - textX - stateWidth - 10),
                    textX, rowY + 2, 0xFFFFFF, false);

            String priceText = Component.translatable("gui.dining_district.menu.price_line",
                    entry.getPrice(), entry.getBase()).getString();
            int priceColor = entry.getPrice() > entry.getBase() ? 0xE0D060
                    : entry.getPrice() < entry.getBase() ? 0x70C0FF : 0xA0A0A0;
            graphics.drawString(this.font,
                    fitText(priceText, this.entryX + this.entryWidth - textX - 8),
                    textX, rowY + 12, priceColor, false);
        }
    }

    private void renderFoodList(GuiGraphics graphics, List<BackpackItem> backpack,
                                int mouseX, int mouseY) {
        if (backpack.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.dining_district.menu.empty_food"),
                    this.foodX + this.foodWidth / 2,
                    this.listTop + Math.max(4, this.listHeight / 2 - 4), 0x909090);
            return;
        }
        for (int i = this.foodScroll; i < backpack.size(); i++) {
            int rowY = this.listTop + (i - this.foodScroll) * FOOD_ROW_HEIGHT;
            if (rowY + FOOD_ROW_HEIGHT > this.listBottom) {
                break;
            }
            BackpackItem item = backpack.get(i);
            boolean hovered = mouseX >= this.foodX && mouseX < this.foodX + this.foodWidth
                    && mouseY >= rowY && mouseY < rowY + FOOD_ROW_HEIGHT
                    && mouseY >= this.listTop && mouseY < this.listBottom;
            if (hovered) {
                graphics.fill(this.foodX, rowY, this.foodX + this.foodWidth,
                        rowY + FOOD_ROW_HEIGHT - 1, 0x40FFFFFF);
            }
            graphics.renderItem(item.stack(), this.foodX + 2, rowY + 2);
            int textX = this.foodX + 22;
            int textWidth = this.foodX + this.foodWidth - textX - 4;
            graphics.drawString(this.font,
                    fitText(item.stack().getHoverName().getString(), textWidth),
                    textX, rowY + 2, 0xFFFFFF, false);
            String detail = Component.translatable("gui.dining_district.menu.food_line",
                    item.stack().getCount(),
                    Component.translatable("gui.dining_district.menu.base_short",
                            MenuData.baseValueOf(item.stack())).getString()).getString();
            graphics.drawString(this.font, fitText(detail, textWidth),
                    textX, rowY + 11, 0xA0A0A0, false);
        }
    }

    /** 第三列：每种矿石值多少积分（数值来自服务端同步的矿石价值表）。 */
    private void renderOreList(GuiGraphics graphics, List<MineralTable.Entry> minerals) {
        if (minerals.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.dining_district.menu.empty_ores"),
                    this.oreX + this.oreWidth / 2,
                    this.listTop + Math.max(4, this.listHeight / 2 - 4), 0x909090);
            return;
        }
        for (int i = this.oreScroll; i < minerals.size(); i++) {
            int rowY = this.listTop + (i - this.oreScroll) * FOOD_ROW_HEIGHT;
            if (rowY + FOOD_ROW_HEIGHT > this.listBottom) {
                break;
            }
            MineralTable.Entry mineral = minerals.get(i);
            Item item = BuiltInRegistries.ITEM.get(mineral.id());
            ItemStack stack = item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
            if (!stack.isEmpty()) {
                graphics.renderItem(stack, this.oreX + 2, rowY + 2);
            }
            int textX = this.oreX + 22;
            int textWidth = this.oreX + this.oreWidth - textX - 4;
            String name = stack.isEmpty() ? mineral.id().toString() : stack.getHoverName().getString();
            graphics.drawString(this.font, fitText(name, textWidth), textX, rowY + 2, 0xFFFFFF, false);
            String valueText = Component.translatable(
                    "gui.dining_district.menu.ore_line", mineral.value()).getString();
            graphics.drawString(this.font, fitText(valueText, textWidth), textX, rowY + 11,
                    0xFFD060, false);
        }
    }

    private void renderScrollbar(GuiGraphics graphics, int columnX, int columnWidth,
                                 int size, int rowHeight, int scroll) {
        int maxScroll = maxScroll(size, rowHeight);
        if (maxScroll <= 0) {
            return;
        }
        int contentHeight = size * rowHeight;
        int barX = columnX + columnWidth - 3;
        int thumbHeight = Math.max(10, (int) ((float) this.listHeight * this.listHeight / contentHeight));
        int thumbY = this.listTop
                + (int) ((float) (this.listHeight - thumbHeight) * scroll / maxScroll);
        graphics.fill(barX, this.listTop, barX + 3, this.listBottom, 0x40000000);
        graphics.fill(barX, thumbY, barX + 3, thumbY + thumbHeight, 0xFFB0B0B0);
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

    // ------------------------------------------------------------------
    // 滚动与点击
    // ------------------------------------------------------------------

    private int maxScroll(int size, int rowHeight) {
        int visibleRows = Math.max(1, this.listHeight / rowHeight);
        return Math.max(0, size - visibleRows);
    }

    private void clampScrolling(int entryCount, int foodCount, int oreCount) {
        this.entryScroll = Math.max(0, Math.min(this.entryScroll,
                maxScroll(entryCount, ENTRY_ROW_HEIGHT)));
        this.foodScroll = Math.max(0, Math.min(this.foodScroll,
                maxScroll(foodCount, FOOD_ROW_HEIGHT)));
        this.oreScroll = Math.max(0, Math.min(this.oreScroll,
                maxScroll(oreCount, FOOD_ROW_HEIGHT)));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) {
            return false;
        }
        // 左列：选中一道菜
        if (mouseX >= this.entryX && mouseX < this.entryX + this.entryWidth
                && mouseY >= this.listTop && mouseY < this.listBottom) {
            int row = this.entryScroll + (int) ((mouseY - this.listTop) / ENTRY_ROW_HEIGHT);
            if (row >= 0 && row < SYNCED_ENTRIES.size()) {
                this.selectedFood = SYNCED_ENTRIES.get(row).getFood();
                this.setFeedback(null, false);
                return true;
            }
        }
        // 右列：把背包里的食物加入菜单
        if (mouseX >= this.foodX && mouseX < this.foodX + this.foodWidth
                && mouseY >= this.listTop && mouseY < this.listBottom) {
            List<BackpackItem> backpack = this.collectBackpackFood();
            int row = this.foodScroll + (int) ((mouseY - this.listTop) / FOOD_ROW_HEIGHT);
            if (row >= 0 && row < backpack.size()) {
                this.addFromBackpack(backpack.get(row).slot());
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseY >= this.listTop && mouseY < this.listBottom) {
            if (mouseX >= this.entryX && mouseX < this.entryX + this.entryWidth) {
                this.entryScroll -= (int) Math.signum(delta);
                clampScrolling(SYNCED_ENTRIES.size(), this.collectBackpackFood().size(),
                        ClientMineralCache.entries().size());
                return true;
            }
            if (mouseX >= this.foodX && mouseX < this.foodX + this.foodWidth) {
                this.foodScroll -= (int) Math.signum(delta);
                clampScrolling(SYNCED_ENTRIES.size(), this.collectBackpackFood().size(),
                        ClientMineralCache.entries().size());
                return true;
            }
            if (mouseX >= this.oreX && mouseX < this.oreX + this.oreWidth) {
                this.oreScroll -= (int) Math.signum(delta);
                clampScrolling(SYNCED_ENTRIES.size(), this.collectBackpackFood().size(),
                        ClientMineralCache.entries().size());
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 背包里一格可食用的物品。 */
    private record BackpackItem(int slot, ItemStack stack) {
    }
}
