package cn.blockforge.generated.diningdistrict.client.render;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 车万女仆（Touhou Little Maid，简称 TLM）外观兼容。
 *
 * <p>和白名单里选凡家物语村民一样，白名单里勾选车万女仆的女仆实体
 * （{@code touhou_little_maid:maid}）后，顾客会用客户端临时建出来的女仆实体来渲染。
 * 但这样建出来的女仆没走过车万女仆自己的生成流程，模型 ID 永远是默认的那一个，
 * 所有顾客都会撞脸。</p>
 *
 * <p>这里在临时女仆实体建好后，从车万女仆<b>已经加载好的模型池</b>里随机挑一个模型 ID，
 * 按车万女仆自己的 NBT 键 {@code ModelId} 写进实体 NBT（再调用它的 {@code setModelId}
 * 兜底），这样每个顾客就是不同的女仆模型；坐着用餐时顺手把女仆的坐姿标记打开。</p>
 *
 * <p>整个兼容全部走反射，没有把车万女仆写成硬依赖：没装车万女仆（或它换了类名/方法）时
 * 安静跳过，顾客照常渲染，不影响游戏。日志全部带前缀 {@code TlmMaidCompat}，方便 grep。</p>
 */
@OnlyIn(Dist.CLIENT)
final class TlmMaidCompat {
    /** 日志前缀：latest.log 里 grep "TlmMaidCompat" 就能看到这套兼容的全部诊断。 */
    private static final String TAG = "TlmMaidCompat";

    /** 车万女仆的包根（1.20.1 Forge 版实测包名）。 */
    private static final String TLM_PACKAGE = "com.github.tartaricacid.touhoulittlemaid.";
    /** 女仆实体的注册 ID。 */
    private static final String MAID_ENTITY_ID = "touhou_little_maid:maid";
    /** 车万女仆保存模型 ID 的 NBT 键（EntityMaid.MODEL_ID_TAG）。 */
    private static final String MODEL_ID_KEY = "ModelId";
    /** 车万女仆新建女仆实体的默认模型 ID，用来判断有没有随机过。 */
    private static final String DEFAULT_MODEL_ID = "touhou_little_maid:hakurei_reimu";

    private static final String C_IMAID = TLM_PACKAGE + "api.entity.IMaid";
    private static final String C_ENTITY_MAID = TLM_PACKAGE + "entity.passive.EntityMaid";
    private static final String C_CUSTOM_PACK_LOADER = TLM_PACKAGE + "client.resource.CustomPackLoader";
    private static final String C_MAID_MODELS = TLM_PACKAGE + "client.resource.models.MaidModels";
    private static final String C_SERVER_MAID_MODELS = TLM_PACKAGE + "entity.info.models.ServerMaidModels";

    private static boolean baseResolved;
    private static boolean poolResolved;
    @Nullable
    private static Class<?> imaidClass;
    @Nullable
    private static Class<?> entityMaidClass;
    /** 模型池对象（MaidModels 实例）和它的 getModelIdSet() 方法。 */
    @Nullable
    private static Object modelsInstance;
    @Nullable
    private static Method getModelIdSetMethod;
    @Nullable
    private static String poolSource;
    private static boolean loggedPoolMissing;
    private static boolean loggedEmptyPool;
    private static boolean loggedSuccess;
    private static boolean loggedWalkState;
    private static boolean warnedFailure;
    /** 已经打过入口日志的女仆实体类名，避免每帧刷屏。 */
    private static final java.util.Set<String> loggedMaidClasses = new java.util.HashSet<>();

    private TlmMaidCompat() {
    }

    /**
     * 给临时外观实体挑一个车万女仆模型并写进实体 NBT。
     *
     * @param display 客户端临时外观实体（创建后、正式渲染前调用）
     */
    static void applyRandomModel(Entity display) {
        try {
            if (display == null) {
                return;
            }
            resolveBase();
            if (!isTlmMaid(display)) {
                return;
            }
            logEntry(display);
            List<String> ids = loadedModelIds();
            if (ids == null || ids.isEmpty()) {
                if (!loggedEmptyPool) {
                    loggedEmptyPool = true;
                    DiningDistrictMod.LOGGER.info(
                            "{}: 车万女仆模型池为空（来源={}），顾客保持默认模型 {}",
                            TAG, poolSource, DEFAULT_MODEL_ID);
                }
                return;
            }
            // 已经写过有效模型（不是默认值且在模型池里）就不覆盖，避免每次重试都换模型。
            String current = readModelId(display);
            if (current != null && !current.isBlank()
                    && !DEFAULT_MODEL_ID.equals(current) && ids.contains(current)) {
                return;
            }
            String picked = ids.get(randomInt(display, ids.size()));
            if (writeModelId(display, picked)) {
                disableChatBubble(display);
                if (!loggedSuccess) {
                    loggedSuccess = true;
                    DiningDistrictMod.LOGGER.info(
                            "{}: 车万女仆顾客模型兼容已生效（模型池来源={}，共 {} 个模型）：为 {} 写入 ModelId={}",
                            TAG, poolSource, ids.size(), display.getClass().getName(), picked);
                }
            }
        } catch (Throwable throwable) {
            if (!warnedFailure) {
                warnedFailure = true;
                DiningDistrictMod.LOGGER.warn(
                        "{}: 车万女仆模型兼容失败（{}），顾客将保持默认模型：{}",
                        TAG, throwable.getClass().getSimpleName(), String.valueOf(throwable.getMessage()));
            }
        }
    }

    /**
     * 临时外观实体的模型是不是有效的车万女仆模型；渲染器用它决定要不要重试一次
     * （模型池在资源重载前后可能还没加载好）。
     */
    static boolean hasModel(Entity display) {
        if (display == null) {
            return true;
        }
        resolveBase();
        if (!isTlmMaid(display)) {
            return true;
        }
        List<String> ids = loadedModelIds();
        if (ids == null || ids.isEmpty()) {
            // 模型池还没加载好或确实没有模型：交给默认模型显示，不反复重试。
            return true;
        }
        String current = readModelId(display);
        if (current == null || current.isBlank()) {
            return false;
        }
        // 还是默认模型、但模型池里有别的模型，说明随机还没写进去。
        if (DEFAULT_MODEL_ID.equals(current) && ids.size() > 1) {
            return false;
        }
        return ids.contains(current);
    }

    /**
     * 车万女仆的坐姿动画看的是女仆自己（TamableAnimal）的坐下标记，
     * 和原版「骑在船上」不是同一套；顾客坐下/起身时同步一下这两个标记。
     */
    static void applySittingPose(Entity display, boolean sitting) {
        if (display == null) {
            return;
        }
        resolveBase();
        if (!isTlmMaid(display)) {
            return;
        }
        try {
            if (display instanceof TamableAnimal tamable) {
                tamable.setInSittingPose(sitting);
                tamable.setOrderedToSit(sitting);
            }
        } catch (Throwable ignored) {
            // 坐姿只是外观效果：设置失败就保持站姿，不影响渲染本身。
        }
    }

    /**
     * 记录一次“行走状态已同步”的诊断日志：车万女仆的 GeckoLib 模型判定走路动画看的是
     * 实体的 {@code onGround} 和 {@code limbSwingAmount}（{@code walkAnimation.speed}）。
     * 临时外观实体不在世界的 tick 链里，这两个值要由渲染器手动补齐（见 RestaurantCustomerRenderer），
     * 这里只在第一次同步到“在地面上并且在走”时打一条日志，方便确认走路动画的条件已经满足。
     *
     * @param display         临时外观实体
     * @param movingOnGround  当前是否“站在地面上且在移动”
     * @param limbSwingAmount 外观实体当前的行走速度（walkAnimation.speed）
     */
    static void logWalkState(Entity display, boolean movingOnGround, float limbSwingAmount) {
        if (loggedWalkState || !movingOnGround) {
            return;
        }
        try {
            resolveBase();
            if (!isTlmMaid(display)) {
                return;
            }
            loggedWalkState = true;
            DiningDistrictMod.LOGGER.info(
                    "{}: 女仆行走状态已同步（onGround={} limbSwingAmount={}），走路动画条件已满足",
                    TAG, display.onGround(), String.format("%.3f", limbSwingAmount));
        } catch (Throwable ignored) {
            // 诊断日志失败不影响渲染。
        }
    }

    // ------------------------------------------------------------------
    // 包解析 + 诊断日志
    // ------------------------------------------------------------------

    private static void resolveBase() {
        if (baseResolved) {
            return;
        }
        baseResolved = true;
        imaidClass = findClass(C_IMAID);
        entityMaidClass = findClass(C_ENTITY_MAID);
        DiningDistrictMod.LOGGER.info("{}: 车万女仆类解析 IMaid={} EntityMaid={}",
                TAG, ok(imaidClass), ok(entityMaidClass));
    }

    private static void logEntry(Entity display) {
        String className = display.getClass().getName();
        if (!loggedMaidClasses.add(className)) {
            return;
        }
        ResourceLocation typeId;
        try {
            typeId = BuiltInRegistries.ENTITY_TYPE.getKey(display.getType());
        } catch (Throwable throwable) {
            typeId = null;
        }
        DiningDistrictMod.LOGGER.info(
                "{}: applyRandomModel 入口：类名={} 实体类型={} IMaid={} EntityMaid={}",
                TAG, className, typeId, ok(imaidClass), ok(entityMaidClass));
    }

    private static String ok(@Nullable Class<?> type) {
        return type == null ? "失败" : "成功";
    }

    /** 当前实体是不是车万女仆的女仆实体（接口判断优先，退回类名/注册 ID 判断）。 */
    private static boolean isTlmMaid(Entity display) {
        String className = display.getClass().getName();
        if (imaidClass != null && imaidClass.isInstance(display)) {
            return true;
        }
        if (className.startsWith(TLM_PACKAGE)
                && (className.endsWith(".entity.passive.EntityMaid")
                || (entityMaidClass != null && entityMaidClass.isInstance(display)))) {
            return true;
        }
        try {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(display.getType());
            return id != null && MAID_ENTITY_ID.equals(id.toString());
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 解析已加载模型池的入口（先 CustomPackLoader.MAID_MODELS，再 MaidModels.getInstance()，最后服务端表）。 */
    private static void resolvePool() {
        if (poolResolved) {
            return;
        }
        poolResolved = true;
        // 1) 车万女仆客户端实际加载模型用的那个对象：CustomPackLoader.MAID_MODELS
        try {
            Class<?> loaderClass = findClass(C_CUSTOM_PACK_LOADER);
            if (loaderClass != null) {
                Field field = loaderClass.getField("MAID_MODELS");
                Object models = field.get(null);
                if (bindPool(models, "CustomPackLoader.MAID_MODELS")) {
                    return;
                }
            }
        } catch (Throwable ignored) {
            // 换下一个入口。
        }
        // 2) MaidModels.getInstance()
        try {
            Class<?> modelsClass = findClass(C_MAID_MODELS);
            if (modelsClass != null) {
                Method getInstance = modelsClass.getMethod("getInstance");
                Object models = getInstance.invoke(null);
                if (bindPool(models, "MaidModels.getInstance()")) {
                    return;
                }
            }
        } catch (Throwable ignored) {
            // 换下一个入口。
        }
        // 3) 服务端模型表（客户端通常也能读到一份，作为最后兜底）。
        try {
            Class<?> serverModelsClass = findClass(C_SERVER_MAID_MODELS);
            if (serverModelsClass != null) {
                Method getInstance = serverModelsClass.getMethod("getInstance");
                Object models = getInstance.invoke(null);
                bindPool(models, "ServerMaidModels.getInstance()");
            }
        } catch (Throwable ignored) {
            // 三个入口都没拿到：下面按“模型池不可用”处理。
        }
        if (modelsInstance == null && !loggedPoolMissing) {
            loggedPoolMissing = true;
            DiningDistrictMod.LOGGER.info("{}: 没能拿到车万女仆模型池（类解析 IMaid={} EntityMaid={}）",
                    TAG, ok(imaidClass), ok(entityMaidClass));
        }
    }

    private static boolean bindPool(@Nullable Object models, String source) {
        if (models == null) {
            return false;
        }
        try {
            Method method = models.getClass().getMethod("getModelIdSet");
            if (!Collection.class.isAssignableFrom(method.getReturnType())) {
                return false;
            }
            modelsInstance = models;
            getModelIdSetMethod = method;
            poolSource = source;
            DiningDistrictMod.LOGGER.info("{}: 车万女仆模型池来源={}", TAG, source);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 读当前已加载的全部女仆模型 ID；不可用时返回 null。 */
    @Nullable
    private static List<String> loadedModelIds() {
        resolvePool();
        if (modelsInstance == null || getModelIdSetMethod == null) {
            return null;
        }
        try {
            Object result = getModelIdSetMethod.invoke(modelsInstance);
            if (!(result instanceof Collection<?> collection)) {
                return null;
            }
            List<String> ids = new ArrayList<>();
            for (Object value : collection) {
                if (value instanceof String text && !text.isBlank()) {
                    ids.add(text);
                }
            }
            return ids;
        } catch (Throwable throwable) {
            if (!loggedPoolMissing) {
                loggedPoolMissing = true;
                DiningDistrictMod.LOGGER.info("{}: 读取车万女仆模型池失败（{}）",
                        TAG, throwable.getClass().getSimpleName());
            }
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 模型 ID 的 NBT 读写
    // ------------------------------------------------------------------

    /** 读取当前模型 ID：优先 getModelId()，读不到再从实体 NBT 的 ModelId 键取。 */
    @Nullable
    private static String readModelId(Entity display) {
        try {
            Method getter = display.getClass().getMethod("getModelId");
            Object value = getter.invoke(display);
            if (value instanceof String text) {
                return text;
            }
        } catch (Throwable ignored) {
            // 方法不在就退回读 NBT。
        }
        try {
            CompoundTag tag = new CompoundTag();
            display.saveWithoutId(tag);
            if (tag.contains(MODEL_ID_KEY, Tag.TAG_STRING)) {
                return tag.getString(MODEL_ID_KEY);
            }
        } catch (Throwable ignored) {
            // 读不到就当作没有模型。
        }
        return null;
    }

    /**
     * 把模型 ID 写进实体 NBT：按车万女仆自己的 {@code ModelId} 键构造一个最小 NBT，
     * 调用 {@code Entity.load} 触发它自己的 NBT 读取流程（只会读 ModelId 这一个键）；
     * 如果这样仍没生效，再直接调用 {@code setModelId(String)} 兜底。
     */
    private static boolean writeModelId(Entity display, String modelId) {
        CompoundTag tag = new CompoundTag();
        tag.putString(MODEL_ID_KEY, modelId);
        // 1) 按“写实体 NBT”的方式：把 ModelId 塞进最小 NBT 再读进实体。
        try {
            display.load(tag);
        } catch (Throwable ignored) {
            // 走下面的 setModelId 兜底。
        }
        if (modelId.equals(readModelId(display))) {
            return true;
        }
        // 2) 最后兜底：直接调用 setModelId(String)。
        try {
            Method setter = display.getClass().getMethod("setModelId", String.class);
            setter.invoke(display, modelId);
        } catch (Throwable ignored) {
            // 两条路都走不通就返回 false。
        }
        return modelId.equals(readModelId(display));
    }

    /** 关闭临时女仆的聊天气泡，免得顾客头顶多出一层气泡。 */
    private static void disableChatBubble(Entity display) {
        try {
            Object config = display.getClass().getMethod("getConfigManager").invoke(display);
            if (config != null) {
                Method setter = config.getClass().getMethod("setChatBubbleShow", boolean.class);
                setter.invoke(config, false);
            }
        } catch (Throwable ignored) {
            // 只是顺手关掉气泡，失败不影响模型渲染。
        }
    }

    private static int randomInt(Entity display, int bound) {
        if (bound <= 1) {
            return 0;
        }
        try {
            if (display.level() != null) {
                return display.level().getRandom().nextInt(bound);
            }
        } catch (Throwable ignored) {
            // 取不到世界随机数就退回当前线程的随机。
        }
        return ThreadLocalRandom.current().nextInt(bound);
    }

    @Nullable
    private static Class<?> findClass(String name) {
        ClassLoader own = TlmMaidCompat.class.getClassLoader();
        Class<?> found = findClass(name, own);
        if (found == null) {
            found = findClass(name, Thread.currentThread().getContextClassLoader());
        }
        return found;
    }

    @Nullable
    private static Class<?> findClass(String name, @Nullable ClassLoader loader) {
        if (loader == null) {
            return null;
        }
        try {
            return Class.forName(name, false, loader);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
