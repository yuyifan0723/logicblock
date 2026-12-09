package com.logicblock;

import java.math.BigInteger;
import java.util.Arrays;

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
 * Repeats a bus one tick later, re-quantised to a target width so that loss accumulated on a
 * lossy cable is pushed back to the top of its segment. It drives every face except the back,
 * which is what allows turns, splits and merges.
 */
public class RepeaterBlockEntity extends BlockEntity {
    public static final int AUTO = 0;
    public static final int[] WIDTH_CHOICES = {AUTO, 1, 2, 4, 8, 16, 32, 64, 128};

    private int targetBits = AUTO;
    private int value;
    private int pendingValue;
    private int width = 4;
    private final int[] faceStrength = new int[CircuitBlockEntity.FACES];

    public RepeaterBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.REPEATER_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, RepeaterBlockEntity repeater) {
        repeater.tick();
    }

    private void tick() {
        if (level == null || level.isClientSide) {
            return;
        }

        // Publish last tick's decision first, so processing takes exactly one tick.
        boolean publishedChanged = applyPending();

        Direction facing = getBlockState().getValue(RepeaterBlock.FACING);
        Direction back = facing.getOpposite();
        BlockPos sourcePos = worldPosition.relative(back);

        int newValue;
        int newWidth;
        if (level.getBlockEntity(sourcePos) instanceof CableBlockEntity cable) {
            int cableValue = cable.getValue().min(BigInteger.valueOf(0xFFFFF)).intValue();
            if (targetBits == AUTO) {
                // Pass through: keeps the full bus, only the one tick delay applies.
                newWidth = cable.getCableType().bits;
                newValue = cableValue & CircuitSimulator.maskOf(newWidth);
            } else {
                // Calibration: treat the incoming number as a strength and re-quantise it,
                // which pushes a decayed signal back to the top of its segment.
                newWidth = targetBits;
                newValue = decodedValue(Math.min(15, cableValue), newWidth);
            }
        } else {
            int raw = level.getSignal(sourcePos, back);
            newWidth = targetBits == AUTO ? 4 : targetBits;
            newValue = decodedValue(raw, newWidth);
        }

        if (newValue != value || newWidth != width) {
            value = newValue;
            width = newWidth;
        }
        pendingValue = value;

        if (publishedChanged) {
            setChanged();
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            CableNetwork.bump(level);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private boolean applyPending() {
        int strength = width >= 8
                ? Math.min(15, pendingValue)
                : CircuitSimulator.valueToRaw(pendingValue, width);
        boolean changed = false;
        Direction facing = getBlockState().getValue(RepeaterBlock.FACING);
        for (Direction direction : Direction.values()) {
            int index = direction.ordinal();
            int expected = direction == facing.getOpposite() ? 0 : strength;
            if (faceStrength[index] != expected) {
                faceStrength[index] = expected;
                changed = true;
            }
        }
        return changed;
    }

    private static int decodedValue(int raw, int bits) {
        return switch (bits) {
            case 1 -> raw > 0 ? 1 : 0;
            case 2 -> raw / 4;
            default -> raw;
        };
    }

    /** Value driven onto a cable touching {@code face} (that face's own index). */
    @Nullable
    public BigInteger emittedValueForFace(int face, int cableBits) {
        if (face < 0 || face >= CircuitBlockEntity.FACES) {
            return null;
        }
        Direction facing = getBlockState().getValue(RepeaterBlock.FACING);
        if (Direction.values()[face] == facing.getOpposite()) {
            return null;
        }
        int mask = CircuitSimulator.maskOf(cableBits);
        return BigInteger.valueOf(pendingValue & mask);
    }

    public int getFaceStrength(int face) {
        return faceStrength[face];
    }

    public int getTargetBits() {
        return targetBits;
    }

    public int getActiveWidth() {
        return width;
    }

    public int getValue() {
        return pendingValue;
    }

    public void cycleTargetBits() {
        for (int i = 0; i < WIDTH_CHOICES.length; i++) {
            if (WIDTH_CHOICES[i] == targetBits) {
                targetBits = WIDTH_CHOICES[(i + 1) % WIDTH_CHOICES.length];
                break;
            }
        }
        setChanged();
        if (level != null && !level.isClientSide) {
            CableNetwork.bump(level);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("TargetBits", targetBits);
        tag.putInt("Value", value);
        tag.putInt("PendingValue", pendingValue);
        tag.putInt("Width", width);
        tag.putIntArray("FaceStrength", faceStrength);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        targetBits = tag.getInt("TargetBits");
        value = tag.getInt("Value");
        pendingValue = tag.getInt("PendingValue");
        width = tag.contains("Width") ? tag.getInt("Width") : 4;
        Arrays.fill(faceStrength, 0);
        int[] stored = tag.getIntArray("FaceStrength");
        for (int i = 0; i < Math.min(stored.length, CircuitBlockEntity.FACES); i++) {
            faceStrength[i] = stored[i];
        }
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
