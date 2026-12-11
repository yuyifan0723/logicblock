package com.logicblock;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Either half of the remote I/O pair. A bus face only reaches the block it touches, so a screen
 * across the room needs something that can name a position: the controllers bind one block within
 * ten blocks and carry the bus across that gap.
 */
public abstract class ControllerBlockEntity extends BlockEntity {
    public static final double RANGE = 10.0D;

    @Nullable
    protected BlockPos bound;
    private boolean scanning;

    protected ControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Nullable
    public BlockPos bound() {
        return bound;
    }

    public boolean isBound() {
        return bound != null;
    }

    public double boundDistance() {
        return bound == null ? 0.0D : worldPosition.distSqr(bound);
    }

    public void clearBinding() {
        bound = null;
        scanning = false;
        onBindingChanged();
    }

    /** True while the position is a legal binding target: nearby, not itself, loaded. */
    private boolean acceptable(BlockPos target) {
        return target != null && !target.equals(worldPosition) && level != null
                && level.isLoaded(target) && worldPosition.distSqr(target) <= RANGE * RANGE;
    }

    /**
     * Binds the closest block that {@code candidate} accepts, searching outward one shell at a
     * time so a nearby match is never missed for a distant one.
     */
    public boolean bindNearest(java.util.function.Predicate<BlockPos> candidate) {
        if (level == null) {
            return false;
        }
        for (int radius = 1; radius <= (int) RANGE; radius++) {
            BlockPos best = null;
            double bestDistance = Double.MAX_VALUE;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -radius; dy <= radius; dy++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        BlockPos target = worldPosition.offset(dx, dy, dz);
                        if (!acceptable(target) || !candidate.test(target)) {
                            continue;
                        }
                        double distance = worldPosition.distSqr(target);
                        if (distance < bestDistance) {
                            bestDistance = distance;
                            best = target;
                        }
                    }
                }
            }
            if (best != null) {
                bound = best;
                scanning = false;
                onBindingChanged();
                return true;
            }
        }
        return false;
    }

    /**
     * Attaches the block a player pointed at while linking. A controller takes one target - an output manager
     * drives a single screen or machine - so this is the plain bind; the input controller overrides it to add to
     * its list instead, since it exists to gather from several devices at once.
     */
    public boolean attachTo(BlockPos target) {
        // Only a machine is worth attaching: a wall or a stray stone is refused, which is what makes the chat
        // line "this controller cannot take that" reachable rather than theoretical.
        if (level == null || !DiagnosticView.isReadable(level.getBlockEntity(target))) {
            return false;
        }
        return bind(target);
    }

    /** Everything the panel should list as attached, in the order it was bound. */
    public java.util.List<BlockPos> bindings() {
        return bound == null ? java.util.List.of() : java.util.List.of(bound);
    }

    public boolean bind(BlockPos target) {
        if (!acceptable(target)) {
            return false;
        }
        bound = target;
        scanning = false;
        onBindingChanged();
        return true;
    }

    /** A scan that finds nothing retries later, because the other half may be built after this. */
    protected void requestScan(java.util.function.Predicate<BlockPos> candidate) {
        if (!isBound()) {
            scanning = true;
            bindNearest(candidate);
        }
    }

    protected boolean isScanning() {
        return scanning;
    }

    /** Which way this block points at the bound machine, or null when nothing is bound. */
    @Nullable
    protected Direction towardsBound() {
        if (bound == null || level == null || !level.isLoaded(bound)) {
            return null;
        }
        int dx = bound.getX() - worldPosition.getX();
        int dy = bound.getY() - worldPosition.getY();
        int dz = bound.getZ() - worldPosition.getZ();
        if (Math.abs(dx) >= Math.abs(dy) && Math.abs(dx) >= Math.abs(dz)) {
            return dx > 0 ? Direction.EAST : Direction.WEST;
        }
        if (Math.abs(dy) >= Math.abs(dz)) {
            return dy > 0 ? Direction.UP : Direction.DOWN;
        }
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private void onBindingChanged() {
        setChanged();
        if (level != null && !level.isClientSide) {
            CableNetwork.bump(level);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    /** Subclasses may add their own state; the base only knows about the binding. */
    protected void saveDisplay(CompoundTag tag) {
    }

    protected void loadDisplay(CompoundTag tag) {
    }

    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        saveDisplay(tag);
        if (bound != null) {
            tag.putInt("BoundX", bound.getX());
            tag.putInt("BoundY", bound.getY());
            tag.putInt("BoundZ", bound.getZ());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        bound = tag.contains("BoundX") && tag.contains("BoundY") && tag.contains("BoundZ")
                ? new BlockPos(tag.getInt("BoundX"), tag.getInt("BoundY"), tag.getInt("BoundZ"))
                : null;
        loadDisplay(tag);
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

    @Override
    public void onDataPacket(net.minecraft.network.Connection connection,
            ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        this.loadWithComponents(packet.getTag(), registries);
        if (level instanceof net.minecraft.client.multiplayer.ClientLevel clientLevel) {
            int sx = net.minecraft.core.SectionPos.blockToSectionCoord(worldPosition.getX());
            int sy = net.minecraft.core.SectionPos.blockToSectionCoord(worldPosition.getY());
            int sz = net.minecraft.core.SectionPos.blockToSectionCoord(worldPosition.getZ());
            clientLevel.setSectionDirtyWithNeighbors(sx, sy, sz);
        }
    }
}
