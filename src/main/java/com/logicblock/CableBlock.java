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

    /**
     * Which family this cable belongs to. A wide redstone run is one bar with a direction, not a transmitter;
     * the data bus is a transmitter again but wears its own skin. The width lives on the block entity, this
     * property is only what the model and F3 can read.
     */
    public enum Kind implements net.minecraft.util.StringRepresentable {
        LOW("low"), HIGH("high"), DATA("data");

        private final String key;

        Kind(String key) {
            this.key = key;
        }

        @Override
        public String getSerializedName() {
            return key;
        }
    }

    public static final net.minecraft.world.level.block.state.properties.EnumProperty<Kind> KIND =
            net.minecraft.world.level.block.state.properties.EnumProperty.create("kind", Kind.class);
    public static final net.minecraft.world.level.block.state.properties.EnumProperty<Direction.Axis> AXIS =
            net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS;

    private static final net.minecraft.world.phys.shapes.VoxelShape CORE =
            net.minecraft.world.level.block.Block.box(5, 5, 5, 11, 11, 11);

    @Override
    protected void createBlockStateDefinition(
            net.minecraft.world.level.block.state.StateDefinition.Builder<net.minecraft.world.level.block.Block,
                    BlockState> builder) {
        for (net.minecraft.world.level.block.state.properties.BooleanProperty face : FACES) {
            builder.add(face);
        }
        builder.add(KIND);
        builder.add(AXIS);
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
        Kind kind = type.isData() ? Kind.DATA : type.isLowBit() ? Kind.LOW : Kind.HIGH;
        state = state.setValue(KIND, kind);

        for (Direction direction : Direction.values()) {
            state = state.setValue(FACES[direction.ordinal()],
                    kind != Kind.HIGH && joins(level, pos, direction, type));
        }
        return state.setValue(AXIS, kind == Kind.HIGH ? runAxis(state, level, pos, type) : dominantAxis(state));
    }

    /**
     * What a low bit cable joins. Widening this rule is what makes a cable look wired to an ordinary lever, lamp
     * or dust, which is the connection the design asks a player to be able to see.
     */
    private static boolean joins(Level level, BlockPos pos, Direction direction, CableType type) {
        if (level.getBlockEntity(pos) instanceof CableBlockEntity self && self.isCut(direction)) {
            return false;
        }
        BlockPos other = pos.relative(direction);
        BlockEntity entity = level.getBlockEntity(other);
        if (entity instanceof CableBlockEntity cable) {
            return cable.getCableType() == type;
        }
        if (CableNetwork.isBusDevice(entity)) {
            return true;
        }
        var state = level.getBlockState(other);
        return state.isSignalSource()
                || state.getBlock() instanceof net.minecraft.world.level.block.RedstoneLampBlock;
    }

    /** The axis a wide run lies along, taken from the first neighbour of the same width. */
    private static Direction.Axis runAxis(BlockState state, Level level, BlockPos pos, CableType type) {
        for (Direction direction : Direction.values()) {
            BlockEntity other = level.getBlockEntity(pos.relative(direction));
            if (other instanceof CableBlockEntity cable && cable.getCableType() == type) {
                return direction.getAxis();
            }
        }
        return state.hasProperty(AXIS) ? state.getValue(AXIS) : Direction.Axis.Z;
    }

    /** The axis the stubs lie along, which is what F3 should name for a low bit cable. */
    private static Direction.Axis dominantAxis(BlockState state) {
        int[] count = new int[3];
        for (Direction direction : Direction.values()) {
            if (state.getValue(FACES[direction.ordinal()])) {
                count[direction.getAxis().ordinal()]++;
            }
        }
        int best = 0;
        for (int axis = 1; axis < 3; axis++) {
            if (count[axis] > count[best]) {
                best = axis;
            }
        }
        return Direction.Axis.values()[best];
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
        // A neighbour change can be the arrival of a driver - a lever, a block, a lamp's dust - and the resolver
        // only re-reads a run when the network says something changed. Without this bump a cable laid before its
        // source keeps showing zero until some unrelated event wakes it, which is exactly the kind of "it works
        // sometimes" a player would report.
        CableNetwork.bump(level);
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
        this.registerDefaultState(base.setValue(KIND, Kind.LOW).setValue(AXIS, Direction.Axis.Z));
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
