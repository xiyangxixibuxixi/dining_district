package cn.blockforge.generated.diningdistrict.data;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 餐厅全局存档（SavedData）。
 *
 * <p>每个维度各存一份（{@code ServerLevel#getDataStorage()} 按维度分开保存），
 * 文件名为 {@code dining_district_restaurants}，不做跨维度餐厅（见 PLAN.md 的保守假设）。</p>
 *
 * <p>NBT 结构：{@code { Restaurants: { "<uuid>": { ...RestaurantData... } } }}</p>
 */
public final class RestaurantManager extends SavedData {
    public static final String DATA_NAME = DiningDistrictMod.MOD_ID + "_restaurants";
    private static final Logger LOGGER = LoggerFactory.getLogger(RestaurantManager.class);

    private static final String TAG_RESTAURANTS = "Restaurants";

    private final Map<UUID, RestaurantData> restaurants = new LinkedHashMap<>();

    public RestaurantManager() {
    }

    /** 取得当前维度的餐厅存档（不存在时自动新建）。 */
    public static RestaurantManager get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                RestaurantManager::load, RestaurantManager::new, DATA_NAME);
    }

    public static RestaurantManager load(CompoundTag tag) {
        RestaurantManager manager = new RestaurantManager();
        if (tag == null || !tag.contains(TAG_RESTAURANTS, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return manager;
        }
        CompoundTag all = tag.getCompound(TAG_RESTAURANTS);
        for (String key : all.getAllKeys()) {
            RestaurantData data = RestaurantData.load(all.getCompound(key));
            if (data != null) {
                manager.restaurants.put(data.getId(), data);
            } else {
                LOGGER.warn("跳过损坏的餐厅数据：{}", key);
            }
        }
        return manager;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        CompoundTag all = new CompoundTag();
        for (Map.Entry<UUID, RestaurantData> entry : this.restaurants.entrySet()) {
            all.put(entry.getKey().toString(), entry.getValue().save());
        }
        tag.put(TAG_RESTAURANTS, all);
        return tag;
    }

    // ------------------------------------------------------------------
    // 增删查
    // ------------------------------------------------------------------

    public Collection<RestaurantData> all() {
        return this.restaurants.values();
    }

    public int size() {
        return this.restaurants.size();
    }

    @Nullable
    public RestaurantData get(UUID id) {
        return id == null ? null : this.restaurants.get(id);
    }

    /** 添加或覆盖一家餐厅并标记存档待保存。 */
    public boolean add(RestaurantData data) {
        if (data == null || data.getId() == null) {
            return false;
        }
        this.restaurants.put(data.getId(), data);
        this.setDirty();
        return true;
    }

    /** 删除一家餐厅；返回是否真的删除了。 */
    public boolean remove(UUID id) {
        if (id == null) {
            return false;
        }
        boolean removed = this.restaurants.remove(id) != null;
        if (removed) {
            this.setDirty();
        }
        return removed;
    }

    /**
     * 找出经营范围包含该坐标、且 AABB 距离最近的餐厅。
     * 收银机自动绑定、菜单同步、右键门绑定白名单都会用到。
     */
    @Nullable
    public RestaurantData findNearestContaining(BlockPos pos) {
        if (pos == null) {
            return null;
        }
        RestaurantData best = null;
        double bestDist = Double.MAX_VALUE;
        for (RestaurantData data : this.restaurants.values()) {
            if (!data.containsPos(pos)) {
                continue;
            }
            double dist = distanceSqrToAabb(pos, data);
            if (dist < bestDist) {
                bestDist = dist;
                best = data;
            }
        }
        return best;
    }

    /**
     * 找出经营范围 AABB 与给定范围重叠的餐厅（可排除一家，例如正在更新的自己）。
     * 开店时用来避免两家餐厅的经营范围叠在一起。
     */
    @Nullable
    public RestaurantData findOverlapping(BlockPos min, BlockPos max, @Nullable UUID excludeId) {
        if (min == null || max == null) {
            return null;
        }
        for (RestaurantData data : this.restaurants.values()) {
            if (excludeId != null && excludeId.equals(data.getId())) {
                continue;
            }
            BlockPos otherMin = data.getMin();
            BlockPos otherMax = data.getMax();
            if (otherMin == null || otherMax == null) {
                continue;
            }
            boolean overlapX = min.getX() <= otherMax.getX() && max.getX() >= otherMin.getX();
            boolean overlapY = min.getY() <= otherMax.getY() && max.getY() >= otherMin.getY();
            boolean overlapZ = min.getZ() <= otherMax.getZ() && max.getZ() >= otherMin.getZ();
            if (overlapX && overlapY && overlapZ) {
                return data;
            }
        }
        return null;
    }

    /** 找出把某个坐标登记成“门”的餐厅；没有则返回 null。 */
    @Nullable
    public RestaurantData findWithDoor(BlockPos pos) {
        if (pos == null) {
            return null;
        }
        for (RestaurantData data : this.restaurants.values()) {
            if (data.hasDoor(pos)) {
                return data;
            }
        }
        return null;
    }

    /** 坐标到餐厅 AABB 的最近点距离平方。 */
    private static double distanceSqrToAabb(BlockPos pos, RestaurantData data) {
        BlockPos min = data.getMin();
        BlockPos max = data.getMax();
        if (min == null || max == null) {
            return Double.MAX_VALUE;
        }
        double dx = axisDist(pos.getX(), min.getX(), max.getX());
        double dy = axisDist(pos.getY(), min.getY(), max.getY());
        double dz = axisDist(pos.getZ(), min.getZ(), max.getZ());
        return dx * dx + dy * dy + dz * dz;
    }

    private static double axisDist(int value, int min, int max) {
        if (value < min) {
            return min - value;
        }
        if (value > max) {
            return value - max;
        }
        return 0.0D;
    }
}
