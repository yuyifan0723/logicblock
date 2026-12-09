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
 * A 16 by 16 screen. Sixty four bits arrive at a time: a row, which half of that row, and eight
 * four bit colour indices, most significant first. Two frames paint a row and thirty two paint the
 * panel, so a full refresh fits in under two seconds at twenty hertz.
 *
 * Word layout: {@code 63} enable, {@code 62-60} op, {@code 59-56} row, {@code 55-54} half,
 * {@code 53-32} reserved, {@code 31-0} eight nibbles. Op zero paints, op one blanks the panel.
 */
public class ScreenBlockEntity extends BlockEntity implements BusSink {
    public static final int SIDE = 16;
    public static final int PIXELS = SIDE * SIDE;
    public static final int FRAME_BITS = 64;
    public static final int NIBBLES_PER_FRAME = 8;

    public static final int OP_PIXELS = 0;
    public static final int OP_CLEAR = 1;

    /** Client updates are coalesced; a display nobody watches at sixty times a second is waste. */
    private static final int SYNC_TICKS = 2;

    private final byte[] pixels = new byte[PIXELS];
    private Direction inputFace = Direction.WEST;
    private Direction displayFace = Direction.NORTH;
    private BigInteger lastFrame = BigInteger.ZERO;
    private int frames;
    private int syncCountdown;
    private boolean pendingSync;

    public ScreenBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.SCREEN_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, ScreenBlockEntity screen) {
        screen.tick();
    }

    private void tick() {
        if (level == null || level.isClientSide) {
            return;
        }
        if (syncCountdown > 0) {
            syncCountdown--;
        }
        BigInteger word = readFrame();
        if (word.equals(lastFrame)) {
            if (syncCountdown == 0 && pendingSync) {
                publish();
            }
            return;
        }
        lastFrame = word;
        apply(word);
    }

    private BigInteger readFrame() {
        BigInteger machine = CableNetwork.machineValueAt(level, worldPosition, inputFace, FRAME_BITS);
        if (machine != null) {
            return machine;
        }
        return BigInteger.valueOf(level.getSignal(worldPosition.relative(inputFace), inputFace));
    }

    /** Applies one sixty four bit frame to the panel. */
    void apply(BigInteger word) {
        long value = word.longValue();
        if ((value & (1L << 63)) == 0L) {
            // The enable bit clear means the line is idle and the panel keeps its contents.
            pendingSync = false;
            return;
        }
        int op = (int) ((value >>> 60) & 7);
        if (op == OP_CLEAR) {
            Arrays.fill(pixels, (byte) 0);
            frames++;
            pendingSync = true;
            publishIfDue();
        } else if (op == OP_PIXELS) {
            paint((int) ((value >>> 56) & 15), (int) ((value >>> 54) & 3), value & 0xFFFFFFFFL);
        }
    }

    private void paint(int row, int half, long nibbles) {
        if (row < 0 || row >= SIDE || half < 0 || half > 1) {
            return;
        }
        for (int index = 0; index < NIBBLES_PER_FRAME; index++) {
            int colour = (int) ((nibbles >>> (28 - index * 4)) & 15L);
            pixels[row * SIDE + half * NIBBLES_PER_FRAME + index] = (byte) ScreenPalette.normalize(colour);
        }
        frames++;
        pendingSync = true;
        publishIfDue();
    }

    private void publishIfDue() {
        if (syncCountdown == 0) {
            publish();
        }
    }

    private void publish() {
        if (level == null || level.isClientSide) {
            return;
        }
        syncCountdown = SYNC_TICKS;
        pendingSync = false;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /** Builds a paint frame: row, half row, then eight colour indices left to right. */
    public static BigInteger frame(int row, int half, int... colours) {
        long nibbles = 0L;
        for (int index = 0; index < NIBBLES_PER_FRAME; index++) {
            int colour = index < colours.length ? colours[index] : 0;
            nibbles = (nibbles << 4) | (colour & 15L);
        }
        long value = (1L << 63) | ((long) OP_PIXELS << 60) | ((long) (row & 15) << 56)
                | ((long) (half & 3) << 54) | nibbles;
        return BigInteger.valueOf(value);
    }

    /** Builds the blank-the-panel frame. */
    public static BigInteger clearFrame() {
        return BigInteger.valueOf((1L << 63) | ((long) OP_CLEAR << 60));
    }

    public int pixel(int index) {
        return index >= 0 && index < PIXELS ? pixels[index] & 15 : 0;
    }

    public int pixelAt(int column, int row) {
        return pixel(row * SIDE + column);
    }

    public byte[] pixels() {
        return pixels;
    }

    public boolean isLit() {
        for (byte pixel : pixels) {
            if (pixel != 0) {
                return true;
            }
        }
        return false;
    }

    public int framesPainted() {
        return frames;
    }

    public Direction inputFace() {
        return inputFace;
    }

    @Override
    public int busBits() {
        return FRAME_BITS;
    }

    @Override
    public void acceptBusWord(BigInteger word) {
        if (!word.equals(lastFrame)) {
            lastFrame = word;
            apply(word);
        }
    }

    public Direction displayFace() {
        return displayFace;
    }

    /** The panel and the bus can be aimed apart, so the cable need not block the view. */
    public void cycleDisplayFace() {
        displayFace = Direction.values()[(displayFace.ordinal() + 1) % Direction.values().length];
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public void cycleInputFace() {
        inputFace = Direction.values()[(inputFace.ordinal() + 1) % Direction.values().length];
        setChanged();
        if (level != null && !level.isClientSide) {
            CableNetwork.bump(level);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putByteArray("Pixels", pixels);
        tag.putInt("InputFace", inputFace.ordinal());
        tag.putInt("DisplayFace", displayFace.ordinal());
        tag.putInt("Frames", frames);
        tag.putByteArray("LastFrame", lastFrame.toByteArray());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        byte[] stored = tag.getByteArray("Pixels");
        if (stored.length == PIXELS) {
            System.arraycopy(stored, 0, pixels, 0, PIXELS);
        } else {
            Arrays.fill(pixels, (byte) 0);
        }
        inputFace = Direction.values()[Math.abs(tag.getInt("InputFace")) % Direction.values().length];
        displayFace = Direction.values()[Math.abs(tag.contains("DisplayFace")
                ? tag.getInt("DisplayFace") : 2) % Direction.values().length];
        frames = tag.getInt("Frames");
        byte[] previous = tag.getByteArray("LastFrame");
        lastFrame = previous.length == 0 ? BigInteger.ZERO : new BigInteger(previous);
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
    }
}
