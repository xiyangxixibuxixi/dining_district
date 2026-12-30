package cn.blockforge.generated.diningdistrict.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 在界面里渲染实体的旋转预览图（阶段 2：白名单勾选界面）。
 *
 * <p>做法：按实体类型在客户端创建一份临时实体实例（不会加入世界，也不发包），
 * 缓存起来反复用 {@link EntityRenderDispatcher} 渲染；每帧改一下朝向就是“旋转预览”。
 * 模组生物只要客户端有渲染器就能正常显示。</p>
 *
 * <p>任何实体类型在创建或渲染时抛异常，都会被记为“不可预览”，界面自动回退到刷怪蛋图标或问号，
 * 不会把整个界面拖崩。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class EntityPreviewRenderer {
    /** 最多缓存多少个实体实例，防止把全部实体类型都滚一遍时占太多内存。 */
    private static final int MAX_CACHED_ENTITIES = 512;
    /** 满亮度，预览不受界面位置光照影响。 */
    private static final int FULL_BRIGHT = 0xF000F0;

    private final Map<EntityType<?>, Entity> cache = new HashMap<>();
    private final Set<EntityType<?>> failed = new HashSet<>();

    /**
     * 尝试在 (x, y) 起点、大小为 size 的方框里渲染一个旋转的实体预览。
     *
     * @return true 表示渲染成功；false 表示该类型无法预览（调用方应画回退图标）
     */
    public boolean render(GuiGraphics graphics, int x, int y, int size, EntityType<?> type, float yawDegrees) {
        if (type == null || size <= 0 || this.failed.contains(type)) {
            return false;
        }
        Entity entity = this.getOrCreate(type);
        if (entity == null) {
            return false;
        }

        Minecraft minecraft = Minecraft.getInstance();
        EntityRenderDispatcher dispatcher = minecraft.getEntityRenderDispatcher();
        if (dispatcher == null) {
            return false;
        }

        // 按生物碰撞箱尺寸算出合适的缩放，尽量把模型放进方框里。
        float available = Math.max(4.0F, size - 6.0F);
        float width = Math.max(type.getWidth(), 0.1F);
        float height = Math.max(type.getHeight(), 0.1F);
        float scale = Math.min(available / width, available / height) * 0.75F;
        scale = Mth.clamp(scale, 0.02F, 40.0F);

        PoseStack pose = graphics.pose();
        pose.pushPose();
        boolean shadowBefore = true;
        try {
            pose.translate(x + size / 2.0F, y + size - 2.0F, 100.0F);
            pose.scale(scale, scale, scale);
            // GUI 坐标的 Y 轴向下，翻转一下才能让模型头朝上。
            pose.mulPose(Axis.ZP.rotationDegrees(180.0F));

            entity.setPos(0.0D, 0.0D, 0.0D);
            entity.setYRot(yawDegrees);
            entity.setXRot(0.0F);
            entity.yRotO = yawDegrees;
            entity.xRotO = 0.0F;
            // 让部分带摆动动画的渲染器动起来（不参与真实 tick，安全）。
            entity.tickCount = (int) ((Util.getMillis() / 50L) % 100000L);
            if (entity instanceof LivingEntity living) {
                living.yBodyRot = yawDegrees;
                living.yBodyRotO = yawDegrees;
                living.yHeadRot = yawDegrees;
                living.yHeadRotO = yawDegrees;
            }

            dispatcher.setRenderShadow(false);
            shadowBefore = false;
            MultiBufferSource.BufferSource buffer = graphics.bufferSource();
            dispatcher.render(entity, 0.0D, 0.0D, 0.0D, yawDegrees, 1.0F, pose, buffer, FULL_BRIGHT);
            buffer.endBatch();
        } catch (Throwable throwable) {
            // 模组生物渲染器缺失、构造要求特殊参数等情况：记住失败，后续直接走图标回退。
            this.failed.add(type);
            this.cache.remove(type);
            return false;
        } finally {
            try {
                if (!shadowBefore) {
                    dispatcher.setRenderShadow(true);
                }
            } catch (Throwable ignored) {
                // 恢复渲染状态失败不影响界面继续绘制
            }
            pose.popPose();
        }
        return true;
    }

    private Entity getOrCreate(EntityType<?> type) {
        Entity cached = this.cache.get(type);
        if (cached != null) {
            return cached;
        }
        Minecraft minecraft = Minecraft.getInstance();
        // 玩家类型需要完整玩家数据，直接在预览里跳过，交给图标回退。
        if (minecraft.level == null || type == EntityType.PLAYER) {
            this.failed.add(type);
            return null;
        }
        if (this.cache.size() >= MAX_CACHED_ENTITIES) {
            this.failed.add(type);
            return null;
        }
        try {
            Entity created = type.create(minecraft.level);
            if (created == null) {
                this.failed.add(type);
                return null;
            }
            this.cache.put(type, created);
            return created;
        } catch (Throwable throwable) {
            this.failed.add(type);
            return null;
        }
    }

    /** 界面关闭时释放缓存的临时实体。 */
    public void close() {
        this.cache.clear();
        this.failed.clear();
    }
}
