package cn.blockforge.generated.diningdistrict.logic;

import cn.blockforge.generated.diningdistrict.block.CashierBlockEntity;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 收银机与餐厅的绑定（阶段 4）。
 *
 * <p>规则：收银机自动绑定“经营范围包含自己、且 AABB 距离最近”的那家餐厅；
 * 绑定关系里记录餐厅 UUID，同时把收银机坐标登记进餐厅的 {@code Cashiers} 列表，
 * 并把该坐标从其他餐厅的列表里清掉。多个收银机绑定同一家餐厅时，
 * 大家读的是同一份 {@link RestaurantData}，所以共享声望。</p>
 */
public final class RestaurantBinder {
    private RestaurantBinder() {
    }

    /**
     * 重新检查并绑定收银机所属的餐厅。
     *
     * @return 绑定到的餐厅；不在任何餐厅经营范围内时返回 null（视为未绑定）
     */
    @Nullable
    public static RestaurantData bind(ServerLevel level, CashierBlockEntity cashier) {
        BlockPos pos = cashier.getBlockPos();
        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData target = manager.findNearestContaining(pos);
        UUID targetId = target == null ? null : target.getId();

        boolean dirty = false;
        for (RestaurantData data : manager.all()) {
            if (data == target) {
                if (data.addCashier(pos)) {
                    dirty = true;
                }
            } else if (data.removeCashier(pos)) {
                dirty = true;
            }
        }
        if (dirty) {
            manager.setDirty();
        }
        cashier.setRestaurantId(targetId);
        return target;
    }

    /** 收银机被拆掉时，把它从所有餐厅的收银机列表里移除。 */
    public static void unbind(ServerLevel level, BlockPos pos) {
        RestaurantManager manager = RestaurantManager.get(level);
        boolean dirty = false;
        for (RestaurantData data : manager.all()) {
            if (data.removeCashier(pos)) {
                dirty = true;
            }
        }
        if (dirty) {
            manager.setDirty();
        }
    }

    /**
     * 查找收银机当前绑定的餐厅；记录里的 UUID 失效或收银机已不在该餐厅范围内时返回 null。
     */
    @Nullable
    public static RestaurantData findBound(ServerLevel level, CashierBlockEntity cashier) {
        UUID id = cashier.getRestaurantId();
        if (id == null) {
            return null;
        }
        RestaurantData data = RestaurantManager.get(level).get(id);
        if (data == null || !data.containsPos(cashier.getBlockPos())) {
            return null;
        }
        return data;
    }
}
