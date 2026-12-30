package cn.blockforge.generated.diningdistrict.logic;

import cn.blockforge.generated.diningdistrict.data.QueuePath;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import cn.blockforge.generated.diningdistrict.entity.RestaurantCustomerEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 顾客路径调试追踪（{@code /restaurant debug path ...} 与 {@code /restaurant debug stop}）。
 *
 * <p>纯调试工具：只读取顾客、路径缓存与等待点占用表，不改任何游戏状态，也不影响正式玩法。
 * 每 10 tick 用粒子标出选中顾客的等待点队列（END_ROD）、当前目标等待点（VILLAGER_HAPPY）、
 * 最终路径点（FLAME）、收银机（FIREWORK）和门口站人格（CRIT），同时刷新动作栏一行摘要；
 * 每 40 tick 往聊天栏发一次详细路径 / 占用信息。</p>
 *
 * <p>同一发起者再次执行同样的选择会关闭；玩家下线时自动关闭。</p>
 */
public final class CustomerDebugTracer {
    /** 筛选方式：全部顾客 / 离执行位置最近的一个 / 指定 UUID。 */
    public enum Mode {
        ALL,
        NEAREST,
        SINGLE
    }

    /** 粒子 + 动作栏刷新间隔（tick）。 */
    private static final int REFRESH_INTERVAL = 10;
    /** 聊天栏详细信息刷新间隔（tick）。 */
    private static final int CHAT_INTERVAL = 40;
    /** 控制台 / 命令方块没有玩家 UUID，用全零 UUID 当键。 */
    private static final UUID CONSOLE_KEY = new UUID(0L, 0L);
    /** 一条路径最多画多少个粒子点，避免超长队列刷屏。 */
    private static final int MAX_PARTICLE_CELLS = 64;

    private static final class Session {
        final UUID ownerKey;
        final Mode mode;
        @Nullable
        final UUID customerId;
        @Nullable
        final UUID playerId;
        final ResourceKey<Level> dimension;
        final BlockPos origin;
        int ticks;

        Session(UUID ownerKey, Mode mode, @Nullable UUID customerId, @Nullable UUID playerId,
                ResourceKey<Level> dimension, BlockPos origin) {
            this.ownerKey = ownerKey;
            this.mode = mode;
            this.customerId = customerId;
            this.playerId = playerId;
            this.dimension = dimension;
            this.origin = origin.immutable();
        }
    }

    private static final Map<UUID, Session> SESSIONS = new LinkedHashMap<>();

    private CustomerDebugTracer() {
    }

    // ------------------------------------------------------------------
    // 指令入口
    // ------------------------------------------------------------------

    /**
     * 开启 / 切换追踪：同一发起者重复执行同样的选择会关闭它。
     *
     * @return true 表示已开启；false 表示被关闭或目标顾客不存在
     */
    public static boolean toggle(CommandSourceStack source, Mode mode, @Nullable UUID customerId) {
        if (source == null || mode == null) {
            return false;
        }
        UUID ownerKey = ownerKey(source);
        Session existing = SESSIONS.get(ownerKey);
        if (existing != null && existing.mode == mode && Objects.equals(existing.customerId, customerId)) {
            SESSIONS.remove(ownerKey);
            return false;
        }
        ServerLevel level = source.getLevel();
        if (mode == Mode.SINGLE && customerId != null) {
            Entity entity = level.getEntity(customerId);
            if (!(entity instanceof RestaurantCustomerEntity)) {
                return false;
            }
        }
        ServerPlayer player = source.getPlayer();
        SESSIONS.put(ownerKey, new Session(
                ownerKey, mode, customerId,
                player == null ? null : player.getUUID(),
                level.dimension(),
                BlockPos.containing(source.getPosition())));
        return true;
    }

    /** 指定的顾客 UUID 是否在当前维度里是一个活着的顾客实体。 */
    public static boolean customerExists(CommandSourceStack source, UUID customerId) {
        if (source == null || customerId == null) {
            return false;
        }
        Entity entity = source.getLevel().getEntity(customerId);
        return entity instanceof RestaurantCustomerEntity customer && customer.isAlive();
    }

    /** 关闭追踪；控制台执行会关掉所有追踪。返回是否真的关掉了什么。 */
    public static boolean stop(CommandSourceStack source) {
        if (source == null) {
            return false;
        }
        UUID ownerKey = ownerKey(source);
        if (CONSOLE_KEY.equals(ownerKey)) {
            boolean had = !SESSIONS.isEmpty();
            SESSIONS.clear();
            return had;
        }
        return SESSIONS.remove(ownerKey) != null;
    }

    /** 服务端停止时清空会话。 */
    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
    }

    private static UUID ownerKey(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return player == null ? CONSOLE_KEY : player.getUUID();
    }

    // ------------------------------------------------------------------
    // 每 tick 刷新
    // ------------------------------------------------------------------

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SESSIONS.isEmpty()) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            SESSIONS.clear();
            return;
        }
        for (Session session : new ArrayList<>(SESSIONS.values())) {
            ServerLevel level = server.getLevel(session.dimension);
            if (level == null) {
                continue;
            }
            ServerPlayer player = session.playerId == null
                    ? null : server.getPlayerList().getPlayer(session.playerId);
            if (session.playerId != null && player == null) {
                // 发起追踪的玩家已经下线：自动结束。
                SESSIONS.remove(session.ownerKey);
                continue;
            }
            if (++session.ticks % REFRESH_INTERVAL != 0) {
                continue;
            }
            BlockPos reference = player != null ? player.blockPosition() : session.origin;
            List<RestaurantCustomerEntity> selected = selectCustomers(level, session, reference);
            refresh(level, server, player, session, selected);
        }
    }

    private static List<RestaurantCustomerEntity> selectCustomers(ServerLevel level, Session session,
                                                                  BlockPos reference) {
        List<RestaurantCustomerEntity> candidates = new ArrayList<>();
        if (session.mode == Mode.SINGLE && session.customerId != null) {
            Entity entity = level.getEntity(session.customerId);
            if (entity instanceof RestaurantCustomerEntity customer && customer.isAlive()) {
                candidates.add(customer);
            }
            return candidates;
        }
        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData restaurant = manager.findNearestContaining(reference);
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof RestaurantCustomerEntity customer) || !customer.isAlive()) {
                continue;
            }
            if (restaurant != null && !restaurant.getId().equals(customer.getRestaurantId())) {
                continue;
            }
            candidates.add(customer);
        }
        if (session.mode == Mode.NEAREST && candidates.size() > 1) {
            RestaurantCustomerEntity nearest = candidates.get(0);
            double best = nearest.blockPosition().distSqr(reference);
            for (int i = 1; i < candidates.size(); i++) {
                double distance = candidates.get(i).blockPosition().distSqr(reference);
                if (distance < best) {
                    best = distance;
                    nearest = candidates.get(i);
                }
            }
            List<RestaurantCustomerEntity> single = new ArrayList<>(1);
            single.add(nearest);
            return single;
        }
        return candidates;
    }

    private static void refresh(ServerLevel level, MinecraftServer server, @Nullable ServerPlayer player,
                                Session session, List<RestaurantCustomerEntity> customers) {
        if (customers.isEmpty()) {
            if (session.ticks % CHAT_INTERVAL == 0) {
                sendLine(server, player, Component.translatable(
                        "commands.dining_district.restaurant.debug.no_customer"));
            }
            if (player != null) {
                player.displayClientMessage(Component.translatable(
                        "commands.dining_district.restaurant.debug.no_customer"), true);
            }
            return;
        }
        RestaurantManager manager = RestaurantManager.get(level);
        StringBuilder actionBar = new StringBuilder();
        for (RestaurantCustomerEntity customer : customers) {
            RestaurantData restaurant = customer.getRestaurantId() == null
                    ? null : manager.get(customer.getRestaurantId());
            PathNavInfo nav = navInfo(customer);
            BlockPos waitPos = customer.getWaitPointPos();
            BlockPos cashierPos = customer.getCashierPos();
            QueuePath path = resolvePath(restaurant, customer, waitPos, cashierPos);
            int index = path != null ? path.indexOf(waitPos) : customer.getWaitIndex();
            int total = path != null ? path.size() : 0;
            double distance = waitPos == null
                    ? -1.0D : Math.sqrt(Math.max(0.0D, customer.distanceToSqr(Vec3.atBottomCenterOf(waitPos))));

            drawParticles(level, path, waitPos, cashierPos);
            if (actionBar.length() > 0) {
                actionBar.append("  ");
            }
            actionBar.append(shortId(customer.getUUID())).append(' ')
                    .append(customer.getState().name()).append(' ')
                    .append(waitPos == null ? "-" : formatPos(waitPos))
                    .append(" (").append(index < 0 ? "-" : index + 1).append('/').append(total).append(')')
                    .append(" nav=").append(nav.describe())
                    .append(" d=").append(distance < 0 ? "-" : String.format("%.1f", distance));
            if (session.ticks % CHAT_INTERVAL == 0) {
                sendDetails(server, player, customer, restaurant, path, nav, waitPos, cashierPos,
                        index, total, distance);
            }
        }
        if (player != null) {
            player.displayClientMessage(Component.literal("[顾客调试] " + actionBar)
                    .withStyle(ChatFormatting.GRAY), true);
        }
    }

    private static void sendDetails(MinecraftServer server, @Nullable ServerPlayer player,
                                    RestaurantCustomerEntity customer, @Nullable RestaurantData restaurant,
                                    @Nullable QueuePath path, PathNavInfo nav, @Nullable BlockPos waitPos,
                                    @Nullable BlockPos cashierPos, int index, int total, double distance) {
        BlockPos min = restaurant == null ? null : restaurant.getMin();
        BlockPos max = restaurant == null ? null : restaurant.getMax();
        BlockPos doorBlock = customer.getPathDoorPos();
        BlockPos doorCell = path == null ? null : path.getDoorCell();
        BlockPos finalPos = path == null ? null : path.getFinalPos();

        sendLine(server, player, Component.literal("[顾客调试] 顾客 " + customer.getUUID()
                + "｜状态 " + customer.getState()
                + "｜位置 " + formatPos(customer.blockPosition())
                + "｜导航 " + nav.describe()
                + "｜离目标 " + (distance < 0 ? "-" : String.format("%.2f", distance)) + " 格")
                .withStyle(ChatFormatting.AQUA));
        sendLine(server, player, Component.literal("[顾客调试] 区域 "
                + (min == null ? "-" : formatPos(min)) + " ~ " + (max == null ? "-" : formatPos(max))
                + "｜登记门 " + (doorBlock == null ? "-" : formatPos(doorBlock))
                + "｜门口格 " + (doorCell == null ? "-" : formatPos(doorCell))
                + "｜收银机 " + (cashierPos == null ? "-" : formatPos(cashierPos))
                + "｜最终路径点 " + (finalPos == null ? "-" : formatPos(finalPos)))
                .withStyle(ChatFormatting.GRAY));
        sendLine(server, player, Component.literal("[顾客调试] 当前目标等待点 "
                + (waitPos == null ? "-" : formatPos(waitPos))
                + "（索引 " + (index < 0 ? "-" : index + 1) + "/" + total + "）"
                + "｜占用 " + describeOccupant(restaurant, waitPos, customer))
                .withStyle(ChatFormatting.GOLD));
        if (path == null) {
            sendLine(server, player, Component.literal("[顾客调试] 等待点队列：无（路径缓存里找不到这位顾客的路径）")
                    .withStyle(ChatFormatting.RED));
            return;
        }
        StringBuilder queue = new StringBuilder();
        List<BlockPos> points = path.getWaitPoints();
        for (int i = 0; i < points.size(); i++) {
            BlockPos cell = points.get(i);
            if (i > 0) {
                queue.append("  ");
            }
            queue.append('[').append(i).append("] ").append(cell == null ? "-" : formatPos(cell))
                    .append('(').append(describeOccupant(restaurant, cell, customer)).append(')');
        }
        sendLine(server, player, Component.literal("[顾客调试] 等待点队列：" + queue)
                .withStyle(ChatFormatting.DARK_AQUA));
    }

    @Nullable
    private static QueuePath resolvePath(@Nullable RestaurantData restaurant,
                                         RestaurantCustomerEntity customer,
                                         @Nullable BlockPos waitPos, @Nullable BlockPos cashierPos) {
        if (restaurant == null) {
            return null;
        }
        QueuePath path = restaurant.findPath(customer.getPathDoorPos(), cashierPos);
        if (path == null) {
            path = restaurant.findPathContaining(waitPos);
        }
        return path;
    }

    private static String describeOccupant(@Nullable RestaurantData restaurant, @Nullable BlockPos cell,
                                           RestaurantCustomerEntity viewer) {
        if (restaurant == null || cell == null) {
            return "?";
        }
        UUID owner = restaurant.getWaitPointOccupants().get(cell);
        if (owner == null) {
            return "空";
        }
        return owner.equals(viewer.getUUID()) ? "自己" : "占用:" + shortId(owner);
    }

    private static void drawParticles(ServerLevel level, @Nullable QueuePath path,
                                      @Nullable BlockPos waitPos, @Nullable BlockPos cashierPos) {
        if (waitPos != null) {
            send(level, ParticleTypes.HAPPY_VILLAGER, waitPos, 0.45D);
        }
        if (cashierPos != null) {
            send(level, ParticleTypes.FIREWORK, cashierPos.above(), 1.1D);
        }
        if (path == null) {
            return;
        }
        BlockPos finalPos = path.getFinalPos();
        if (finalPos != null) {
            send(level, ParticleTypes.FLAME, finalPos, 0.25D);
        }
        BlockPos doorCell = path.getDoorCell();
        if (doorCell != null) {
            send(level, ParticleTypes.CRIT, doorCell, 0.3D);
        }
        List<BlockPos> points = path.getWaitPoints();
        int step = Math.max(1, (int) Math.ceil((double) points.size() / (double) MAX_PARTICLE_CELLS));
        for (int i = 0; i < points.size(); i += step) {
            BlockPos cell = points.get(i);
            if (cell != null) {
                send(level, ParticleTypes.END_ROD, cell, 0.2D);
            }
        }
    }

    private static void send(ServerLevel level, ParticleOptions particle, BlockPos pos, double dy) {
        level.sendParticles(particle,
                pos.getX() + 0.5D, pos.getY() + dy, pos.getZ() + 0.5D,
                1, 0.0D, 0.0D, 0.0D, 0.0D);
    }

    private static void sendLine(MinecraftServer server, @Nullable ServerPlayer player, Component message) {
        if (player != null) {
            player.sendSystemMessage(message);
        } else {
            server.sendSystemMessage(message);
        }
    }

    private static String shortId(UUID id) {
        String text = id.toString();
        return text.length() > 8 ? text.substring(0, 8) : text;
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    /** 顾客当前导航状态摘要。 */
    private static final class PathNavInfo {
        final boolean done;
        final boolean hasPath;
        final boolean canReach;

        private PathNavInfo(boolean done, boolean hasPath, boolean canReach) {
            this.done = done;
            this.hasPath = hasPath;
            this.canReach = canReach;
        }

        String describe() {
            if (this.done) {
                if (!this.hasPath) {
                    return "空";
                }
                return this.canReach ? "走完(到达)" : "走完(未到达目标)";
            }
            return this.canReach ? "走(可达)" : "走(目标不可达)";
        }
    }

    private static PathNavInfo navInfo(RestaurantCustomerEntity customer) {
        PathNavigation navigation = customer.getNavigation();
        Path path = navigation.getPath();
        return new PathNavInfo(navigation.isDone(), path != null, path == null || path.canReach());
    }
}
