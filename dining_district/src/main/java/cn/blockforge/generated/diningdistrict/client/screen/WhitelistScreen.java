package cn.blockforge.generated.diningdistrict.client.screen;

import cn.blockforge.generated.diningdistrict.client.render.EntityPreviewRenderer;
import cn.blockforge.generated.diningdistrict.network.C2SToggleWhitelistPacket;
import cn.blockforge.generated.diningdistrict.network.ModNetwork;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.ForgeSpawnEggItem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 顾客白名单勾选界面（阶段 2）。
 *
 * <p>列出注册表里的全部实体类型（遍历 {@link BuiltInRegistries#ENTITY_TYPE}，模组生物同样出现），
 * 每行显示旋转模型预览（失败时回退刷怪蛋 / 问号）、显示名和实体 ID。
 * 左键点击条目勾选或取消；请求先发给服务端校验，真正结果以服务端的同步包为准。</p>
 */
@OnlyIn(Dist.CLIENT)
public class WhitelistScreen extends Screen {
    private static final int ROW_HEIGHT = 32;
    private static final int PREVIEW_SIZE = 28;
    private static final int HEADER_HEIGHT = 28;
    private static final int FOOTER_HEIGHT = 30;
    private static final int CLOSE_BUTTON_WIDTH = 68;

    /** 服务端同步过来的“已勾选”集合；界面每帧都读它，所以同步包一到勾选状态立刻刷新。 */
    public static final Set<ResourceLocation> SYNCED_ALLOWED = new LinkedHashSet<>();

    private record Row(ResourceLocation id, EntityType<?> type, Component name) {
    }

    private final InteractionHand hand;
    private final List<Row> rows = new ArrayList<>();
    private final EntityPreviewRenderer previewRenderer = new EntityPreviewRenderer();

    private int scroll;
    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;
    private int listLeft;
    private int listTop;
    private int listWidth;
    private int listHeight;

    public WhitelistScreen(InteractionHand hand) {
        super(Component.translatable("gui.dining_district.whitelist.title"));
        this.hand = hand == null ? InteractionHand.MAIN_HAND : hand;
    }

    /** 收到服务端白名单同步：覆盖本地状态。 */
    public static void applySync(List<ResourceLocation> allowedEntityIds) {
        SYNCED_ALLOWED.clear();
        if (allowedEntityIds != null) {
            for (ResourceLocation id : allowedEntityIds) {
                if (id != null) {
                    SYNCED_ALLOWED.add(id);
                }
            }
        }
    }

    @Override
    protected void init() {
        this.panelWidth = Math.max(180, Math.min(this.width - 16, 380));
        this.panelHeight = Math.max(120, Math.min(this.height - 16, 280));
        this.panelLeft = (this.width - this.panelWidth) / 2;
        this.panelTop = (this.height - this.panelHeight) / 2;
        this.listLeft = this.panelLeft + 8;
        this.listTop = this.panelTop + HEADER_HEIGHT;
        // 右侧留出 8 格给滚动条
        this.listWidth = Math.max(40, this.panelWidth - 16 - 8);
        this.listHeight = Math.max(ROW_HEIGHT, this.panelHeight - HEADER_HEIGHT - FOOTER_HEIGHT);

        if (this.rows.isEmpty()) {
            this.buildRows();
        }
        this.clampScroll();

        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dining_district.whitelist.close"),
                        button -> this.onClose())
                .bounds(this.panelLeft + this.panelWidth - CLOSE_BUTTON_WIDTH - 8,
                        this.panelTop + this.panelHeight - 24,
                        CLOSE_BUTTON_WIDTH, 18)
                .build());
    }

    private void buildRows() {
        List<EntityType<?>> types = new ArrayList<>();
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            if (type != null) {
                types.add(type);
            }
        }
        // 按实体 ID 排序，方便查找。
        types.sort(Comparator.comparing(type -> {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            return id == null ? "" : id.toString();
        }));
        for (EntityType<?> type : types) {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (id == null) {
                continue;
            }
            Component name;
            try {
                name = type.getDescription();
            } catch (Throwable throwable) {
                name = Component.literal(id.toString());
            }
            this.rows.add(new Row(id, type, name));
        }
    }

    private void clampScroll() {
        int maxScroll = Math.max(0, this.rows.size() * ROW_HEIGHT - this.listHeight);
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);

        // 面板底色与边框
        graphics.fill(this.panelLeft, this.panelTop,
                this.panelLeft + this.panelWidth, this.panelTop + this.panelHeight, 0xF0101010);
        graphics.renderOutline(this.panelLeft, this.panelTop, this.panelWidth, this.panelHeight, 0xFF9A9A9A);

        // 标题
        graphics.drawCenteredString(this.font, this.title,
                this.panelLeft + this.panelWidth / 2, this.panelTop + 8, 0xFFFFFF);

        // 已勾选数量
        Component count = Component.translatable(
                "gui.dining_district.whitelist.count", SYNCED_ALLOWED.size());
        int countWidth = this.font.width(count);
        graphics.drawString(this.font, count,
                this.panelLeft + this.panelWidth - 8 - countWidth, this.panelTop + 9,
                SYNCED_ALLOWED.isEmpty() ? 0xB0B0B0 : 0x9BE89B, false);

        int contentHeight = this.rows.size() * ROW_HEIGHT;
        int maxScroll = Math.max(0, contentHeight - this.listHeight);
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll);

        if (this.rows.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.dining_district.whitelist.empty"),
                    this.listLeft + this.listWidth / 2,
                    this.listTop + this.listHeight / 2 - 4, 0xA0A0A0);
        } else {
            // 先把裁剪区域外已画的内容刷出去，免得它们也被后面的裁剪框切掉。
            graphics.flush();
            graphics.enableScissor(this.listLeft, this.listTop,
                    this.listLeft + this.listWidth, this.listTop + this.listHeight);
            int first = Math.max(0, this.scroll / ROW_HEIGHT);
            int last = Math.min(this.rows.size(),
                    (this.scroll + this.listHeight + ROW_HEIGHT - 1) / ROW_HEIGHT);
            float yaw = (float) ((Util.getMillis() % 8000L) / 8000.0D * 360.0D);
            for (int i = first; i < last; i++) {
                int rowY = this.listTop + i * ROW_HEIGHT - this.scroll;
                boolean hovered = mouseX >= this.listLeft && mouseX < this.listLeft + this.listWidth
                        && mouseY >= rowY && mouseY < rowY + ROW_HEIGHT
                        && mouseY >= this.listTop && mouseY < this.listTop + this.listHeight;
                this.renderRow(graphics, this.rows.get(i), rowY, hovered, yaw);
            }
            // 行内渲染实体时会自己刷缓冲；离开裁剪区前再刷一次，确保最后一行文字也被正确裁剪。
            graphics.flush();
            graphics.disableScissor();
            this.renderScrollbar(graphics, contentHeight, maxScroll);
        }

        // 底部操作提示
        Component hint = Component.translatable("gui.dining_district.whitelist.hint");
        int hintMaxWidth = Math.max(0, this.panelWidth - 16 - CLOSE_BUTTON_WIDTH - 12);
        String hintText = hint.getString();
        if (this.font.width(hintText) > hintMaxWidth && hintMaxWidth > 0) {
            hintText = this.font.plainSubstrByWidth(hintText, Math.max(0, hintMaxWidth - 6)) + "...";
        }
        graphics.drawString(this.font, hintText,
                this.panelLeft + 8, this.panelTop + this.panelHeight - 19, 0x909090, false);

        // 按钮最后绘制，盖在面板之上
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderRow(GuiGraphics graphics, Row row, int rowY, boolean hovered, float yaw) {
        boolean selected = SYNCED_ALLOWED.contains(row.id);
        int rowRight = this.listLeft + this.listWidth;

        if (hovered) {
            graphics.fill(this.listLeft, rowY, rowRight, rowY + ROW_HEIGHT - 1, 0x40FFFFFF);
        } else if (selected) {
            graphics.fill(this.listLeft, rowY, rowRight, rowY + ROW_HEIGHT - 1, 0x2018A018);
        }
        if (selected) {
            graphics.fill(this.listLeft, rowY, this.listLeft + 2, rowY + ROW_HEIGHT - 1, 0xFF3FD43F);
        }

        // 模型预览区（失败则回退图标）
        int previewX = this.listLeft + 4;
        int previewY = rowY + (ROW_HEIGHT - PREVIEW_SIZE) / 2;
        graphics.fill(previewX, previewY,
                previewX + PREVIEW_SIZE, previewY + PREVIEW_SIZE, 0x60000000);
        boolean rendered = this.previewRenderer.render(
                graphics, previewX, previewY, PREVIEW_SIZE, row.type, yaw);
        if (!rendered) {
            this.renderFallbackIcon(graphics, row.type, previewX, previewY);
        }

        int checkSize = 10;
        int checkX = rowRight - checkSize - 6;
        int checkY = rowY + (ROW_HEIGHT - checkSize) / 2;
        int textX = previewX + PREVIEW_SIZE + 6;
        int maxTextWidth = Math.max(20, checkX - textX - 6);

        String nameText = this.fitText(row.name.getString(), maxTextWidth);
        graphics.drawString(this.font, nameText, textX, rowY + 5,
                selected ? 0x9BFF9B : 0xFFFFFF, false);
        String idText = this.fitText(row.id.toString(), maxTextWidth);
        graphics.drawString(this.font, idText, textX, rowY + 17, 0x9A9A9A, false);

        // 勾选框：未选是深色内芯，选中是亮绿色内芯
        graphics.fill(checkX, checkY, checkX + checkSize, checkY + checkSize,
                selected ? 0xFF3FD43F : 0xFF505050);
        if (selected) {
            graphics.fill(checkX + 2, checkY + 2,
                    checkX + checkSize - 2, checkY + checkSize - 2, 0xFFB8FFB8);
        } else {
            graphics.fill(checkX + 2, checkY + 2,
                    checkX + checkSize - 2, checkY + checkSize - 2, 0xFF202020);
        }
    }

    private String fitText(String text, int maxWidth) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (this.font.width(text) <= maxWidth) {
            return text;
        }
        return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - 6)) + "...";
    }

    private void renderFallbackIcon(GuiGraphics graphics, EntityType<?> type, int x, int y) {
        ItemStack egg = ItemStack.EMPTY;
        try {
            SpawnEggItem item = ForgeSpawnEggItem.fromEntityType(type);
            if (item != null) {
                egg = new ItemStack(item);
            }
        } catch (Throwable ignored) {
            egg = ItemStack.EMPTY;
        }
        if (!egg.isEmpty()) {
            graphics.renderItem(egg, x + (PREVIEW_SIZE - 16) / 2, y + (PREVIEW_SIZE - 16) / 2);
        } else {
            graphics.drawCenteredString(this.font, Component.literal("?"),
                    x + PREVIEW_SIZE / 2, y + (PREVIEW_SIZE - 8) / 2, 0x909090);
        }
    }

    private void renderScrollbar(GuiGraphics graphics, int contentHeight, int maxScroll) {
        if (maxScroll <= 0) {
            return;
        }
        int barX = this.listLeft + this.listWidth + 2;
        int barWidth = 4;
        int thumbHeight = Math.max(12, (int) ((float) this.listHeight * this.listHeight / contentHeight));
        int thumbY = this.listTop
                + (int) ((float) (this.listHeight - thumbHeight) * this.scroll / maxScroll);
        graphics.fill(barX, this.listTop, barX + barWidth, this.listTop + this.listHeight, 0x40000000);
        graphics.fill(barX, thumbY, barX + barWidth, thumbY + thumbHeight, 0xFFB0B0B0);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == 0
                && mouseX >= this.listLeft && mouseX < this.listLeft + this.listWidth
                && mouseY >= this.listTop && mouseY < this.listTop + this.listHeight) {
            int index = (int) ((mouseY - this.listTop + this.scroll) / ROW_HEIGHT);
            if (index >= 0 && index < this.rows.size()) {
                Row row = this.rows.get(index);
                boolean allowed = !SYNCED_ALLOWED.contains(row.id);
                // 先本地更新让勾选立刻有反馈；服务端回包会覆盖成权威结果。
                if (allowed) {
                    SYNCED_ALLOWED.add(row.id);
                } else {
                    SYNCED_ALLOWED.remove(row.id);
                }
                ModNetwork.CHANNEL.sendToServer(
                        new C2SToggleWhitelistPacket(this.hand, row.id, allowed));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseX >= this.listLeft && mouseX < this.listLeft + this.listWidth
                && mouseY >= this.listTop && mouseY < this.listTop + this.listHeight) {
            int maxScroll = Math.max(0, this.rows.size() * ROW_HEIGHT - this.listHeight);
            this.scroll = Mth.clamp(
                    this.scroll - (int) Math.round(delta * ROW_HEIGHT * 2), 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        super.removed();
        this.previewRenderer.close();
    }
}
