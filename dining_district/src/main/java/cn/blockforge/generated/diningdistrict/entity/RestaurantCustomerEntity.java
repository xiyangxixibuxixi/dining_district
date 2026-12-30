package cn.blockforge.generated.diningdistrict.entity;

import cn.blockforge.generated.diningdistrict.data.CustomerState;
import cn.blockforge.generated.diningdistrict.data.OrderData;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import cn.blockforge.generated.diningdistrict.logic.CustomerManager;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 本模组专属的餐厅顾客实体（阶段 6 重构）。
 *
 * <p>设计要点：</p>
 * <ul>
 *     <li>不再把白名单里任何其他模组生物直接当顾客控制。白名单现在选的是“外观来源实体类型”，
 *     记录在 {@code displayEntityId} 里，只给客户端渲染用（渲染不出来就回退成人形占位模型），
 *     顾客的全部逻辑只跑在这个实体上。</li>
 *     <li>{@link #registerGoals()} 故意保持空实现：不注册随机游走、避水、看玩家、攻击等任何 AI，
 *     移动只能由本模组状态机通过 {@code PathNavigation} 驱动到指定等待点。</li>
 *     <li>状态、所属餐厅、收银机、等待点、订单、计时等全部写进实体自己的 NBT
 *     （{@link #addAdditionalSaveData}/{@link #readAdditionalSaveData}），不再用 PersistentData。</li>
 *     <li>{@link #mobInteract} 永远返回成功，避免被其他模组或原版交互截胡；真正的交互逻辑
 *     由 {@code PlayerInteractEvent.EntityInteract} 事件统一处理（只对本实体生效）。</li>
 * </ul>
 */
public class RestaurantCustomerEntity extends PathfinderMob {
    // 注册名，同时作为实体翻译键 entity.dining_district.restaurant_customer 的后缀
    public static final String ENTITY_NAME = "restaurant_customer";

    /** 一 tick 内水平位移超过这个值，就当作瞬移（换座位、被挪到门口），不算在走路。 */
    private static final double STEP_TELEPORT_DISTANCE = 0.6D;
    /** 和原版一样的步幅换算系数：水平位移 × 0.6 计入“走了多远”。 */
    private static final double STEP_STRIDE_SCALE = 0.6D;
    /** 累计走过 1（相当于约 1.67 格）就响一声脚步，和原版生物的脚步间隔一致。 */
    private static final double STEP_DISTANCE = 1.0D;
    /** 脚步声基础音量（原版默认是 0.15，这里调高一点，顾客走路能听得更清楚）。 */
    private static final float STEP_VOLUME = 0.35F;

    private static final String TAG_RESTAURANT = "RestaurantId";
    private static final String TAG_CASHIER = "CashierPos";
    private static final String TAG_PATH_DOOR = "PathDoorPos";
    private static final String TAG_WAIT_POINT = "WaitPoint";
    private static final String TAG_WAIT_INDEX = "WaitIndex";
    private static final String TAG_DISPLAY = "DisplayEntityId";
    private static final String TAG_STATE = "State";
    private static final String TAG_ORDER = OrderData.TAG_ORDER;
    private static final String TAG_WAIT_TICKS = "WaitTicks";
    private static final String TAG_EAT_TICKS = "EatTicks";
    private static final String TAG_SEAT = "SeatPos";
    private static final String TAG_ORDER_MULTIPLIER = "OrderMultiplier";

    /**
     * 外观来源实体类型（白名单选中的生物 ID），必须同步给客户端渲染器。
     * 以前只写在实体 NBT 里，NBT 不会发给客户端，客户端永远拿到 null，只能显示人形占位模型；
     * 现在改走 SynchedEntityData（空字符串表示没有外观来源）。
     */
    private static final EntityDataAccessor<String> DATA_DISPLAY_ENTITY =
            SynchedEntityData.defineId(RestaurantCustomerEntity.class, EntityDataSerializers.STRING);

    /**
     * 是否正坐在座位上（等待上菜 / 进食）。状态本身不发给客户端，渲染器需要这个标记
     * 才能给外观模型套用坐船姿势并把行走动画停住。
     */
    private static final EntityDataAccessor<Boolean> DATA_SITTING =
            SynchedEntityData.defineId(RestaurantCustomerEntity.class, EntityDataSerializers.BOOLEAN);

    // ---------------- 持久化数据 ----------------
    @Nullable
    private UUID restaurantId;
    @Nullable
    private BlockPos cashierPos;
    @Nullable
    private BlockPos pathDoorPos;
    @Nullable
    private BlockPos waitPointPos;
    private int waitIndex = -1;
    private CustomerState state = CustomerState.APPROACH_CASHIER;
    private OrderData order = new OrderData();
    private int waitTicks;
    private int eatTicks;
    @Nullable
    private BlockPos seatPos;
    /**
     * 特殊顾客的点单倍率：由餐厅溢出声望判定成功生成，1 表示普通顾客，3~5 表示份量是原来的几倍。
     */
    private int orderMultiplier = 1;

    // ---------------- 运行期数据（不写存档） ----------------
    private int stuckTicks;
    private int repathAttempts;
    private double lastCheckDistance = Double.MAX_VALUE;
    @Nullable
    private String lastNameKey;
    private boolean lastNameBlocked;
    /** 找不到座位时原地等了多少 tick（运行期计时，读档后重算）。 */
    private int seatWaitTicks;
    /** 离开状态已经走了多少 tick。 */
    private int leaveTicks;
    @Nullable
    private BlockPos leaveDoorPos;
    /** 等待倒计时是不是已经提示过“只剩 1 分钟”（粒子 + 声音），不写存档。 */
    private boolean countdownWarned;
    /** 受伤扣声望的冷却（20 tick = 1 秒），防止着火之类连续刷扣声望。 */
    private int hurtPenaltyCooldown;
    /** 走路累计的“步幅进度”，够一步就响一声脚步（不写存档）。 */
    private double stepProgress;

    public RestaurantCustomerEntity(EntityType<? extends RestaurantCustomerEntity> entityType, Level level) {
        super(entityType, level);
        // 顾客不能被自然刷掉，否则排到一半就消失了。
        this.setPersistenceRequired();
        this.setCustomNameVisible(true);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_DISPLAY_ENTITY, "");
        this.entityData.define(DATA_SITTING, false);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.25D)
                .add(Attributes.FOLLOW_RANGE, 32.0D);
    }

    /**
     * 刻意不注册任何 AI 目标。
     * 顾客不会随机游走、不会主动看玩家/躲避、也不会自己找路，移动完全由服务端状态机控制。
     */
    @Override
    protected void registerGoals() {
        // 空实现：见类注释。
    }

    /** 右键只返回成功，不让其他模组或原版交互抢走；真实逻辑在事件里统一处理。 */
    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    /**
     * 顾客在店里被打了/被烧了：每次受击给所在餐厅扣一点声望（见
     * {@link CustomerManager#onCustomerHurt}）。加个 1 秒冷却，免得着火之类
     * 连续伤害把声望一下扣光。
     */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean damaged = super.hurt(source, amount);
        if (damaged && !this.level().isClientSide && this.hurtPenaltyCooldown <= 0) {
            this.hurtPenaltyCooldown = 20;
            CustomerManager.onCustomerHurt(this);
        }
        return damaged;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.hurtPenaltyCooldown > 0) {
            this.hurtPenaltyCooldown--;
        }
        // 脚步声只在服务端判定，再由服务端广播给附近玩家，所有客户端听到的是同一套。
        if (!this.level().isClientSide) {
            this.tickFootsteps();
        }
    }

    /**
     * 顾客走路的脚步声：按这一 tick 实际走过的水平距离累计，每走约 1.67 格响一声脚下方块的脚步声。
     * 坐着、原地不动、以及被挪到座位/门口这种瞬间位移都不响。
     */
    private void tickFootsteps() {
        if (this.isSitting()) {
            this.stepProgress = 0.0D;
            return;
        }
        double dx = this.getX() - this.xo;
        double dz = this.getZ() - this.zo;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal > STEP_TELEPORT_DISTANCE) {
            // 被挪到座位/门口之类的瞬间位移：不响脚步，也不把这段距离算进步幅。
            this.stepProgress = 0.0D;
            return;
        }
        if (horizontal <= 1.0E-4D) {
            return;
        }
        this.stepProgress += horizontal * STEP_STRIDE_SCALE;
        if (this.stepProgress < STEP_DISTANCE) {
            return;
        }
        this.stepProgress -= STEP_DISTANCE;
        this.playFootstepSound();
    }

    /** 播放脚下方块的脚步声，音量比原版默认稍微大一点，但保留不同方块各自的脚步音色。 */
    private void playFootstepSound() {
        Level level = this.level();
        BlockPos onPos = this.getOnPos();
        BlockState state = level.getBlockState(onPos);
        SoundType soundType = state.getSoundType(level, onPos, this);
        float volume = Math.max(0.05F, soundType.getVolume() * STEP_VOLUME);
        level.playSound(null, this.getX(), this.getY(), this.getZ(),
                soundType.getStepSound(), this.getSoundSource(), volume, soundType.getPitch());
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        // 脚步声统一在 tickFootsteps 里按实际位移播放（音量更清楚），这里不再重复播一次，避免双声。
    }

    /**
     * 刷怪蛋刷出来的顾客：自动登记到脚下这家餐厅的名单里，没有餐厅就保持未绑定（原地不动）。
     * 这样测试时拿刷怪蛋在餐厅里点一下就能直接走“排队 → 点单 → 找座位 → 上菜”全流程。
     */
    @Nullable
    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                        MobSpawnType reason, @Nullable SpawnGroupData spawnGroupData,
                                        @Nullable CompoundTag dataTag) {
        SpawnGroupData data = super.finalizeSpawn(level, difficulty, reason, spawnGroupData, dataTag);
        if (reason == MobSpawnType.SPAWN_EGG && this.restaurantId == null) {
            bindToNearbyRestaurant(level.getLevel());
        }
        return data;
    }

    /** 把刷怪蛋刷出来的顾客登记到所在位置的餐厅，并随便挑一个白名单外观。 */
    private void bindToNearbyRestaurant(ServerLevel level) {
        if (level == null) {
            return;
        }
        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData restaurant = manager.findNearestContaining(this.blockPosition());
        if (restaurant == null) {
            return;
        }
        this.restaurantId = restaurant.getId();
        if (this.getDisplayEntityId() == null) {
            RandomSource random = level.random;
            this.setDisplayEntityId(CustomerManager.pickDisplayEntityId(
                    random, restaurant.getAllowedEntityIds()));
        }
        if (restaurant.addCustomer(this.getUUID())) {
            manager.setDirty();
        }
    }

    /**
     * 顾客之间不互相推挤。排队时前一位和后一位经常挨着站，
     * 允许互推会把已经站好位置的顾客挤离等待点中心，队列就乱了。
     */
    @Override
    public boolean isPushable() {
        return false;
    }

    // ------------------------------------------------------------------
    // NBT 读写（实体自己的存档数据，不再使用 PersistentData）
    // ------------------------------------------------------------------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (this.restaurantId != null) {
            tag.putUUID(TAG_RESTAURANT, this.restaurantId);
        }
        putPos(tag, TAG_CASHIER, this.cashierPos);
        putPos(tag, TAG_PATH_DOOR, this.pathDoorPos);
        putPos(tag, TAG_WAIT_POINT, this.waitPointPos);
        tag.putInt(TAG_WAIT_INDEX, this.waitIndex);
        ResourceLocation displayId = this.getDisplayEntityId();
        if (displayId != null) {
            tag.putString(TAG_DISPLAY, displayId.toString());
        }
        tag.putString(TAG_STATE, this.state.name());
        tag.put(TAG_ORDER, this.order.saveList());
        tag.putInt(TAG_WAIT_TICKS, this.waitTicks);
        tag.putInt(TAG_EAT_TICKS, this.eatTicks);
        putPos(tag, TAG_SEAT, this.seatPos);
        tag.putInt(TAG_ORDER_MULTIPLIER, this.orderMultiplier);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.restaurantId = tag.hasUUID(TAG_RESTAURANT) ? tag.getUUID(TAG_RESTAURANT) : null;
        this.cashierPos = getPos(tag, TAG_CASHIER);
        this.pathDoorPos = getPos(tag, TAG_PATH_DOOR);
        this.waitPointPos = getPos(tag, TAG_WAIT_POINT);
        this.waitIndex = tag.getInt(TAG_WAIT_INDEX);
        this.setDisplayEntityId(tag.contains(TAG_DISPLAY, Tag.TAG_STRING)
                ? ResourceLocation.tryParse(tag.getString(TAG_DISPLAY)) : null);
        this.state = CustomerState.byName(tag.getString(TAG_STATE), CustomerState.APPROACH_CASHIER);
        this.syncSittingFlag();
        this.order = new OrderData(OrderData.loadList(tag));
        this.waitTicks = Math.max(0, tag.getInt(TAG_WAIT_TICKS));
        this.eatTicks = Math.max(0, tag.getInt(TAG_EAT_TICKS));
        this.seatPos = getPos(tag, TAG_SEAT);
        this.orderMultiplier = Math.max(1, tag.getInt(TAG_ORDER_MULTIPLIER));
        this.seatWaitTicks = 0;
        this.leaveTicks = 0;
        this.leaveDoorPos = null;
        this.lastNameKey = null;
        this.setCustomNameVisible(true);
        this.applyName(this.state, false);
    }

    // ------------------------------------------------------------------
    // 基础字段 getter / setter
    // ------------------------------------------------------------------

    @Nullable
    public UUID getRestaurantId() {
        return this.restaurantId;
    }

    public void setRestaurantId(@Nullable UUID restaurantId) {
        this.restaurantId = restaurantId;
    }

    @Nullable
    public BlockPos getCashierPos() {
        return this.cashierPos;
    }

    public void setCashierPos(@Nullable BlockPos cashierPos) {
        this.cashierPos = cashierPos == null ? null : cashierPos.immutable();
    }

    @Nullable
    public BlockPos getPathDoorPos() {
        return this.pathDoorPos;
    }

    public void setPathDoorPos(@Nullable BlockPos pathDoorPos) {
        this.pathDoorPos = pathDoorPos == null ? null : pathDoorPos.immutable();
    }

    @Nullable
    public BlockPos getWaitPointPos() {
        return this.waitPointPos;
    }

    public void setWaitPointPos(@Nullable BlockPos waitPointPos) {
        this.waitPointPos = waitPointPos == null ? null : waitPointPos.immutable();
    }

    public int getWaitIndex() {
        return this.waitIndex;
    }

    public void setWaitIndex(int waitIndex) {
        this.waitIndex = waitIndex;
    }

    /** 清空当前等待点绑定（收银机/路径变化或点单完成后用），保留收银机坐标。 */
    public void clearWaitPointAssignment() {
        this.waitPointPos = null;
        this.pathDoorPos = null;
        this.waitIndex = -1;
    }

    /** 顾客当前占用的座位方块坐标；还没找到座位返回 null。 */
    @Nullable
    public BlockPos getSeatPos() {
        return this.seatPos;
    }

    public void setSeatPos(@Nullable BlockPos seatPos) {
        this.seatPos = seatPos == null ? null : seatPos.immutable();
    }

    /** 清掉座位绑定（座位被释放或离开餐厅时用）。 */
    public void clearSeat() {
        this.seatPos = null;
    }

    /** 外观来源实体类型；读写同步数据，服务端设置一次后客户端渲染器也能拿到。 */
    @Nullable
    public ResourceLocation getDisplayEntityId() {
        String raw = this.entityData.get(DATA_DISPLAY_ENTITY);
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        return ResourceLocation.tryParse(raw);
    }

    public void setDisplayEntityId(@Nullable ResourceLocation displayEntityId) {
        this.entityData.set(DATA_DISPLAY_ENTITY, displayEntityId == null ? "" : displayEntityId.toString());
    }

    public CustomerState getState() {
        return this.state;
    }

    public void setState(@Nullable CustomerState state) {
        this.state = state == null ? CustomerState.APPROACH_CASHIER : state;
        this.syncSittingFlag();
    }

    /** 同时更新状态和头顶提示文字。 */
    public void setStateAndName(@Nullable CustomerState newState, boolean blocked) {
        if (newState != null) {
            this.state = newState;
        }
        this.syncSittingFlag();
        this.applyName(this.state, blocked);
    }

    /** 顾客是不是正坐在座位上（等待上菜 / 进食）——渲染器据此切换坐姿。 */
    public boolean isSitting() {
        return this.entityData.get(DATA_SITTING);
    }

    /** 把当前状态换算成同步给客户端的“是否坐着”标记。 */
    private void syncSittingFlag() {
        boolean sitting = this.state == CustomerState.WAIT_FOOD || this.state == CustomerState.EATING;
        if (this.entityData.get(DATA_SITTING) != sitting) {
            this.entityData.set(DATA_SITTING, sitting);
        }
    }

    public OrderData getOrder() {
        return this.order;
    }

    public void setOrder(OrderData order) {
        this.order = order == null ? new OrderData() : order;
    }

    /** 点单份量倍数：普通顾客是 1，特殊顾客是 3~5。 */
    public int getOrderMultiplier() {
        return Math.max(1, this.orderMultiplier);
    }

    public void setOrderMultiplier(int orderMultiplier) {
        this.orderMultiplier = Math.max(1, orderMultiplier);
    }

    /** 是不是特殊顾客（点单份量被放大过的顾客）。 */
    public boolean isSpecialCustomer() {
        return this.orderMultiplier > 1;
    }

    public int getWaitTicks() {
        return this.waitTicks;
    }

    public void setWaitTicks(int waitTicks) {
        this.waitTicks = Math.max(0, waitTicks);
    }

    public int getEatTicks() {
        return this.eatTicks;
    }

    public void setEatTicks(int eatTicks) {
        this.eatTicks = Math.max(0, eatTicks);
    }

    // ---------------- 倒计时“只剩 1 分钟”提示 ----------------

    /** 是否已经提示过“只剩 1 分钟”（粒子 + 村民拒绝音效）。 */
    public boolean isCountdownWarned() {
        return this.countdownWarned;
    }

    public void setCountdownWarned(boolean warned) {
        this.countdownWarned = warned;
    }

    // ------------------------------------------------------------------
    // 运行期卡住检测数据
    // ------------------------------------------------------------------

    public int getStuckTicks() {
        return this.stuckTicks;
    }

    public void incrementStuckTicks() {
        this.stuckTicks++;
    }

    public void resetStuckTicks() {
        this.stuckTicks = 0;
    }

    public int getRepathAttempts() {
        return this.repathAttempts;
    }

    public void incrementRepathAttempts() {
        this.repathAttempts++;
    }

    public void resetRepathAttempts() {
        this.repathAttempts = 0;
    }

    public void resetStuck() {
        this.stuckTicks = 0;
        this.repathAttempts = 0;
        this.lastCheckDistance = Double.MAX_VALUE;
    }

    public double getLastCheckDistance() {
        return this.lastCheckDistance;
    }

    public void setLastCheckDistance(double distanceSqr) {
        this.lastCheckDistance = distanceSqr;
    }

    // ---------------- 找座位等待计时 ----------------

    public int getSeatWaitTicks() {
        return this.seatWaitTicks;
    }

    public void incrementSeatWaitTicks() {
        this.seatWaitTicks++;
    }

    public void resetSeatWait() {
        this.seatWaitTicks = 0;
    }

    // ---------------- 离开状态（走向门口） ----------------

    public int getLeaveTicks() {
        return this.leaveTicks;
    }

    public void incrementLeaveTicks() {
        this.leaveTicks++;
    }

    public void resetLeave() {
        this.leaveTicks = 0;
        this.leaveDoorPos = null;
    }

    @Nullable
    public BlockPos getLeaveDoorPos() {
        return this.leaveDoorPos;
    }

    public void setLeaveDoorPos(@Nullable BlockPos leaveDoorPos) {
        this.leaveDoorPos = leaveDoorPos == null ? null : leaveDoorPos.immutable();
    }

    // ------------------------------------------------------------------
    // 头顶提示文字
    // ------------------------------------------------------------------

    /** 按顾客状态刷新头顶文字；blocked 用于队首因为收银机阻塞暂时不能点单的情况。 */
    public void applyName(CustomerState state, boolean blocked) {
        CustomerState shown = state == null ? this.state : state;
        String key = keyFor(shown, blocked);
        // 排队阶段就开始跑的等待倒计时：这里把剩余秒数一起显示到头顶，玩家一眼能看到时间在走。
        boolean countdown = countsDown(shown) && this.waitTicks > 0;
        int seconds = countdown ? Math.max(0, (this.waitTicks + 19) / 20) : 0;
        int multiplier = this.getOrderMultiplier();
        String cacheKey = (countdown ? key + "#" + blocked + "#" + seconds : key)
                + "#m" + multiplier;
        if (cacheKey.equals(this.lastNameKey) && blocked == this.lastNameBlocked
                && this.getCustomName() != null) {
            return;
        }
        this.lastNameKey = cacheKey;
        this.lastNameBlocked = blocked;
        Component text = Component.translatable(key);
        if (countdown) {
            text = text.copy().append(Component.translatable(
                    "entity.dining_district.customer.countdown", seconds));
        }
        this.setCustomName(decorateName(text));
        this.setCustomNameVisible(true);
    }

    /** 特殊顾客在名字前加一个“★大客户（N倍）”标记，普通顾客原样返回。 */
    private Component decorateName(Component text) {
        if (!this.isSpecialCustomer()) {
            return text;
        }
        return Component.translatable(
                "entity.dining_district.customer.special_prefix", this.getOrderMultiplier())
                .append(text);
    }

    /** 这几个状态都在走同一份等待倒计时（等上菜/进食有自己的数字显示）。 */
    private static boolean countsDown(CustomerState state) {
        return state == CustomerState.APPROACH_CASHIER || state == CustomerState.QUEUE
                || state == CustomerState.ORDERING || state == CustomerState.FIND_SEAT;
    }

    /**
     * 带数字的头顶文字：等待上菜显示“还剩几份 · 几秒”，进食显示“还剩几秒”。
     * 数字没变化时不会重复发包刷新。
     */
    public void applyTimedName(CustomerState state, int firstNumber, int secondNumber) {
        if (state != this.state) {
            // 状态已经变了（不在等待上菜/进食），绝不把倒计时数字显示到头顶。
            return;
        }
        boolean eating = state == CustomerState.EATING;
        String key = eating
                ? "entity.dining_district.customer.eating_detail"
                : "entity.dining_district.customer.waiting_food_detail";
        String cacheKey = key + "#" + firstNumber + "#" + secondNumber
                + "#m" + this.getOrderMultiplier();
        if (cacheKey.equals(this.lastNameKey) && this.getCustomName() != null) {
            return;
        }
        this.lastNameKey = cacheKey;
        this.lastNameBlocked = false;
        this.setCustomName(this.decorateName(eating
                ? Component.translatable(key, secondNumber)
                : Component.translatable(key, firstNumber, secondNumber)));
        this.setCustomNameVisible(true);
    }

    private static String keyFor(CustomerState state, boolean blocked) {
        return switch (state) {
            case APPROACH_CASHIER -> "entity.dining_district.customer.approaching";
            case QUEUE -> blocked
                    ? "entity.dining_district.customer.blocked"
                    : "entity.dining_district.customer.queuing";
            case ORDERING -> "entity.dining_district.customer.ordering";
            case FIND_SEAT -> blocked
                    ? "entity.dining_district.customer.no_seat"
                    : "entity.dining_district.customer.finding_seat";
            case WAIT_FOOD -> "entity.dining_district.customer.waiting_food";
            case EATING -> "entity.dining_district.customer.eating";
            case LEAVING_HAPPY -> "entity.dining_district.customer.leaving_happy";
            case LEAVING_ANGRY -> "entity.dining_district.customer.leaving_angry";
        };
    }

    // ------------------------------------------------------------------
    // NBT 小工具
    // ------------------------------------------------------------------

    private static void putPos(CompoundTag tag, String key, @Nullable BlockPos pos) {
        if (pos == null) {
            tag.remove(key);
        } else {
            tag.putIntArray(key, new int[]{pos.getX(), pos.getY(), pos.getZ()});
        }
    }

    @Nullable
    private static BlockPos getPos(CompoundTag tag, String key) {
        int[] arr = tag.getIntArray(key);
        return arr.length == 3 ? new BlockPos(arr[0], arr[1], arr[2]) : null;
    }
}
