package cn.blockforge.generated.diningdistrict.client.screen;

import cn.blockforge.generated.diningdistrict.data.OrderItem;
import cn.blockforge.generated.diningdistrict.network.C2SConfirmOrderPacket;
import cn.blockforge.generated.diningdistrict.network.ModNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.List;

/**
 * 队首顾客点单界面（阶段 6）。
 *
 * <p>服务端在玩家右键队首顾客时把顾客想点的菜（菜品、份数、售价）用
 * {@code S2COrderPreviewPacket} 发过来，这个界面只负责显示并让玩家点“确认点单”。
 * 点确认会发送 {@code C2SConfirmOrderPacket}，服务端再次校验状态、队首位置和菜单后
 * 才真正下单并把顾客切到找座位状态；客户端不会自己改任何游戏状态。</p>
 */
@OnlyIn(Dist.CLIENT)
public class CustomerOrderScreen extends Screen {
    private static final int ROW_HEIGHT = 24;
    private static final int BUTTON_HEIGHT = 18;
    private static final int MAX_LIST_HEIGHT = 132;

    /** 当前服务端同步过来的订单预览。 */
    private static final List<OrderItem> SYNCED_ITEMS = new ArrayList<>();
    private static int syncedEntityId = -1;

    private final int entityId;
    private int scroll;

    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;
    private int listLeft;
    private int listTop;
    private int listWidth;
    private int listHeight;

    public CustomerOrderScreen(int entityId) {
        super(Component.translatable("gui.dining_district.order.title"));
        this.entityId = entityId;
    }

    /** 收到服务端同步来的订单预览：覆盖本地缓存。 */
    public static void applySync(int entityId, List<OrderItem> items) {
        syncedEntityId = entityId;
        SYNCED_ITEMS.clear();
        if (items != null) {
            for (OrderItem item : items) {
                if (item != null && item.getFood() != null && SYNCED_ITEMS.size() < 32) {
                    SYNCED_ITEMS.add(item.copy());
                }
            }
        }
    }

    private List<OrderItem> items() {
        return this.entityId == syncedEntityId ? SYNCED_ITEMS : List.of();
    }

    @Override
    protected void init() {
        List<OrderItem> items = this.items();
        this.panelWidth = Math.max(180, Math.min(this.width - 16, 300));
        int contentHeight = Math.min(Math.max(ROW_HEIGHT, items.size() * ROW_HEIGHT), MAX_LIST_HEIGHT);
        this.panelHeight = Math.max(130, contentHeight + 96);
        this.panelHeight = Math.min(this.panelHeight, this.height - 16);
        this.panelLeft = (this.width - this.panelWidth) / 2;
        this.panelTop = (this.height - this.panelHeight) / 2;

        this.listLeft = this.panelLeft + 8;
        this.listTop = this.panelTop + 32;
        this.listWidth = this.panelWidth - 16;
        this.listHeight = Math.max(ROW_HEIGHT, contentHeight);

        int buttonY = this.panelTop + this.panelHeight - BUTTON_HEIGHT - 8;
        int buttonWidth = 76;
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dining_district.order.confirm"),
                        button -> this.confirm())
                .bounds(this.panelLeft + this.panelWidth - buttonWidth - 8, buttonY, buttonWidth, BUTTON_HEIGHT)
                .build());
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dining_district.order.cancel"),
                        button -> this.onClose())
                .bounds(this.panelLeft + 8, buttonY, buttonWidth, BUTTON_HEIGHT)
                .build());
    }

    private void confirm() {
        ModNetwork.CHANNEL.sendToServer(new C2SConfirmOrderPacket(this.entityId));
        this.onClose();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        List<OrderItem> items = this.items();
        int content = items.size() * ROW_HEIGHT;
        int maxScroll = Math.max(0, content - this.listHeight);
        if (maxScroll > 0) {
            this.scroll = Mth.clamp(this.scroll - (int) Math.round(delta * ROW_HEIGHT), 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.fill(this.panelLeft, this.panelTop,
                this.panelLeft + this.panelWidth, this.panelTop + this.panelHeight, 0xF0101010);
        graphics.renderOutline(this.panelLeft, this.panelTop, this.panelWidth, this.panelHeight, 0xFF9A9A9A);
        graphics.drawCenteredString(this.font, this.title,
                this.panelLeft + this.panelWidth / 2, this.panelTop + 9, 0xFFFFFF);

        List<OrderItem> items = this.items();
        if (items.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.dining_district.order.empty"),
                    this.listLeft + this.listWidth / 2,
                    this.listTop + this.listHeight / 2 - 4, 0xA0A0A0);
        } else {
            int content = items.size() * ROW_HEIGHT;
            int maxScroll = Math.max(0, content - this.listHeight);
            this.scroll = Mth.clamp(this.scroll, 0, maxScroll);

            graphics.flush();
            graphics.enableScissor(this.listLeft, this.listTop,
                    this.listLeft + this.listWidth, this.listTop + this.listHeight);
            int first = Math.max(0, this.scroll / ROW_HEIGHT);
            int last = Math.min(items.size(),
                    (this.scroll + this.listHeight + ROW_HEIGHT - 1) / ROW_HEIGHT);
            for (int i = first; i < last; i++) {
                int rowY = this.listTop + i * ROW_HEIGHT - this.scroll;
                if (i % 2 == 0) {
                    graphics.fill(this.listLeft, rowY, this.listLeft + this.listWidth, rowY + ROW_HEIGHT - 1,
                            0x18FFFFFF);
                }
                this.renderRow(graphics, items.get(i), rowY);
            }
            graphics.flush();
            graphics.disableScissor();
        }

        // 合计：总份数与总价
        int totalNeed = 0;
        int totalPrice = 0;
        for (OrderItem item : items) {
            totalNeed += item.getNeed();
            totalPrice += item.getTotalPrice();
        }
        if (!items.isEmpty()) {
            Component total = Component.translatable(
                    "gui.dining_district.order.total", totalNeed, totalPrice);
            graphics.drawCenteredString(this.font, total,
                    this.panelLeft + this.panelWidth / 2,
                    this.listTop + this.listHeight + 8, 0xFFE0A0);
        }

        // 底部提示文字
        Component hint = Component.translatable("gui.dining_district.order.footer");
        String hintText = hint.getString();
        int maxHintWidth = this.panelWidth - 16;
        if (this.font.width(hintText) > maxHintWidth && maxHintWidth > 0) {
            hintText = this.font.plainSubstrByWidth(hintText, Math.max(0, maxHintWidth - 6)) + "...";
        }
        graphics.drawString(this.font, hintText,
                this.panelLeft + 8, this.panelTop + this.panelHeight - 38, 0x909090, false);

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderRow(GuiGraphics graphics, OrderItem item, int rowY) {
        ResourceLocation foodId = item.getFood();
        Item minecraftItem = BuiltInRegistries.ITEM.get(foodId);
        ItemStack stack = minecraftItem == null ? ItemStack.EMPTY : new ItemStack(minecraftItem);
        graphics.renderItem(stack, this.listLeft + 2, rowY + 4);

        Component foodName = stack.isEmpty()
                ? Component.literal(String.valueOf(foodId))
                : stack.getHoverName();
        Component line = Component.translatable("gui.dining_district.order.line", foodName, item.getNeed());
        graphics.drawString(this.font, line, this.listLeft + 24, rowY + 5, 0xFFFFFF, false);

        Component price = Component.translatable("gui.dining_district.order.price",
                item.getPrice(), item.getTotalPrice());
        int priceWidth = this.font.width(price);
        graphics.drawString(this.font, price,
                this.listLeft + this.listWidth - priceWidth - 4, rowY + 8, 0xA0A0A0, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
