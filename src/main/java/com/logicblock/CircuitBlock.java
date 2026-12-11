package com.logicblock;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

public class CircuitBlock extends BaseEntityBlock {
    public CircuitBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return simpleCodec(CircuitBlock::new);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CircuitBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return (tickLevel, pos, tickState, blockEntity) -> {
            if (blockEntity instanceof CircuitBlockEntity circuit) {
                CircuitBlockEntity.serverTick(tickLevel, pos, tickState, circuit);
            }
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        // This also runs when an item is held (before the item's own useOn), so only
        // answer empty hands; otherwise the wrench and other items would be swallowed.
        if (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CircuitBlockEntity circuit) {
            player.displayClientMessage(Component.translatable("message.logicblock.circuit_info",
                    circuit.getCircuit().name), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return outputTo(level, pos, direction.getOpposite());
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return outputTo(level, pos, direction.getOpposite());
    }

    private static int outputTo(BlockGetter level, BlockPos pos, Direction face) {
        return level.getBlockEntity(pos) instanceof CircuitBlockEntity circuit ? circuit.getOutput(face) : 0;
    }

    /**
     * The design lives in the block entity, so the chip item has to be produced there rather than by a
     * loot table. It goes out through onRemove rather than playerDestroy, because a hand break runs
     * playerWillDestroy and then onRemove and never reaches playerDestroy - which meant a broken chip took
     * its design out of the world with it.
     */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        boolean creative = CreativeBreaks.consume(level, pos);
        if (!state.is(newState.getBlock()) && !moving && !level.isClientSide && !creative
                && level.getBlockEntity(pos) instanceof CircuitBlockEntity circuit) {
            net.minecraft.world.level.block.Block.popResource(level, pos, circuit.createItem());
        }
        super.onRemove(state, level, pos, newState, moving);
    }
}
