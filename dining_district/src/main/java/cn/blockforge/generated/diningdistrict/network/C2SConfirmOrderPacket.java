package cn.blockforge.generated.diningdistrict.network;

import cn.blockforge.generated.diningdistrict.DiningDistrictMod;
import cn.blockforge.generated.diningdistrict.data.CustomerState;
import cn.blockforge.generated.diningdistrict.data.OrderData;
import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.data.RestaurantManager;
import cn.blockforge.generated.diningdistrict.entity.RestaurantCustomerEntity;
import cn.blockforge.generated.diningdistrict.logic.CustomerManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 → 服务端：玩家在“顾客点单”界面点击了确认，正式确认队首顾客的点单。
 *
 * <p>服务端校验：实体确实是本模组的 {@link RestaurantCustomerEntity}、状态为 ORDERING、
 * 站在最终路径点（队首）、玩家在交互距离内、这家餐厅有启用中的菜单；通过后取顾客身上预生成的订单
 * （没有就现生成一张），释放它占用的等待点并把状态切到 FIND_SEAT
 * （找座位、上菜、结算由下一阶段继续处理）。</p>
 */
public final class C2SConfirmOrderPacket {
    /** 玩家离顾客的最远交互距离（平方）。 */
    private static final double MAX_DISTANCE_SQR = CustomerManager.INTERACT_DISTANCE_SQR;

    private final int entityId;

    public C2SConfirmOrderPacket(int entityId) {
        this.entityId = entityId;
    }

    public int getEntityId() {
        return this.entityId;
    }

    public static void encode(C2SConfirmOrderPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.entityId);
    }

    public static C2SConfirmOrderPacket decode(FriendlyByteBuf buf) {
        return new C2SConfirmOrderPacket(buf.readVarInt());
    }

    public static void handle(C2SConfirmOrderPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ServerPlayer sender = ctx.getSender();
        if (sender == null) {
            return;
        }
        Entity entity = sender.level().getEntity(msg.entityId);
        if (entity == null || entity == sender) {
            return;
        }
        if (sender.distanceToSqr(entity) > MAX_DISTANCE_SQR) {
            DiningDistrictMod.LOGGER.warn("点单确认被拒绝：玩家离顾客太远");
            sender.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.too_far"));
            return;
        }
        if (!(entity instanceof RestaurantCustomerEntity customer)) {
            // 只有本模组顾客实体才接受点单确认。
            return;
        }
        // 服务端权威校验：只有处于 ORDERING 状态的顾客才能被确认订单。
        if (customer.getState() != CustomerState.ORDERING) {
            DiningDistrictMod.LOGGER.warn("点单确认被拒绝：顾客状态不是 ORDERING，当前={}",
                    customer.getState());
            return;
        }
        if (!(sender.level() instanceof ServerLevel level)) {
            return;
        }
        RestaurantManager manager = RestaurantManager.get(level);
        RestaurantData restaurant = manager.get(customer.getRestaurantId());
        if (restaurant == null) {
            return;
        }
        if (!restaurant.hasEnabledMenu()) {
            sender.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.menu_missing"));
            return;
        }
        BlockPos cashierPos = CustomerManager.resolveCashierPos(level, restaurant, customer);
        if (cashierPos == null || !CustomerManager.isQueueHead(customer, restaurant)) {
            sender.sendSystemMessage(Component.translatable(
                    "message.dining_district.customer.not_ordering"));
            return;
        }
        OrderData order = customer.getOrder();
        if (order.isEmpty()) {
            order = CustomerManager.generateOrder(restaurant, level.random, customer.getOrderMultiplier());
            if (order.isEmpty()) {
                return;
            }
            customer.setOrder(order);
            // 点单确定份量后，把“每多 1 份加 25 秒”的时间加到正在走的等待倒计时上。
            CustomerManager.applyOrderWaitBonus(customer, order);
        }
        // 确认下单：释放等待点让后面的人补上来，顾客切到找座位。
        // 等待倒计时不清零：这份时间从排队那一刻就开始走，找座位、等上菜都算在里面。
        CustomerManager.releaseWaitPoint(manager, restaurant, customer);
        customer.clearSeat();
        customer.resetSeatWait();
        customer.resetLeave();
        customer.setEatTicks(0);
        customer.resetStuck();
        customer.setStateAndName(CustomerState.FIND_SEAT, false);
        DiningDistrictMod.LOGGER.debug("顾客 {} 已确认点单，开始找座位", customer.getUUID());
        sender.sendSystemMessage(Component.translatable(
                "message.dining_district.customer.confirmed", order.size(), order.getTotalNeed()));
        DiningDistrictMod.LOGGER.debug("点单已确认：玩家={} 顾客实体={} 菜数={} 总份数={}",
                sender.getName().getString(), msg.entityId, order.size(), order.getTotalNeed());
    }
}
