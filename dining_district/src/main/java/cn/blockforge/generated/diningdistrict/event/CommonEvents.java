package cn.blockforge.generated.diningdistrict.event;

import cn.blockforge.generated.diningdistrict.entity.RestaurantCustomerEntity;
import cn.blockforge.generated.diningdistrict.logic.CustomerManager;
import cn.blockforge.generated.diningdistrict.network.S2CMineralTablePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

/**
 * 服务端通用事件（阶段 6 重构）。
 *
 * <ul>
 *     <li>服务端每 tick 驱动 {@link CustomerManager}：刷新顾客、路径排队、队首点单；</li>
 *     <li>玩家右键实体：只接管本模组自己的 {@link RestaurantCustomerEntity}，
 *     取消这次交互（避免被原版或其他模组截胡）并统一交给 {@code CustomerManager} 处理；
 *     对任何其他生物（含白名单里作为外观来源的生物）完全不做处理。</li>
 * </ul>
 */
public final class CommonEvents {
    private CommonEvents() {
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        CustomerManager.onServerTick(event);
    }

    /** 玩家进服时把矿石价值表同步过去，方便菜单 / 收银机界面直接显示每个矿石值多少积分。 */
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            S2CMineralTablePacket.sendToPlayer(serverPlayer);
        }
    }

    /** 玩家右键实体：只有本模组顾客实体才由模组接管。 */
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        Player player = event.getEntity();
        Entity target = event.getTarget();
        if (player == null || !(target instanceof RestaurantCustomerEntity customer)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(player.level().isClientSide));

        if (player.level().isClientSide) {
            return;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        CustomerManager.handleCustomerInteract(serverPlayer, customer, event.getHand());
    }
}
