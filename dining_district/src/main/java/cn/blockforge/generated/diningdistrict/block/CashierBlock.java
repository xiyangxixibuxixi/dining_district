package cn.blockforge.generated.diningdistrict.block;

import cn.blockforge.generated.diningdistrict.data.RestaurantData;
import cn.blockforge.generated.diningdistrict.logic.PayoutManager;
import cn.blockforge.generated.diningdistrict.logic.RestaurantBinder;
import cn.blockforge.generated.diningdistrict.network.S2CCashierWeightsPacket;
import cn.blockforge.generated.diningdistrict.network.S2CMineralTablePacket;
import cn.blockforge.generated.diningdistrict.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.network.NetworkHooks;

import javax.annotation.Nullable;

/**
 * 收银机方块（阶段 4）。
 *
 * <ul>
 *     <li>任意右键：打开容器界面（存取物品，界面同时显示餐厅声望、待结算进账等状态）；</li>
 *     <li>顾客买单只把金额记进“待结算进账”，下次打烊时统一换算成等价面值的矿石放进物品栏；</li>
 *     <li>放置后服务端每 20 tick 自动重新绑定经营范围内最近的餐厅并刷新界面显示；</li>
 *     <li>拆掉时把待结算进账先结算掉，再把物品栏全部掉出来，并从餐厅的收银机列表里解绑。</li>
 * </ul>
 */
public class CashierBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    /**
     * 碰撞框 / 选中框：贴合模型实际体积（模型 16×15 像素宽深、最高 12.33 像素 = 0.77 格）。
     *
     * <p>模型正面（抽屉、把手那一面）朝北，所以朝北时框贴着方块北边留 15 像素深；
     * 其余三个朝向按方块状态模型的 y 旋转一起转过去（旋转关系与 blockstates/cashier.json 一致）。</p>
     */
    private static final double SHAPE_HEIGHT = 12.4D;
    private static final VoxelShape SHAPE_NORTH = Block.box(0.0D, 0.0D, 0.0D, 16.0D, SHAPE_HEIGHT, 15.0D);
    private static final VoxelShape SHAPE_EAST = Block.box(1.0D, 0.0D, 0.0D, 16.0D, SHAPE_HEIGHT, 16.0D);
    private static final VoxelShape SHAPE_SOUTH = Block.box(0.0D, 0.0D, 1.0D, 16.0D, SHAPE_HEIGHT, 16.0D);
    private static final VoxelShape SHAPE_WEST = Block.box(0.0D, 0.0D, 0.0D, 15.0D, SHAPE_HEIGHT, 16.0D);

    public CashierBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // 收银机正面朝向放它的玩家。
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case EAST -> SHAPE_EAST;
            case SOUTH -> SHAPE_SOUTH;
            case WEST -> SHAPE_WEST;
            default -> SHAPE_NORTH;
        };
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CashierBlockEntity(pos, state);
    }

    // ------------------------------------------------------------------
    // 右键：打开收银机容器界面
    // ------------------------------------------------------------------

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel serverLevel)
                || !(level.getBlockEntity(pos) instanceof CashierBlockEntity cashier)) {
            return InteractionResult.PASS;
        }
        // 打开前先把绑定和显示数据刷新一遍，界面一开就能看到最新声望。
        RestaurantData restaurant = RestaurantBinder.bind(serverLevel, cashier);
        cashier.refreshDisplay(restaurant);
        if (player instanceof ServerPlayer serverPlayer) {
            // 界面要显示矿石积分和兑换权重，先把价值和这台收银机的权重同步过去。
            S2CMineralTablePacket.sendToPlayer(serverPlayer);
            S2CCashierWeightsPacket.sendToPlayer(serverPlayer, cashier);
            NetworkHooks.openScreen(serverPlayer, cashier, pos);
        }
        return InteractionResult.CONSUME;
    }

    // ------------------------------------------------------------------
    // 放置 / 拆除
    // ------------------------------------------------------------------

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                            @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel serverLevel)
                || !(level.getBlockEntity(pos) instanceof CashierBlockEntity cashier)) {
            return;
        }
        RestaurantData restaurant = RestaurantBinder.bind(serverLevel, cashier);
        cashier.refreshDisplay(restaurant);
        if (restaurant == null && placer instanceof ServerPlayer player) {
            // 放在范围外时给个明确提示，等以后开店/扩范围会自动绑定。
            player.sendSystemMessage(Component.translatable(
                    "message.dining_district.cashier.placed_unbound"));
        }
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos,
                         BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) {
            if (level.getBlockEntity(pos) instanceof CashierBlockEntity cashier) {
                if (level instanceof ServerLevel serverLevel) {
                    RestaurantBinder.unbind(serverLevel, pos);
                    // 拆掉前先把还没结算的进账换算成矿石（换算失败/物品栏满了会掉在收银机原地）。
                    PayoutManager.settle(serverLevel, cashier);
                }
                // 拆掉收银机时把里面的物品都掉出来，避免丢东西。
                Containers.dropContents(level, pos, cashier);
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    // ------------------------------------------------------------------
    // 服务端 tick：自动绑定 + 刷新显示
    // ------------------------------------------------------------------

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return createTickerHelper(type, ModBlockEntities.CASHIER.get(), CashierBlockEntity::serverTick);
    }
}
