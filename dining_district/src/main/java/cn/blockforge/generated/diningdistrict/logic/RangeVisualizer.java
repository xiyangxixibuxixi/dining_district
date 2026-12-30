package cn.blockforge.generated.diningdistrict.logic;

import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 经营范围粒子可视化（阶段 3）。
 *
 * <p>开店成功或执行 {@code /restaurant show} 时，用粒子把餐厅的经营范围 AABB
 * 描出一个方框，默认持续 10 秒；门的位置用火焰粒子标出来。
 * 只是视觉效果，不保存任何数据。</p>
 */
public final class RangeVisualizer {
    /** 默认显示时长（tick）；200 tick = 10 秒。 */
    public static final int DEFAULT_DURATION_TICKS = 200;

    /** 每多少 tick 重新描一次框。 */
    private static final int REFRESH_INTERVAL = 10;

    /** 每条边最多画多少个点，避免大餐厅刷屏卡顿。 */
    private static final int MAX_POINTS_PER_EDGE = 8;

    private static final class Entry {
        private final ServerLevel level;
        private final RestaurantData restaurant;
        private int remainingTicks;
        private int timer;

        private Entry(ServerLevel level, RestaurantData restaurant, int durationTicks) {
            this.level = level;
            this.restaurant = restaurant;
            this.remainingTicks = durationTicks;
            this.timer = 0;
        }
    }

    private static final List<Entry> ACTIVE = new ArrayList<>();

    private RangeVisualizer() {
    }

    /** 显示某家餐厅的范围；同一家餐厅重复调用会刷新持续时间。 */
    public static void show(ServerLevel level, RestaurantData restaurant) {
        show(level, restaurant, DEFAULT_DURATION_TICKS);
    }

    public static void show(ServerLevel level, RestaurantData restaurant, int durationTicks) {
        if (level == null || restaurant == null || durationTicks <= 0) {
            return;
        }
        for (Iterator<Entry> it = ACTIVE.iterator(); it.hasNext(); ) {
            Entry entry = it.next();
            if (entry.level == level && entry.restaurant.getId().equals(restaurant.getId())) {
                entry.remainingTicks = durationTicks;
                return;
            }
        }
        ACTIVE.add(new Entry(level, restaurant, durationTicks));
    }

    /** 服务端停止时清空，避免持有已经卸载的维度引用。 */
    public static void onServerStopped(ServerStoppedEvent event) {
        ACTIVE.clear();
    }

    /** 服务端每 tick 调用：倒计时并周期性描边。 */
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ACTIVE.isEmpty()) {
            return;
        }
        for (Iterator<Entry> it = ACTIVE.iterator(); it.hasNext(); ) {
            Entry entry = it.next();
            entry.remainingTicks--;
            if (entry.remainingTicks < 0) {
                it.remove();
                continue;
            }
            if (--entry.timer > 0) {
                continue;
            }
            entry.timer = REFRESH_INTERVAL;
            draw(entry);
        }
    }

    private static void draw(Entry entry) {
        BlockPos min = entry.restaurant.getMin();
        BlockPos max = entry.restaurant.getMax();
        if (min == null || max == null) {
            return;
        }
        double x0 = min.getX();
        double y0 = min.getY();
        double z0 = min.getZ();
        // AABB 用闭区间存方块坐标，可视化时往右上扩 1 格，把方块完整框住。
        double x1 = max.getX() + 1.0D;
        double y1 = max.getY() + 1.0D;
        double z1 = max.getZ() + 1.0D;

        int stepX = Math.max(1, (int) Math.ceil((x1 - x0) / MAX_POINTS_PER_EDGE));
        int stepY = Math.max(1, (int) Math.ceil((y1 - y0) / MAX_POINTS_PER_EDGE));
        int stepZ = Math.max(1, (int) Math.ceil((z1 - z0) / MAX_POINTS_PER_EDGE));

        // 沿 X 方向 4 条边
        for (double x = x0; x <= x1; x += stepX) {
            send(entry.level, ParticleTypes.END_ROD, x, y0, z0);
            send(entry.level, ParticleTypes.END_ROD, x, y0, z1);
            send(entry.level, ParticleTypes.END_ROD, x, y1, z0);
            send(entry.level, ParticleTypes.END_ROD, x, y1, z1);
        }
        // 沿 Y 方向 4 条竖边
        for (double y = y0; y <= y1; y += stepY) {
            send(entry.level, ParticleTypes.END_ROD, x0, y, z0);
            send(entry.level, ParticleTypes.END_ROD, x0, y, z1);
            send(entry.level, ParticleTypes.END_ROD, x1, y, z0);
            send(entry.level, ParticleTypes.END_ROD, x1, y, z1);
        }
        // 沿 Z 方向 4 条边
        for (double z = z0; z <= z1; z += stepZ) {
            send(entry.level, ParticleTypes.END_ROD, x0, y0, z);
            send(entry.level, ParticleTypes.END_ROD, x0, y1, z);
            send(entry.level, ParticleTypes.END_ROD, x1, y0, z);
            send(entry.level, ParticleTypes.END_ROD, x1, y1, z);
        }

        // 门用火焰粒子标在门方块上方
        for (BlockPos door : entry.restaurant.getDoors()) {
            send(entry.level, ParticleTypes.FLAME,
                    door.getX() + 0.5D, door.getY() + 1.2D, door.getZ() + 0.5D);
        }
    }

    private static void send(ServerLevel level, ParticleOptions particle, double x, double y, double z) {
        level.sendParticles(particle, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
    }
}
