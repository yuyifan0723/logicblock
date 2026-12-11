package com.logicblock;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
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

public class CableBoxBlock extends BaseEntityBlock {

    /**
     * A box drives a face only when the operator set that face to output, which is the same rule the bus
     * follows. This is how a wide word reaches anything that speaks plain redstone: eight boxes, or one box
     * per nibble, and a mod that polls level.getSignal sees the lane it was given.
     */
    @Override
    protected boolean isSignalSource(net.minecraft.world.level.block.state.BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos,
            net.minecraft.core.Direction direction) {
        if (!(level.getBlockEntity(pos) instanceof CableBoxBlockEntity box)) {
            return 0;
        }
        // Redstone directions are backwards: getSignal(side) is asked for the emission toward
        // side.getOpposite(), which is the same reading the chip and the repeater use.
        return box.publishedForFace(direction.getOpposite().ordinal())
                .and(java.math.BigInteger.valueOf(15)).intValue();
    }

    @Override
    protected int getDirectSignal(net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos,
            net.minecraft.core.Direction direction) {
        return getSignal(state, level, pos, direction);
    }

    public CableBoxBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return simpleCodec(CableBoxBlock::new);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CableBoxBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return (tickLevel, pos, tickState, blockEntity) -> {
            if (blockEntity instanceof CableBoxBlockEntity box) {
                CableBoxBlockEntity.serverTick(tickLevel, pos, tickState, box);
            }
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        // Runs before the held item's own use, so only answer empty hands.
        if (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            serverPlayer.openMenu(new net.minecraft.world.SimpleMenuProvider(
                    (containerId, inventory, p) -> new CableBoxMenu(containerId, inventory, pos),
                    Component.translatable("container.logicblock.cable_box")));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock())) {
            CableNetwork.bump(level);
        }
        super.onRemove(state, level, pos, newState, moving);
    }
}
