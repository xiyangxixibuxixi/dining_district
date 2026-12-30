package cn.blockforge.generated.diningdistrict.client.render;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 凡家物语（Minecraft Comes Alive）村民外观兼容。
 *
 * <p>凡家物语的村民长相不是写死的，而是每个村民各存一份“基因 + 皮肤/服装/发型/染料”数据，
 * 由代码在生成时随机出来再画成贴图。我们的顾客只在客户端新建一个临时外观实体来套模型，
 * 这个临时实体从没走过凡家物语的生成流程，所有外观数据都是默认空值，所以所有顾客都长一个样。</p>
 *
 * <p>这里在临时外观实体建好后，直接把外观数据写进去：先定性别与“成年”，再随机基因
 * （决定肤色、发色、瞳色），然后直接挑并写入皮肤贴图、服装贴图、发型。凡家物语自己的
 * 随机流程（{@code initializeSkin}）依赖服务端资源表、失败时容易什么都不设，这里只把它当
 * 备选；每项都有“客户端内置外观目录 → 内置标识符列表”两级兜底，保证一定有皮肤、衣服、头发。</p>
 *
 * <h2>包名（重点）</h2>
 * <p>凡家物语 Forge 版的包根在不同版本里变过好几次，实测过的三种：</p>
 * <ul>
 *     <li>7.6.x（如 7.6.28）：{@code forge.net.mca} —— jar 里是
 *     {@code forge/net/mca/entity/VillagerLike.class}，还是 <b>net.mca</b> 那套老名字；</li>
 *     <li>7.7.x：{@code forge.net.conczin.mca} —— 作者把包改名成 conczin，
 *     Forge 模块被挪到 {@code forge.net.conczin.mca}（{@code net/conczin/mca/...} 只剩 Fabric 那份）；</li>
 *     <li>更老的版本还有直接用 {@code net.mca} 的。</li>
 * </ul>
 * <p>所以这里不再写死包名：先用临时外观实体的实际类名反推包根（类名里
 * {@code .entity.} 前面那一段就是包根），推不出来再依次试 {@link #CANDIDATE_ROOTS}
 * 里的候选根；每个候选类加载成功/失败都会打日志。</p>
 *
 * <p>整个兼容全部走反射，没有把凡家物语写成硬依赖：没装凡家物语（或它换了包名/方法）时这里
 * 安静跳过，顾客照常渲染，不会影响游戏。日志全部带前缀 {@code McaVillagerCompat}，方便 grep。</p>
 */
@OnlyIn(Dist.CLIENT)
final class McaVillagerCompat {
    /** 日志前缀：latest.log 里 grep "McaVillagerCompat" 就能看到这套兼容的全部诊断。 */
    private static final String TAG = "McaVillagerCompat";

    /**
     * 凡家物语包根候选（按“较新的排前面”的顺序试）：
     * 7.7.x Forge = forge.net.conczin.mca、7.6.x Forge = forge.net.mca、更老的 = net.mca。
     */
    private static final String[] CANDIDATE_ROOTS = {
            "forge.net.conczin.mca", "net.conczin.mca", "fabric.net.conczin.mca",
            "forge.net.mca", "net.mca", "fabric.net.mca"
    };
    /** 凡家物语实体类都放在这个包下；类名里它前面那一段就是包根。 */
    private static final String ENTITY_PACKAGE = ".entity.";

    private static final String C_VILLAGER_LIKE = ".entity.VillagerLike";
    private static final String C_GENETICS = ".entity.ai.Genetics";
    private static final String C_TRAITS = ".entity.ai.Traits";
    private static final String C_GENDER = ".entity.ai.relationship.Gender";
    private static final String C_AGE_STATE = ".entity.ai.relationship.AgeState";
    private static final String C_HAIR_STYLE = ".resources.data.skin.HairStyle";
    private static final String C_SKIN_CATALOG = ".client.resources.ClientSkinCatalog";

    /** 兜底外观：凡家物语 7.x 自带资源，确保客户端目录没加载时也能穿得像样。 */
    private static final String[] FALLBACK_MALE_SKINS = {
            "mca:skins/skin/male/0.png", "mca:skins/skin/male/1.png", "mca:skins/skin/male/2.png",
            "mca:skins/skin/male/3.png", "mca:skins/skin/male/4.png"
    };
    private static final String[] FALLBACK_FEMALE_SKINS = {
            "mca:skins/skin/female/0.png", "mca:skins/skin/female/1.png", "mca:skins/skin/female/2.png",
            "mca:skins/skin/female/3.png", "mca:skins/skin/female/4.png"
    };
    private static final String[] FALLBACK_MALE_CLOTHES = {
            "mca:skins/clothing/normal/male/none/0.png", "mca:skins/clothing/normal/male/none/1.png",
            "mca:skins/clothing/normal/male/none/2.png", "mca:skins/clothing/normal/male/none/3.png",
            "mca:skins/clothing/normal/male/none/4.png"
    };
    private static final String[] FALLBACK_FEMALE_CLOTHES = {
            "mca:skins/clothing/normal/female/none/0.png", "mca:skins/clothing/normal/female/none/1.png",
            "mca:skins/clothing/normal/female/none/2.png", "mca:skins/clothing/normal/female/none/3.png",
            "mca:skins/clothing/normal/female/none/4.png"
    };
    private static final String[] FALLBACK_MALE_HAIR = {
            "mca:skins/hair/male/0.png", "mca:skins/hair/male/1.png", "mca:skins/hair/male/2.png",
            "mca:skins/hair/male/3.png", "mca:skins/hair/male/4.png", "mca:skins/hair/male/5.png"
    };
    private static final String[] FALLBACK_FEMALE_HAIR = {
            "mca:skins/hair/female/0.png", "mca:skins/hair/female/1.png", "mca:skins/hair/female/2.png",
            "mca:skins/hair/female/3.png", "mca:skins/hair/female/4.png", "mca:skins/hair/female/5.png"
    };

    private static boolean resolved;
    private static boolean available;
    @Nullable
    private static String resolvedRoot;
    @Nullable
    private static Class<?> villagerLikeClass;
    @Nullable
    private static Class<?> geneticsClass;
    @Nullable
    private static Class<?> traitsClass;
    @Nullable
    private static Class<?> hairStyleClass;
    @Nullable
    private static Class<?> genderClass;
    @Nullable
    private static Class<?> ageStateClass;
    @Nullable
    private static Class<?> skinCatalogClass;
    @Nullable
    private static Method setHairStyleMethod;
    private static boolean warnedFailure;
    private static boolean loggedSuccess;
    /** 已经打过“入口诊断日志”的外观实体类名，避免每帧刷屏。 */
    private static final Set<String> loggedEntryClasses = new HashSet<>();
    /** 已经打过“不是凡家物语村民”日志的类名。 */
    private static final Set<String> loggedMismatchClasses = new HashSet<>();
    /** 已经打过“外观目录不可用”日志的标记。 */
    private static boolean loggedCatalogMissing;

    private McaVillagerCompat() {
    }

    /**
     * 给临时外观实体随机一套凡家物语村民外观。
     *
     * @param display  客户端临时外观实体（创建后、正式渲染前调用）
     * @param x/y/z    顾客所在坐标，随机肤色会参考当地温度，所以先把临时实体挪过去
     */
    static void applyRandomLook(Entity display, double x, double y, double z) {
        try {
            if (display == null) {
                return;
            }
            resolveFor(display);
            boolean villagerLike = isVillagerLike(display);
            logEntry(display, villagerLike);
            if (!villagerLike) {
                // 不是凡家物语村民（或者凡家物语的类一个都没加载到）：保持原样，不影响渲染。
                return;
            }
            // 基因随机化会读取实体所在的生物群系，先把临时实体放到顾客位置上。
            display.setPos(x, y, z);

            // 顺序有讲究：先定性别和成年，再随机基因和衣着，否则衣着池会按未成年/未定性别来挑。
            String gender = resolveGender(display);
            setAdult(display);
            randomizeGenetics(display);

            // 直接写入最终外观字段。每一类都自己挑、自己写，不依赖凡家物语的生成流程是否跑通。
            String skin = pickSkin(gender, display);
            if (skin != null) {
                setString(display, "setSkin", skin);
            }
            String clothes = pickClothes(gender, display);
            if (clothes != null) {
                setString(display, "setClothes", clothes);
            }
            if (!applyHair(display, gender)) {
                // 头发实在设不上时保持默认（光头），但不影响皮肤和衣服已经设置好。
            }

            // 凡家物语村民自带“村民名字”，我们的顾客要显示自己的头顶提示，避免顶两个名字。
            if (display instanceof LivingEntity living) {
                living.setCustomName(null);
                living.setCustomNameVisible(false);
            }

            if (!loggedSuccess) {
                loggedSuccess = true;
                DiningDistrictMod.LOGGER.info(
                        "{}: 凡家物语顾客外观兼容已生效（包根={}）：性别={} 皮肤={} 衣服={} 发型={}",
                        TAG, resolvedRoot, gender, safeString(display, "getSkin"),
                        safeString(display, "getClothes"), resolveHairId(display));
            }
        } catch (Throwable throwable) {
            if (!warnedFailure) {
                warnedFailure = true;
                DiningDistrictMod.LOGGER.warn("{}: 凡家物语村民外观兼容失败（{}），顾客将保持基础外观：{}",
                        TAG, throwable.getClass().getSimpleName(), String.valueOf(throwable.getMessage()));
            }
        }
    }

    /** 外观是不是已经设置上了（皮肤、衣服、头发都非空）。渲染器用它决定要不要重试一次。 */
    static boolean hasLook(Entity display) {
        if (display == null) {
            return true;
        }
        resolveFor(display);
        if (!isVillagerLike(display)) {
            return true;
        }
        if (isBlank(safeString(display, "getSkin"))) {
            return false;
        }
        if (isBlank(safeString(display, "getClothes"))) {
            return false;
        }
        return !isBlank(resolveHairId(display));
    }

    // ------------------------------------------------------------------
    // 包根解析 + 诊断日志
    // ------------------------------------------------------------------

    /** 入口诊断：这一条能直接回答“到底有没有调用到 / 卡在哪一步”。每个实体类只打一次。 */
    private static void logEntry(Entity display, boolean villagerLike) {
        String className = display.getClass().getName();
        if (!loggedEntryClasses.add(className)) {
            return;
        }
        ResourceLocation typeId;
        try {
            typeId = BuiltInRegistries.ENTITY_TYPE.getKey(display.getType());
        } catch (Throwable throwable) {
            typeId = null;
        }
        DiningDistrictMod.LOGGER.info(
                "{}: applyRandomLook 入口：类名={} 实体类型={} 包根={} villagerLikeClass={} isVillagerLike={}",
                TAG, className, typeId, resolvedRoot,
                villagerLikeClass == null ? "null" : villagerLikeClass.getName(), villagerLike);
    }

    /**
     * 从实体类名反推凡家物语的包根，例如
     * {@code forge.net.mca.entity.VillagerEntityMCA → forge.net.mca}、
     * {@code forge.net.conczin.mca.entity.VillagerEntityMCA → forge.net.conczin.mca}。
     */
    @Nullable
    private static String rootOf(Entity display) {
        String className = display.getClass().getName();
        int index = className.indexOf(ENTITY_PACKAGE);
        if (index <= 0) {
            return null;
        }
        return className.substring(0, index);
    }

    /** 已经解析过同一个包根就直接复用；换了包根（或首次解析）才重新加载一遍类。 */
    private static void resolveFor(Entity display) {
        String root = rootOf(display);
        if (root == null) {
            if (resolved) {
                return;
            }
            root = probeRoot();
        }
        if (resolved && root.equals(resolvedRoot)) {
            return;
        }
        loadRoot(root);
    }

    /** 从实体类名认不出包根时，依次试候选根，谁能加载到 VillagerLike 就用谁。 */
    private static String probeRoot() {
        ClassLoader loader = McaVillagerCompat.class.getClassLoader();
        for (String candidate : CANDIDATE_ROOTS) {
            if (findClass(candidate + C_VILLAGER_LIKE, loader) != null) {
                return candidate;
            }
        }
        return CANDIDATE_ROOTS[0];
    }

    /** 按给定包根加载全部需要的类，并把每个类的加载结果打到日志里。 */
    private static void loadRoot(String root) {
        resolved = true;
        resolvedRoot = root;
        // 没装凡家物语也没关系：isVillagerLike 会判断实体是不是凡家物语村民。
        available = true;
        ClassLoader loader = McaVillagerCompat.class.getClassLoader();
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();

        villagerLikeClass = loadLogged(root + C_VILLAGER_LIKE, loader, contextLoader);
        geneticsClass = loadLogged(root + C_GENETICS, loader, null);
        traitsClass = loadLogged(root + C_TRAITS, loader, null);
        genderClass = loadLogged(root + C_GENDER, loader, null);
        ageStateClass = loadLogged(root + C_AGE_STATE, loader, null);
        hairStyleClass = loadLogged(root + C_HAIR_STYLE, loader, null);
        skinCatalogClass = loadLogged(root + C_SKIN_CATALOG, loader, null);

        setHairStyleMethod = null;
        if (hairStyleClass != null && villagerLikeClass != null) {
            try {
                setHairStyleMethod = villagerLikeClass.getMethod("setHairStyle", hairStyleClass);
            } catch (Throwable ignored) {
                setHairStyleMethod = null;
            }
        }
        DiningDistrictMod.LOGGER.info(
                "{}: 包根解析完成 root={} VillagerLike={} Genetics={} Traits={} Gender={} AgeState={} HairStyle={} ClientSkinCatalog={} setHairStyle={}",
                TAG, root,
                ok(villagerLikeClass), ok(geneticsClass), ok(traitsClass), ok(genderClass),
                ok(ageStateClass), ok(hairStyleClass), ok(skinCatalogClass),
                setHairStyleMethod == null ? "失败" : "成功");
        if (villagerLikeClass == null) {
            DiningDistrictMod.LOGGER.warn(
                    "{}: 在包根 {} 下没找到 VillagerLike，凡家物语兼容不会生效（包名可能又换了，看上面几行哪个类加载失败）",
                    TAG, root);
        }
    }

    private static String ok(@Nullable Class<?> type) {
        return type == null ? "失败" : "成功";
    }

    /** 单个类的加载 + 诊断日志（成功/失败都打印目标类名）。 */
    @Nullable
    private static Class<?> loadLogged(String name, ClassLoader loader, @Nullable ClassLoader fallbackLoader) {
        Class<?> found = findClass(name, loader);
        if (found == null && fallbackLoader != null) {
            found = findClass(name, fallbackLoader);
        }
        if (found == null) {
            DiningDistrictMod.LOGGER.info("{}: Class.forName 失败 {}", TAG, name);
        } else {
            DiningDistrictMod.LOGGER.info("{}: Class.forName 成功 {}", TAG, name);
        }
        return found;
    }

    @Nullable
    private static Class<?> findClass(String name, ClassLoader loader) {
        try {
            return Class.forName(name, false, loader);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 当前实体是不是凡家物语的村民（接口类加载成功就按接口判断，失败则按包名判断）。 */
    private static boolean isVillagerLike(Entity display) {
        String className = display.getClass().getName();
        if (villagerLikeClass != null) {
            if (villagerLikeClass.isInstance(display)) {
                return true;
            }
            if (loggedMismatchClasses.add(className)) {
                DiningDistrictMod.LOGGER.info(
                        "{}: isVillagerLike=false 分支=接口判断 villagerLikeClass={} className={}（实体不是 VillagerLike 的实现类）",
                        TAG, villagerLikeClass.getName(), className);
            }
            return false;
        }
        // 接口类没加载到：退回按包名 + 有没有 getGenetics 判断。
        boolean fromMca = rootOf(display) != null
                && className.contains(ENTITY_PACKAGE)
                && invokeNoArgs(display, "getGenetics") != null;
        if (!fromMca && loggedMismatchClasses.add(className)) {
            DiningDistrictMod.LOGGER.info(
                    "{}: isVillagerLike=false 分支=包名判断 villagerLikeClass=null className={}（不是凡家物语实体）",
                    TAG, className);
        }
        return fromMca;
    }

    /** 临时外观实体的性别：按实体类型（male_villager / female_villager）定死，未定就补上。 */
    private static String resolveGender(Entity display) {
        boolean female = false;
        ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(display.getType());
        if (typeId != null) {
            female = typeId.getPath().contains("female");
        }
        String wanted = female ? "FEMALE" : "MALE";
        try {
            Object genetics = invokeNoArgs(display, "getGenetics");
            if (genetics != null && genderClass != null && geneticsClass != null) {
                Object current = invokeNoArgs(genetics, "getGender");
                boolean unset = current == null || "UNASSIGNED".equals(((Enum<?>) current).name());
                if (unset) {
                    Object gender = enumConstant(genderClass, wanted);
                    Method setGender = geneticsClass.getMethod("setGender", genderClass);
                    setGender.invoke(genetics, gender);
                }
            }
        } catch (Throwable ignored) {
            // 性别读不出来就按实体类型推出来的算，下面挑外观照样用得到。
        }
        return female ? "female" : "male";
    }

    /** 全部年龄都按成年村民显示（小孩村民的模型比例和坐姿不适合当顾客）。 */
    private static void setAdult(Entity display) {
        try {
            if (ageStateClass == null) {
                return;
            }
            Object adult = enumConstant(ageStateClass, "ADULT");
            Method setAgeState = display.getClass().getMethod("setAgeState", ageStateClass);
            setAgeState.invoke(display, adult);
        } catch (Throwable ignored) {
            // 年龄设置失败不影响渲染。
        }
    }

    /** 随机基因（肤色 / 发色 / 瞳色 / 体型）和特征（白化、异色瞳之类）。 */
    private static void randomizeGenetics(Entity display) {
        try {
            Object genetics = invokeNoArgs(display, "getGenetics");
            if (genetics != null) {
                invokeNoArgs(genetics, "randomize");
            }
        } catch (Throwable ignored) {
            // 基因随机失败不要紧，最多是这一位外观少点变化。
        }
        try {
            Object traits = invokeNoArgs(display, "getTraits");
            if (traits != null) {
                invokeNoArgs(traits, "randomize");
            }
        } catch (Throwable ignored) {
            // 特征（异色瞳、白化等）加分项，失败就跳过。
        }
    }

    // ------------------------------------------------------------------
    // 皮肤 / 衣服 / 头发：先查客户端内置目录，再退到内置标识符列表
    // ------------------------------------------------------------------

    @Nullable
    private static String pickSkin(String gender, Entity display) {
        String picked = pickFromCatalog("bodySkins", gender, null, display);
        if (picked != null) {
            return picked;
        }
        return pickFallback("female".equals(gender) ? FALLBACK_FEMALE_SKINS : FALLBACK_MALE_SKINS, display);
    }

    @Nullable
    private static String pickClothes(String gender, Entity display) {
        String picked = pickFromCatalog("clothing", gender, "normal", display);
        if (picked != null) {
            return picked;
        }
        return pickFallback("female".equals(gender) ? FALLBACK_FEMALE_CLOTHES : FALLBACK_MALE_CLOTHES, display);
    }

    private static boolean applyHair(Entity display, String gender) {
        // 1) 客户端内置外观目录里的发型对象：setHairStyle 会同时写发型 id 和分层头发贴图。
        Object style = pickHairStyle(gender, display);
        if (style != null && setHairStyle(display, style) && !isBlank(resolveHairId(display))) {
            return true;
        }
        // 2) 用内置发型标识符现造一个单层发型对象，再写进去。
        if (hairStyleClass != null && genderClass != null) {
            try {
                Object genderValue = genderObject(display, gender);
                String[] candidates = "female".equals(gender) ? FALLBACK_FEMALE_HAIR : FALLBACK_MALE_HAIR;
                String id = pickFallback(candidates, display);
                if (id != null && genderValue != null) {
                    Method singleLayer = hairStyleClass.getMethod("singleLayer", String.class,
                            genderClass, float.class);
                    Object built = singleLayer.invoke(null, id, genderValue, 1.0F);
                    if (built != null && setHairStyle(display, built) && !isBlank(resolveHairId(display))) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {
                // 落到最后只写发型 id。
            }
        }
        // 3) 最后兜底：只写发型 id（至少头发数据不为空）。
        try {
            String id = pickFallback("female".equals(gender) ? FALLBACK_FEMALE_HAIR : FALLBACK_MALE_HAIR, display);
            if (id != null) {
                setString(display, "setHairStyleId", id);
                return !isBlank(resolveHairId(display));
            }
        } catch (Throwable ignored) {
            // 头发设不上就保持光头。
        }
        return false;
    }

    @Nullable
    private static Object genderObject(Entity display, String gender) {
        try {
            Object genetics = invokeNoArgs(display, "getGenetics");
            if (genetics != null) {
                Object current = invokeNoArgs(genetics, "getGender");
                if (current != null && !"UNASSIGNED".equals(((Enum<?>) current).name())) {
                    return current;
                }
            }
        } catch (Throwable ignored) {
            // 读不到就用枚举常量。
        }
        try {
            if (genderClass != null) {
                return enumConstant(genderClass, "female".equals(gender) ? "FEMALE" : "MALE");
            }
        } catch (Throwable ignored) {
            // 没有 Gender 类就交给上层跳过这一步。
        }
        return null;
    }

    /** 客户端内置外观目录（凡家物语自己的皮肤/衣服表）；类没加载到就返回 null 走兜底列表。 */
    @Nullable
    private static Map<?, ?> catalog(String methodName) {
        if (skinCatalogClass == null) {
            if (!loggedCatalogMissing) {
                loggedCatalogMissing = true;
                DiningDistrictMod.LOGGER.info(
                        "{}: 没找到 ClientSkinCatalog（root={}），皮肤/衣服/发型改用内置标识符列表",
                        TAG, resolvedRoot);
            }
            return null;
        }
        try {
            Object result = skinCatalogClass.getMethod(methodName).invoke(null);
            return result instanceof Map<?, ?> map ? map : null;
        } catch (Throwable throwable) {
            if (!loggedCatalogMissing) {
                loggedCatalogMissing = true;
                DiningDistrictMod.LOGGER.info(
                        "{}: ClientSkinCatalog.{}() 调用失败（{}），改用内置标识符列表",
                        TAG, methodName, throwable.getClass().getSimpleName());
            }
            return null;
        }
    }

    @Nullable
    private static String pickFromCatalog(String methodName, String gender, @Nullable String variant,
                                          Entity display) {
        Map<?, ?> map = catalog(methodName);
        if (map == null || map.isEmpty()) {
            return null;
        }
        String genderSegment = "/" + gender + "/";
        List<String> candidates = new ArrayList<>();
        for (Object key : map.keySet()) {
            if (!(key instanceof String text)) {
                continue;
            }
            if (!matchesGender(text, genderSegment)) {
                continue;
            }
            if (variant != null && !text.contains("/" + variant + "/")) {
                continue;
            }
            if (text.contains("burnt") || text.contains("zombie")) {
                continue;
            }
            candidates.add(text);
        }
        if (candidates.isEmpty()) {
            return null;
        }
        return candidates.get(randomInt(display, candidates.size()));
    }

    @Nullable
    private static Object pickHairStyle(String gender, Entity display) {
        Map<?, ?> map = catalog("hairStyles");
        if (map == null || map.isEmpty()) {
            return null;
        }
        String genderSegment = "/" + gender + "/";
        List<Object> candidates = new ArrayList<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String text) || entry.getValue() == null) {
                continue;
            }
            if (!matchesGender(text, genderSegment)
                    || text.contains("burnt") || text.contains("zombie")) {
                continue;
            }
            candidates.add(entry.getValue());
        }
        if (candidates.isEmpty()) {
            return null;
        }
        return candidates.get(randomInt(display, candidates.size()));
    }

    @Nullable
    private static String pickFallback(String[] candidates, Entity display) {
        if (candidates == null || candidates.length == 0) {
            return null;
        }
        return candidates[randomInt(display, candidates.length)];
    }

    /** 资源标识形如 mca:skins/skin/male/0.png，男女各自一段，中性款谁都能用。 */
    private static boolean matchesGender(String identifier, String genderSegment) {
        return identifier.contains(genderSegment) || identifier.contains("/neutral/");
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
        return java.util.concurrent.ThreadLocalRandom.current().nextInt(bound);
    }

    /** 当前发型：优先新字段 HairStyleId，退回旧字段 Hair。 */
    @Nullable
    private static String resolveHairId(Entity display) {
        String id = safeString(display, "getHairStyleId");
        if (isBlank(id)) {
            id = safeString(display, "getHair");
        }
        return id;
    }

    @Nullable
    private static String safeString(Entity display, String methodName) {
        try {
            return invokeString(display, methodName);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    private static Object invokeNoArgs(Object target, String methodName) {
        try {
            Method method = target.getClass().getMethod(methodName);
            return method.invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    private static String invokeString(Object target, String methodName) {
        Object result = invokeNoArgs(target, methodName);
        return result instanceof String text ? text : null;
    }

    private static void setString(Entity display, String methodName, String value) {
        try {
            Method method = display.getClass().getMethod(methodName, String.class);
            method.invoke(display, value);
        } catch (Throwable ignored) {
            // 单个字段写入失败不影响其它字段。
        }
    }

    private static boolean setHairStyle(Entity display, Object style) {
        if (style == null) {
            return false;
        }
        try {
            Method method = setHairStyleMethod;
            if (method == null) {
                if (hairStyleClass == null) {
                    return false;
                }
                method = display.getClass().getMethod("setHairStyle", hairStyleClass);
                setHairStyleMethod = method;
            }
            method.invoke(display, style);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumConstant(Class<?> enumClass, String name) {
        return Enum.valueOf((Class<Enum>) enumClass, name);
    }

    private static boolean isBlank(@Nullable String text) {
        return text == null || text.isBlank();
    }
}
