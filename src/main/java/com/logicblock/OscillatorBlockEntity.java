package com.logicblock;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Crystal oscillator. It needs a start signal on its back face; that edge also aligns the
 * phase, so several oscillators fed from the same source tick together.
 */
public class OscillatorBlockEntity extends BlockEntity {
    private int period = CrystalItem.DEFAULT_PERIOD;
    private long lockedAt;
    private boolean running;
    private boolean wasPowered;
    private int outputStrength;

    public OscillatorBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.OSCILLATOR_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, OscillatorBlockEntity oscillator) {
        oscillator.tick();
    }

    private void tick() {
        if (level == null || level.isClientSide) {
            return;
        }
        Direction facing = getBlockState().getValue(OscillatorBlock.FACING);
        Direction input = facing.getOpposite();
        boolean powered = level.getSignal(worldPosition.relative(input), input) > 0;

        if (powered) {
            if (!running || !wasPowered) {
                // Rising edge: anchor to the absolute game time rather than a private counter, so
                // two oscillators fed in the same tick agree forever regardless of which one the
                // chunk happens to tick first.
                lockedAt = level.getGameTime();
                running = true;
            }
            long span = Math.max(CrystalItem.MIN_PERIOD, period);
            long phase = Math.floorMod(level.getGameTime() - lockedAt, span);
            setOutput(phase < Math.max(1, period / 2) ? 15 : 0);
        } else if (running) {
            running = false;
            setOutput(0);
        }
        wasPowered = powered;
    }

    /** Where in the cycle this oscillator currently is, which is what the panel reports. */
    public long phase() {
        if (level == null || !running) {
            return 0L;
        }
        return Math.floorMod(level.getGameTime() - lockedAt, Math.max(CrystalItem.MIN_PERIOD, period));
    }

    private void setOutput(int strength) {
        if (outputStrength != strength) {
            outputStrength = strength;
            setChanged();
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public int getPeriod() {
        return period;
    }

    public void setPeriod(int period) {
        this.period = CrystalItem.clamp(period);
        setChanged();
    }

    /** The game tick this oscillator anchored its phase to, for diagnostics. */
    public long lockedAt() {
        return lockedAt;
    }

    public boolean isRunning() {
        return running;
    }

    public int getOutputStrength() {
        return outputStrength;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Period", period);
        tag.putLong("LockedAt", lockedAt);
        tag.putBoolean("Running", running);
        tag.putBoolean("WasPowered", wasPowered);
        tag.putInt("Output", outputStrength);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        period = tag.contains("Period") ? CrystalItem.clamp(tag.getInt("Period")) : CrystalItem.DEFAULT_PERIOD;
        lockedAt = tag.getLong("LockedAt");
        running = tag.getBoolean("Running");
        wasPowered = tag.getBoolean("WasPowered");
        outputStrength = tag.getInt("Output");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
