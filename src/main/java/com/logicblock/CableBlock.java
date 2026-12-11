package com.logicblock;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Redstone cable, drawn the way Mekanism draws a transmitter: a core cube plus one stub toward every face that
 * is actually joined, chosen by block state flags rather than by a renderer.
 *
 * <p>An earlier version stored a single axis, which could say "this cable runs east-west" but not "this cable
 * joins west and north and nothing else" - so a 1-bit or 4-bit run that turned a corner, which the routing rules
 * allow and the solver already handles, still rendered as a straight bar and F3 showed no direction at all.
 */
public class CableBlock extends BaseEntityBlock {
    /** Flag order matches {@link Direction#values()}: down, up, north, south, west, east. */
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty[] FACES = {
            net.minecraft.world.level.block.state.properties.BlockStateProperties.DOWN,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.UP,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST,
    };

    private static final net.minecraft.world.phys.shapes.VoxelShape CORE =
            net.minecraft.world.level.block.Block.box(5, 5, 5, 11, 11, 11);

    @Override
    protected void createBlockStateDefinition(
            net.minecraft.world.level.block.state.StateDefinition.Builder<net.minecraft.world.level.block.Block,
                    BlockState> builder) {
        for (net.minecraft.world.level.block.state.properties.BooleanProperty face : FACES) {
            builder.add(face);
        }
    }

    /**
     * The state with each face flagged by what stands there: another cable of the same width, or a machine the
     * bus talks to. A cable of a different width is not a connection, it is a wall with a different cable behind
     * it - the same rule the resolver uses to decide where a run ends.
     */
    public static BlockState connections(BlockState state, Level level, BlockPos pos) {
        CableType type = level.getBlockEntity(pos) instanceof CableBlockEntity cable
                ? cable.getCableType()
                : CableType.LOSSY_4;
        for (Direction direction : Direction.values()) {
            state = state.setValue(FACES[direction.ordinal()],
                    joins(level.getBlockEntity(pos.relative(direction)), type));
        }
        return state;
    }

    private static boolean joins(@Nullable BlockEntity other, CableType type) {
        if (other instanceof CableBlockEntity cable) {
            return cable.getCableType() == type;
        }
        return CableNetwork.isBusDevice(other);
    }

    /** Re-reads one cable's faces, leaving the block entity where it is. */
    public static void refresh(Level level, BlockPos pos) {
        if (level.isClientSide) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof CableBlock)) {
            return;
        }
        BlockState updated = connections(state, level, pos);
        if (!updated.equals(state)) {
            level.setBlock(pos, updated, Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
        }
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
        super.onPlace(state, level, pos, oldState, moving);
        if (!moving) {
            refresh(level, pos);
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbourBlock,
            BlockPos neighbourPos, boolean moving) {
        refresh(level, pos);
    }

    @Override
    protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state,
            net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos,
            net.minecraft.world.phys.shapes.CollisionContext context) {
        return shapeOf(state);
    }

    @Override
    protected net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state,
            net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos,
            net.minecraft.world.phys.shapes.CollisionContext context) {
        // Thin enough to walk past, present enough that a crosshair and a current both stop at it.
        return shapeOf(state);
    }

    /** A core with a stub toward every joined face, which is also what the model draws. */
    private static net.minecraft.world.phys.shapes.VoxelShape shapeOf(BlockState state) {
        var shape = CORE;
        for (Direction direction : Direction.values()) {
            if (state.getValue(FACES[direction.ordinal()])) {
                shape = net.minecraft.world.phys.shapes.Shapes.or(shape, arm(direction));
            }
        }
        return shape;
    }

    private static net.minecraft.world.phys.shapes.VoxelShape arm(Direction direction) {
        return switch (direction) {
            case DOWN -> net.minecraft.world.level.block.Block.box(5, 0, 5, 11, 5, 11);
            case UP -> net.minecraft.world.level.block.Block.box(5, 11, 5, 11, 16, 11);
            case NORTH -> net.minecraft.world.level.block.Block.box(5, 5, 0, 11, 11, 5);
            case SOUTH -> net.minecraft.world.level.block.Block.box(5, 5, 11, 11, 11, 16);
            case WEST -> net.minecraft.world.level.block.Block.box(0, 5, 5, 5, 11, 11);
            case EAST -> net.minecraft.world.level.block.Block.box(11, 5, 5, 16, 11, 11);
        };
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state,
            net.minecraft.world.entity.player.Player player) {
        CreativeBreaks.record(level, pos, player);
        return super.playerWillDestroy(level, pos, state, player);
    }

    public CableBlock(Properties properties) {
        super(properties);
        BlockState base = this.stateDefinition.any();
        for (net.minecraft.world.level.block.state.properties.BooleanProperty face : FACES) {
            base = base.setValue(face, false);
        }
        this.registerDefaultState(base);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return simpleCodec(CableBlock::new);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CableBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return (tickLevel, pos, tickState, blockEntity) -> {
            if (blockEntity instanceof CableBlockEntity cable) {
                CableBlockEntity.serverTick(tickLevel, pos, tickState, cable);
            }
        };
    }

    /**
     * A cable is wiring, so it has to answer the same question vanilla wiring answers. Short Circuit and
     * every other mod that reads redstone calls `level.getSignal` rather than knowing about this mod, and
     * until now a cable answered zero, which meant a signal could not leave the bus at all. It answers at the
     * open end of its run only, which is where a wire is supposed to hand power over.
     */
    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        // Redstone directions are backwards: getSignal(side) is asked for the emission toward the other side.
        return level.getBlockEntity(pos) instanceof CableBlockEntity cable
                ? cable.emittedStrengthTowards(direction.getOpposite())
                : 0;
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return getSignal(state, level, pos, direction);
    }

    /**
     * A cable holds nothing but its own type, so it is dropped here rather than by a loot table, and here
     * rather than in {@code playerDestroy}: the hand break path runs playerWillDestroy then onRemove, and
     * never reaches playerDestroy, which left broken cables vanishing from the world.
     */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock())) {
            CableNetwork.bump(level);
            // A creative break is not a harvest: vanilla hands nothing back, and neither does a cable.
            boolean creative = CreativeBreaks.consume(level, pos);
            if (!moving && !level.isClientSide && !creative
                    && level.getBlockEntity(pos) instanceof CableBlockEntity cable) {
                ItemStack drop = LogicBlockMod.cableItemStack(cable.getCableType());
                if (drop != null) {
                    net.minecraft.world.level.block.Block.popResource(level, pos, drop);
                }
            }
            // Whatever stood beside this cable now has one fewer arm, and has to say so.
            if (!moving && !level.isClientSide) {
                for (Direction direction : Direction.values()) {
                    refresh(level, pos.relative(direction));
                }
            }
        }
        super.onRemove(state, level, pos, newState, moving);
    }
}
