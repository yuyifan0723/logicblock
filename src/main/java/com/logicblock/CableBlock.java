package com.logicblock;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public class CableBlock extends BaseEntityBlock {
    /**
     * Which way the run lies. The cable has to say so in its state, because a bar drawn along one axis looks
     * wrong on a run that goes another way, and because F3 with no axis label left a player with no way to tell
     * what the block thought it was.
     */
    public static final net.minecraft.world.level.block.state.properties.EnumProperty<net.minecraft.core.Direction.Axis> AXIS =
            net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS;

    private static final net.minecraft.world.phys.shapes.VoxelShape ALONG_X =
            net.minecraft.world.level.block.Block.box(0, 5, 5, 16, 11, 11);
    private static final net.minecraft.world.phys.shapes.VoxelShape ALONG_Y =
            net.minecraft.world.level.block.Block.box(5, 0, 5, 11, 16, 11);
    private static final net.minecraft.world.phys.shapes.VoxelShape ALONG_Z =
            net.minecraft.world.level.block.Block.box(5, 5, 0, 11, 11, 16);

    @Override
    protected void createBlockStateDefinition(
            net.minecraft.world.level.block.state.StateDefinition.Builder<net.minecraft.world.level.block.Block,
                    BlockState> builder) {
        builder.add(AXIS);
    }

    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        BlockState base = super.getStateForPlacement(context);
        if (base == null) {
            return null;
        }
        net.minecraft.core.Direction face = context.getClickedFace();
        // Laid against a surface, the cable runs perpendicular to it; a free placement stays along north-south.
        return base.setValue(AXIS, face == null ? net.minecraft.core.Direction.Axis.Z : face.getAxis());
    }

    @Override
    protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state,
            net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos,
            net.minecraft.world.phys.shapes.CollisionContext context) {
        return switch (state.getValue(AXIS)) {
            case X -> ALONG_X;
            case Y -> ALONG_Y;
            case Z -> ALONG_Z;
        };
    }

    @Override
    protected net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state,
            net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos,
            net.minecraft.world.phys.shapes.CollisionContext context) {
        // Thin enough to walk past, solid enough that a player can actually click it.
        return getShape(state, level, pos, context);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state,
            net.minecraft.world.entity.player.Player player) {
        CreativeBreaks.record(level, pos, player);
        return super.playerWillDestroy(level, pos, state, player);
    }
    public CableBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(AXIS, net.minecraft.core.Direction.Axis.Z));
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
        }
        super.onRemove(state, level, pos, newState, moving);
    }
}
