package cn.blockforge.generated.diningdistrict.client.render;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.entity.RestaurantCustomerEntity;
import cn.blockforge.generated.diningdistrict.registry.ModEntities;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 顾客实体渲染器（阶段 6 重构）。
 *
 * <p>外观优先复用 {@code displayEntityId} 指向的实体类型模型：客户端按这个 ID 建一个不在世界里的
 * 临时实体，用 {@code EntityRenderDispatcher} 直接渲染；如果这种实体没有可用模型、创建或渲染抛异常
 * （例如模组实体需要特殊客户端数据），就记住失败并回退到原版人形占位模型。
 * 这样“白名单选外观来源”的接口保留了，同时不会因为跨模组渲染太复杂而阻塞排队玩法。</p>
 *
 * <p>每个顾客单独缓存一份临时外观实体和行走动画进度，避免多个顾客共用同一份动画状态：
 * 否则一个人走路时，旁边站着不动的同外观顾客也会跟着迈步。</p>
 */
@OnlyIn(Dist.CLIENT)
public class RestaurantCustomerRenderer
        extends MobRenderer<RestaurantCustomerEntity, HumanoidModel<RestaurantCustomerEntity>> {
    /** 回退占位模型使用的原版贴图（僵尸人形）。 */
    private static final ResourceLocation FALLBACK_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("minecraft", "textures/entity/zombie/zombie.png");

    /**
     * 一位顾客专属的临时外观实例。
     *
     * <p>{@code seatVehicle} 是一艘只在客户端存在、不放进世界的“假船”：顾客坐下时让外观实体临时骑上去，
     * 原版 {@code LivingEntityRenderer} 看到实体在骑乘就会走 HumanoidModel 的 riding 分支，
     * 摆出和坐船一样的腿前伸姿势。</p>
     */
    private static final class DisplaySlot {
        final ResourceLocation displayId;
        final Entity entity;
        @Nullable
        final Entity seatVehicle;
        /** 当前外观实体是不是正骑着假船（坐姿）。 */
        boolean seated;
        /** 上一次同步行走动画时的顾客 tickCount。 */
        int lastAnimTick = Integer.MIN_VALUE;
        /** 上一次同步时顾客本体行走动画的相位（position）。 */
        float lastAnimPosition;
        boolean animInitialized;
        /** 外观（皮肤/衣服/头发）没设上时的重试次数。 */
        int lookRetries;

        DisplaySlot(ResourceLocation displayId, Entity entity, @Nullable Entity seatVehicle) {
            this.displayId = displayId;
            this.entity = entity;
            this.seatVehicle = seatVehicle;
        }
    }

    /** 顾客实体 ID -> 这位顾客专属的外观实例。 */
    private final Map<Integer, DisplaySlot> displaySlots = new HashMap<>();
    private final Set<ResourceLocation> displayFailed = new HashSet<>();
    @Nullable
    private Level cachedLevel;
    private int renderCounter;

    public RestaurantCustomerRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.ZOMBIE)), 0.5F);
    }

    @Override
    public ResourceLocation getTextureLocation(RestaurantCustomerEntity entity) {
        return FALLBACK_TEXTURE;
    }

    @Override
    public void render(RestaurantCustomerEntity entity, float entityYaw, float partialTicks,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        if (this.renderDisplayEntity(entity, entityYaw, partialTicks, poseStack, buffer, packedLight)) {
            // 头顶名字原本是原版 MobRenderer.render 顺手画的；走外观模型分支时不会经过它，
            // 这里自己补上，否则换成外观模型的顾客头顶什么都不显示。
            if (this.shouldShowName(entity)) {
                this.renderNameTag(entity, entity.getDisplayName(), poseStack, buffer, packedLight);
            }
            return;
        }
        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
    }

    /**
     * 回退人形模型也套用坐船姿势：原版在每次渲染前都会把 {@code model.riding} 重置成实体的真实骑乘状态，
     * 而顾客是自己“坐”在座位上的，不是真的骑着谁。这里在 {@code setupAnim} 之前把标记补回去，
     * 腿和手臂就会摆出腿前伸的坐姿。
     */
    @Override
    protected void setupRotations(RestaurantCustomerEntity entity, PoseStack poseStack,
                                  float ageInTicks, float rotationYaw, float partialTicks) {
        super.setupRotations(entity, poseStack, ageInTicks, rotationYaw, partialTicks);
        this.model.riding = entity.isSitting();
    }

    /** 尝试用 displayEntityId 对应的模型渲染；失败返回 false 由调用方回退人形模型。 */
    private boolean renderDisplayEntity(RestaurantCustomerEntity customer, float entityYaw, float partialTicks,
                                        PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        ResourceLocation displayId = customer.getDisplayEntityId();
        if (displayId == null || this.displayFailed.contains(displayId)) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            // 世界还没准备好：这次先不渲染外观，但不要把它当成“模型不可用”永久拉黑。
            return false;
        }
        this.maybePruneStaleSlots(minecraft.level);
        DisplaySlot slot = this.getOrCreateDisplay(minecraft.level, customer, displayId);
        if (slot == null) {
            this.displayFailed.add(displayId);
            DiningDistrictMod.LOGGER.warn("顾客外观 {} 无法创建（未注册或模型不可用），已回退人形占位模型",
                    displayId);
            return false;
        }
        EntityRenderDispatcher dispatcher = minecraft.getEntityRenderDispatcher();
        if (dispatcher == null) {
            return false;
        }
        Entity display = slot.entity;
        try {
            // 外观（凡家物语的皮肤/衣服/头发、车万女仆的模型 ID）如果还没设上，
            // 说明第一次设置时资源还没准备好，这里补一次。
            if (slot.lookRetries < 3
                    && (!McaVillagerCompat.hasLook(display) || !TlmMaidCompat.hasModel(display))) {
                slot.lookRetries++;
                McaVillagerCompat.applyRandomLook(display, customer.getX(), customer.getY(), customer.getZ());
                TlmMaidCompat.applyRandomModel(display);
            }
            display.setPos(0.0D, 0.0D, 0.0D);
            display.setYRot(entityYaw);
            display.setXRot(0.0F);
            display.yRotO = entityYaw;
            display.xRotO = 0.0F;
            display.tickCount = customer.tickCount;
            boolean sitting = customer.isSitting();
            // 临时外观实体不在世界的 tick 链里，移动状态不会自己更新，这里手动同步：
            // “踩在地面上”的标记、移动向量和累计行走距离。车万女仆这类 GeckoLib 模型
            // 就是靠 onGround + 行走速度来判定该播走路还是待机的；不同步时 onGround 恒为 false，
            // 模型会一直停在待机（站立）动画，怎么走都不迈腿。
            display.setOnGround(!sitting);
            display.setDeltaMovement(sitting ? Vec3.ZERO : this.mirrorMovement(customer, display));
            if (display instanceof LivingEntity living) {
                living.yBodyRot = entityYaw;
                living.yBodyRotO = entityYaw;
                living.yHeadRot = entityYaw;
                living.yHeadRotO = entityYaw;
                this.applySeatPose(living, slot, sitting);
                this.mirrorWalkAnimation(customer, living, slot, sitting);
                TlmMaidCompat.logWalkState(display, !sitting && customer.walkAnimation.isMoving(),
                        living.walkAnimation.speed(partialTicks));
            }
            dispatcher.render(display, 0.0D, 0.0D, 0.0D, entityYaw, partialTicks,
                    poseStack, buffer, packedLight);
            return true;
        } catch (Throwable throwable) {
            // 某些模组实体的渲染器依赖世界/附加数据，直接渲染会抛异常：记住并回退。
            // 渲染只影响客户端外观，服务端的顾客实体和状态机不受影响。
            this.displayFailed.add(displayId);
            this.removeSlot(customer.getId());
            DiningDistrictMod.LOGGER.warn("顾客外观 {} 渲染失败（{}），已回退人形占位模型",
                    displayId, throwable.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 坐着时让临时外观实体骑上假船，站立时再下来：这样原版渲染流程会自动套用
     * HumanoidModel 的 riding 坐姿（和玩家坐船一模一样），并顺便把行走摆动清零。
     */
    private void applySeatPose(LivingEntity display, DisplaySlot slot, boolean sitting) {
        if (sitting == slot.seated || slot.seatVehicle == null) {
            return;
        }
        slot.seated = sitting;
        try {
            if (sitting) {
                display.startRiding(slot.seatVehicle, true);
            } else if (display.isPassenger()) {
                display.stopRiding();
            }
        } catch (Throwable ignored) {
            // 坐姿只是外观效果：挂载失败就保持站姿，不影响渲染本身。
        }
        // 车万女仆的坐姿看的是女仆自己的坐下标记，不是原版的骑乘标记，这里同步一下。
        TlmMaidCompat.applySittingPose(display, sitting);
    }

    /**
     * 临时外观实体的“移动向量”。车万女仆的 GeckoLib 动画会用这个算 {@code query.ground_speed}
     * 之类的变量（走路时的手臂摆动幅度就靠它）。
     *
     * <p>客户端顾客实体的 {@code deltaMovement} 一般是 0（位置是服务端同步过来的，没有本地速度），
     * 这时按当前朝向和顾客走路动画的速度补一个水平向量出来，让动画内部的速度变量也不是 0。</p>
     */
    private Vec3 mirrorMovement(RestaurantCustomerEntity customer, Entity display) {
        Vec3 move = customer.getDeltaMovement();
        if (move.horizontalDistance() >= 0.001D) {
            return move;
        }
        float walkSpeed = customer.walkAnimation.speed();
        if (walkSpeed <= 0.05F) {
            return move;
        }
        float yawRad = display.getYRot() * ((float) Math.PI / 180.0F);
        double speed = Mth.clamp(walkSpeed, 0.0F, 1.0F) * 0.1D;
        return new Vec3(-Mth.sin(yawRad) * speed, 0.0D, Mth.cos(yawRad) * speed);
    }

    /**
     * 把顾客本体的行走动画同步给这位顾客专属的临时外观实体。
     *
     * <p>外观实体不在世界的 tick 链里，它的 {@code walkAnimation} 不会自己推进。这里每个游戏 tick
     * 只拷贝顾客本体行走动画的“这一 tick 相位增量”：顾客这一 tick 只挪了很短的距离，
     * 相位增量就相应很小，绝不会出现“距离越短动画越快”；同时因为是按顾客各自的状态同步，
     * 一个顾客走路不会影响另一个站着的顾客。</p>
     *
     * <p>第二个参数（速度）要跟着“有没有在走”变化：车万女仆这类 GeckoLib 模型判定走路动画
     * 用的是 {@code limbSwingAmount > 0.05}，站着不动时如果速度不归零，就会一直摆腿；
     * 走动时则要抬到阈值以上，否则永远只播待机动画。</p>
     */
    private void mirrorWalkAnimation(RestaurantCustomerEntity customer, LivingEntity display,
                                     DisplaySlot slot, boolean sitting) {
        int tick = customer.tickCount;
        if (slot.lastAnimTick == tick) {
            return;
        }
        int gap = slot.lastAnimTick == Integer.MIN_VALUE ? 1 : tick - slot.lastAnimTick;
        slot.lastAnimTick = tick;
        // 累计行走距离的“上一 tick”值，给 molang 的插值用（query.modified_distance_moved 等）。
        display.walkDistO = display.walkDist;
        if (sitting) {
            // 坐着不走路：把外观的行走动画停在原地，避免落座后腿还在摆。
            display.walkAnimation.update(0.0F, 0.0F);
            slot.animInitialized = false;
            return;
        }
        float position = customer.walkAnimation.position();
        if (!slot.animInitialized || gap > 2) {
            // 第一次同步、或中间缺了几帧（被遮挡/刚切维度/刚生成）：只对齐基准相位，不补放动画，
            // 否则积攒的相位差会在下一帧一次性甩出来，看起来就是原地狂蹬腿。
            slot.animInitialized = true;
            slot.lastAnimPosition = position;
            display.walkAnimation.update(0.0F, 0.0F);
            return;
        }
        float delta = position - slot.lastAnimPosition;
        slot.lastAnimPosition = position;
        if (delta < 0.0F || delta > 1.0F) {
            // 相位倒退或异常跳变：最多推进一个正常步幅，不放大。
            delta = delta < 0.0F ? 0.0F : 1.0F;
        }
        if (delta <= 1.0E-5F) {
            // 站着不动：速度目标给 0，让速度真正回落到走路判定阈值以下，模型切回待机动画。
            display.walkAnimation.update(0.0F, 0.0F);
        } else {
            // 速度目标按原版“水平位移 × 4”换算，并给一个下限，
            // 保证只要在移动，行走速度就稳定高于车万女仆的 0.05 判定阈值。
            float speed = Mth.clamp(delta * 4.0F, 0.15F, 1.0F);
            display.walkAnimation.update(delta, speed);
            // 客户端顾客实体不做本地移动，它的 walkDist 一直不涨；这里由外观实体自己按相位累加，
            // 车万女仆模型里用 query.modified_distance_moved / walk_distance 的动画才有正确的步幅相位。
            display.walkDist += delta;
            display.moveDist += delta;
        }
    }

    @Nullable
    private DisplaySlot getOrCreateDisplay(Level level, RestaurantCustomerEntity customer,
                                           ResourceLocation displayId) {
        // 换存档/换维度后，旧世界里造的临时展示实体已经不能用了，清空缓存重新建。
        if (this.cachedLevel != level) {
            this.clearSlots();
            this.displayFailed.clear();
            this.cachedLevel = level;
        }
        int key = customer.getId();
        DisplaySlot existing = this.displaySlots.get(key);
        if (existing != null) {
            if (existing.displayId.equals(displayId)) {
                return existing;
            }
            // 这位顾客换了外观来源：丢掉旧实例重新建。
            this.removeSlot(key);
        }
        if (!BuiltInRegistries.ENTITY_TYPE.containsKey(displayId)) {
            // 注册表查不到这个 ID（比如服务端白名单里有、但客户端没装那个模组），别拿默认值当模型用。
            return null;
        }
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(displayId);
        if (type == null || type == EntityType.PLAYER
                || type == ModEntities.RESTAURANT_CUSTOMER.get()) {
            return null;
        }
        Entity created;
        try {
            created = type.create(level);
        } catch (Throwable throwable) {
            return null;
        }
        if (created == null) {
            return null;
        }
        // 凡家物语村民的长相是每个村民单独存一份数据、生成时随机出来的。
        // 这里临时建的展示实体没走过它的生成流程，外观数据全是默认空值，
        // 所以所有顾客会撞脸；建好后照它自己的流程随机一遍，保留村民的多样化外观。
        McaVillagerCompat.applyRandomLook(created, customer.getX(), customer.getY(), customer.getZ());
        // 车万女仆同理：临时建出来的女仆模型 ID 都是默认值，
        // 这里从女仆当前已加载的模型池里挑一个 ModelId 写进实体 NBT。
        TlmMaidCompat.applyRandomModel(created);
        Entity seatVehicle = null;
        if (created instanceof LivingEntity) {
            try {
                seatVehicle = EntityType.BOAT.create(level);
            } catch (Throwable ignored) {
                seatVehicle = null;
            }
        }
        DisplaySlot slot = new DisplaySlot(displayId, created, seatVehicle);
        this.displaySlots.put(key, slot);
        return slot;
    }

    /** 偶尔清掉已经不存在的顾客对应的临时实体，避免长时间游戏后缓存越攒越多。 */
    private void maybePruneStaleSlots(Level level) {
        if ((++this.renderCounter & 127) != 0) {
            return;
        }
        List<DisplaySlot> stale = null;
        Iterator<Map.Entry<Integer, DisplaySlot>> iterator = this.displaySlots.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, DisplaySlot> entry = iterator.next();
            if (level.getEntity(entry.getKey()) != null) {
                continue;
            }
            if (stale == null) {
                stale = new ArrayList<>();
            }
            stale.add(entry.getValue());
            iterator.remove();
        }
        if (stale == null) {
            return;
        }
        for (DisplaySlot slot : stale) {
            this.releaseSlotEntity(slot);
        }
    }

    private void removeSlot(int key) {
        DisplaySlot slot = this.displaySlots.remove(key);
        if (slot != null) {
            this.releaseSlotEntity(slot);
        }
    }

    private void releaseSlotEntity(DisplaySlot slot) {
        try {
            if (slot.entity.isPassenger()) {
                slot.entity.stopRiding();
            }
            slot.entity.discard();
        } catch (Throwable ignored) {
            // 临时实体清理失败不影响渲染。
        }
    }

    private void clearSlots() {
        List<DisplaySlot> slots = new ArrayList<>(this.displaySlots.values());
        this.displaySlots.clear();
        for (DisplaySlot slot : slots) {
            this.releaseSlotEntity(slot);
        }
    }
}
