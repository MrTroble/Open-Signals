package com.troblecodings.signals.blocks;

import java.util.ArrayList;
import java.util.List;

import com.troblecodings.signals.core.DestroyHelper;
import com.troblecodings.signals.core.MonitorBlockProperties;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFaceBlock;
import net.minecraft.block.material.Material;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItemUseContext;
import net.minecraft.state.BooleanProperty;
import net.minecraft.state.DirectionProperty;
import net.minecraft.state.StateContainer.Builder;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.Mirror;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.shapes.ISelectionContext;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.shapes.VoxelShapes;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.IBlockReader;
import net.minecraft.world.IWorld;
import net.minecraft.world.World;

public class Monitor extends BasicBlock {

    public static final List<Monitor> MONITORS = new ArrayList<>();

    public static final DirectionProperty FACING = HorizontalFaceBlock.FACING;
    public static final BooleanProperty LEFT = BooleanProperty.create("left");
    public static final BooleanProperty RIGHT = BooleanProperty.create("right");
    public static final BooleanProperty UP = BooleanProperty.create("up");
    public static final BooleanProperty DOWN = BooleanProperty.create("down");

    private final MonitorBlockProperties prop;
    private final MonitorTEBlock teMonitor;
    private int id = -1;

    public Monitor(final MonitorBlockProperties prop, final MonitorTEBlock teMonitor) {
        super(Properties.of(Material.STONE));
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH)
                .setValue(LEFT, Boolean.valueOf(false)).setValue(RIGHT, Boolean.valueOf(false))
                .setValue(UP, Boolean.valueOf(false)).setValue(DOWN, Boolean.valueOf(false)));
        this.prop = prop;
        this.teMonitor = teMonitor;
        if (this instanceof MonitorTEBlock)
            return;
        this.id = MONITORS.size();
        MONITORS.add(this);
    }

    @Override
    public BlockState getStateForPlacement(final BlockItemUseContext ctx) {
        final Direction direction = ctx.getHorizontalDirection().getOpposite();
        BlockState state = defaultBlockState();
        switch (direction) {
            case EAST:
                state = state.setValue(FACING, Direction.EAST);
                break;
            case SOUTH:
                state = state.setValue(FACING, Direction.SOUTH);
                break;
            case WEST:
                state = state.setValue(FACING, Direction.WEST);
                break;
            case NORTH:
            default:
                state = state.setValue(FACING, Direction.NORTH);
                break;
        }
        return state;
    }

    @Override
    public BlockState updateShape(final BlockState state, final Direction direction,
            final BlockState otherState, final IWorld world, final BlockPos pos,
            final BlockPos otherPos) {
        BlockState newState = state;
        Direction dir = newState.getValue(FACING);
        switch (dir) {
            case EAST:
                newState = newState.setValue(LEFT, connectsTo(world, pos.south(), newState))
                        .setValue(RIGHT, connectsTo(world, pos.north(), newState))
                        .setValue(UP, connectsTo(world, pos.above(), newState))
                        .setValue(DOWN, connectsTo(world, pos.below(), newState));
                break;
            case SOUTH:
                newState = newState.setValue(LEFT, connectsTo(world, pos.west(), newState))
                        .setValue(RIGHT, connectsTo(world, pos.east(), newState))
                        .setValue(UP, connectsTo(world, pos.above(), newState))
                        .setValue(DOWN, connectsTo(world, pos.below(), newState));
                break;
            case WEST:
                newState = newState.setValue(LEFT, connectsTo(world, pos.north(), newState))
                        .setValue(RIGHT, connectsTo(world, pos.south(), newState))
                        .setValue(UP, connectsTo(world, pos.above(), newState))
                        .setValue(DOWN, connectsTo(world, pos.below(), newState));
                break;
            case NORTH:
            default:
                newState = newState.setValue(LEFT, connectsTo(world, pos.east(), newState))
                        .setValue(RIGHT, connectsTo(world, pos.west(), newState))
                        .setValue(UP, connectsTo(world, pos.above(), newState))
                        .setValue(DOWN, connectsTo(world, pos.below(), newState));
                break;
        }
        return newState;
    }

    private boolean connectsTo(final IWorld level, final BlockPos pos, final BlockState thisState) {
        BlockState otherState = level.getBlockState(pos);
        return otherState.getBlock() instanceof Monitor
                && thisState.getValue(FACING).equals(otherState.getValue(FACING));
    }

    @Override
    public BlockState rotate(final BlockState state, final Rotation rot) {
        return state.setValue(FACING, rot.rotate(state.getValue(FACING)));
    }

    @SuppressWarnings("deprecation")
    @Override
    public BlockState mirror(final BlockState state, final Mirror mirrow) {
        return state.rotate(mirrow.getRotation(state.getValue(FACING)));
    }

    @Override
    protected void createBlockStateDefinition(final Builder<Block, BlockState> builder) {
        builder.add(FACING, LEFT, RIGHT, UP, DOWN);
    }

    @Override
    public void destroy(final IWorld accessor, final BlockPos pos, final BlockState state) {
        super.destroy(accessor, pos, state);
        DestroyHelper.checkAndDestroyOtherBlocks(accessor, pos, state,
                block -> block instanceof Monitor);
    }

    @SuppressWarnings("deprecation")
    @Override
    public VoxelShape getShape(final BlockState state, final IBlockReader getter,
            final BlockPos pos, final ISelectionContext context) {
        final BlockPos downPos = pos.below();
        final BlockState downState = getter.getBlockState(downPos);
        final Block downBlock = downState.getBlock();
        if (downBlock instanceof Monitor)
            return downBlock.getShape(downState, getter, downPos, context).move(0, -1, 0);

        final BlockPos nextPos = getLeftPos(state, pos);
        final BlockPos relative = nextPos.subtract(pos);
        final BlockState nextState = getter.getBlockState(nextPos);
        final Block nextBlock = nextState.getBlock();
        if (!relative.equals(BlockPos.ZERO) && nextBlock instanceof Monitor)
            return nextBlock.getShape(nextState, getter, nextPos, context).move(relative.getX(),
                    relative.getY(), relative.getZ());
        return VoxelShapes.block();
    }

    private static BlockPos getLeftPos(final BlockState state, final BlockPos pos) {
        if (!(state.getBlock() instanceof Monitor) || !state.getValue(LEFT))
            return pos;
        final Direction dir = state.getValue(FACING);
        switch (dir) {
            case EAST:
                return pos.south();
            case SOUTH:
                return pos.west();
            case WEST:
                return pos.north();
            case NORTH:
            default:
                return pos.east();
        }
    }

    @Override
    public ActionResultType use(final BlockState state, final World world, final BlockPos pos,
            final PlayerEntity player, final Hand hand, final BlockRayTraceResult result) {
        final Vector3d rel = result.getLocation().subtract(pos.getX(), pos.getY(), pos.getZ());
        final Direction blockFacing = state.getValue(FACING);
        final double u = horizontalHit(blockFacing, rel.x, rel.z);
        return forwardClick(world, pos, state, result.getDirection(), player, hand, u, rel.y);
    }

    protected ActionResultType forwardClick(final World world, final BlockPos pos,
            final BlockState state, final Direction facing, final PlayerEntity player,
            final Hand hand, final double u, final double v) {
        final BlockPos downPos = pos.below();
        final BlockState downState = world.getBlockState(downPos);
        if (downState.getBlock() instanceof Monitor) {
            return ((Monitor) downState.getBlock()).forwardClick(world, downPos, downState, facing,
                    player, hand, u, v + 1);
        }
        final BlockPos nextPos = getLeftPos(state, pos);
        if (!nextPos.equals(pos)) {
            final BlockState nextState = world.getBlockState(nextPos);
            if (nextState.getBlock() instanceof Monitor) {
                return ((Monitor) nextState.getBlock()).forwardClick(world, nextPos, nextState,
                        facing, player, hand, u + 1, v);
            }
        }
        return onScreenClick(world, pos, state, facing, player, hand, u, v);
    }

    protected ActionResultType onScreenClick(final World world, final BlockPos pos,
            final BlockState state, final Direction facing, final PlayerEntity player,
            final Hand hand, final double u, final double v) {
        return ActionResultType.CONSUME;
    }

    protected static double horizontalHit(final Direction facing, final double hitX,
            final double hitZ) {
        switch (facing) {
            case NORTH:
                return 1f - hitX;
            case SOUTH:
                return hitX;
            case EAST:
                return 1f - hitZ;
            case WEST:
                return hitZ;
            default:
                return hitX;
        }
    }

    @Override
    public VoxelShape getCollisionShape(final BlockState state, final IBlockReader getter,
            final BlockPos pos, final ISelectionContext context) {
        return getShape(state, getter, pos, context);
    }

    @Override
    public boolean shouldHaveItem() {
        return false;
    }

    public MonitorTEBlock getTileEntityMonitorBlock() {
        return teMonitor;
    }

    public MonitorBlockProperties getMonitorProperties() {
        return prop;
    }

    public int getID() {
        return id;
    }

}
