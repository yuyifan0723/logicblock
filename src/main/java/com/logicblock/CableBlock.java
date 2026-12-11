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
    public CableBlock(Properties properties) {
        super(properties);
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
            if (!moving && !level.isClientSide && level.getBlockEntity(pos) instanceof CableBlockEntity cable) {
                ItemStack drop = LogicBlockMod.cableItemStack(cable.getCableType());
                if (drop != null) {
                    net.minecraft.world.level.block.Block.popResource(level, pos, drop);
                }
            }
        }
        super.onRemove(state, level, pos, newState, moving);
    }
}
