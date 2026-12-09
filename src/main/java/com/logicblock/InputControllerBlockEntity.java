package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Input controller: reads a sixty four bit word off its own input face and hands it to a bound
 * device up to ten blocks away. This is how a keyboard or a terminal in one room feeds a register
 * in another without cabling the whole bus between them.
 */
public class InputControllerBlockEntity extends ControllerBlockEntity {
    public static final int BUS_BITS = 64;

    private Direction inputFace = Direction.WEST;
    private BigInteger lastWord = BigInteger.ZERO;
    private int delivered;
    /** Where an input writes to, which is the design's other half of shared storage. */
    private java.util.List<Segment> capture = java.util.List.of();
    private long captureAt;
    private long capturedBytes;
    private int captureChoice;
    public static final int WORD_BYTES = 8;

    public InputControllerBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.INPUT_CONTROLLER_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
            InputControllerBlockEntity controller) {
        controller.tick(level);
    }

    private void tick(Level level) {
        if (!isBound() && !isScanning()) {
            requestScan(target -> level.getBlockEntity(target) instanceof BusSink);
        }
        BigInteger word = readInput(level);
        if (word.equals(lastWord)) {
            return;
        }
        lastWord = word;
        captureWord(level, word);
        if (bound == null) {
            return;
        }
        BlockEntity target = level.getBlockEntity(bound);
        if (target instanceof BusSink sink) {
            sink.acceptBusWord(mask(word, sink.busBits()));
            delivered++;
            setChanged();
        }
    }

    private BigInteger readInput(Level level) {
        BigInteger machine = CableNetwork.machineValueAt(level, worldPosition, inputFace, BUS_BITS);
        if (machine != null) {
            return machine;
        }
        return BigInteger.valueOf(level.getSignal(worldPosition.relative(inputFace), inputFace));
    }

    /**
     * The input side of shared storage: an operator says where incoming data goes, so a keyboard, a
     * mouse or a terminal can be logged straight into a memory bank or a disk instead of only being
     * pushed onto a cable. Words land eight bytes at a time and the cursor walks forward; a full target
     * stops the capture rather than wrapping over whatever is already stored there.
     */
    private void captureWord(Level level, BigInteger word) {
        if (capture.isEmpty() || level == null || level.isClientSide) {
            return;
        }
        long span = SegmentStore.totalLength(capture);
        if (captureAt + WORD_BYTES > span) {
            return;
        }
        byte[] data = new byte[WORD_BYTES];
        for (int index = 0; index < WORD_BYTES; index++) {
            data[index] = (byte) word.shiftRight(8 * index).intValue();
        }
        long written = SegmentStore.write(capture, captureAt, data);
        if (written > 0) {
            captureAt += written;
            capturedBytes += written;
            setChanged();
            refreshCapturedBanks(level);
        }
    }

    /**
     * A bank near this controller may be holding the region just overwritten in its page cache, so it is
     * told to forget it. Only nearby banks can be reached, which is the same limit the binding radius
     * puts on everything else here.
     */
    private void refreshCapturedBanks(Level level) {
        for (Segment segment : capture) {
            if (segment.kind() != Segment.KIND_MEMORY) {
                continue;
            }
            java.util.UUID id;
            try {
                id = java.util.UUID.fromString(segment.id());
            } catch (IllegalArgumentException e) {
                continue;
            }
            for (int dx = -(int) RANGE; dx <= (int) RANGE; dx++) {
                for (int dy = -(int) RANGE; dy <= (int) RANGE; dy++) {
                    for (int dz = -(int) RANGE; dz <= (int) RANGE; dz++) {
                        if (level.getBlockEntity(worldPosition.offset(dx, dy, dz))
                                instanceof MemoryBankBlockEntity bank
                                && bank.storeId().equals(id)) {
                            bank.invalidateCache();
                        }
                    }
                }
            }
        }
    }

    /** Capture the incoming word into this list of shared regions; an empty list means do not. */
    public void setCapture(java.util.List<Segment> segments) {
        capture = SegmentStore.normalise(segments);
        captureAt = 0L;
        setChanged();
    }

    public void clearCapture() {
        capture = java.util.List.of();
        captureAt = 0L;
        setChanged();
    }

    public java.util.List<Segment> captureTarget() {
        return capture;
    }

    public long captureCursor() {
        return captureAt;
    }

    public long capturedBytes() {
        return capturedBytes;
    }

    public String captureLabel() {
        if (capture.isEmpty()) {
            return "off";
        }
        String label = SegmentStore.describe(capture.get(0));
        return capture.size() == 1 ? label : label + " +" + (capture.size() - 1);
    }

    /**
     * Step through the storage devices this controller can see, capturing into one at a time. The first
     * press picks a device and the last one in the ring turns capturing off, so a player can reach every
     * state without a list widget.
     */
    public int cycleCaptureTarget(Level level) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel server)) {
            return -1;
        }
        java.util.List<StorageBus.DeviceRef> devices = StorageBus.devices(server, worldPosition);
        if (devices.isEmpty()) {
            captureChoice = 0;
            clearCapture();
            return -1;
        }
        captureChoice = (captureChoice + 1) % (devices.size() + 1);
        if (captureChoice == 0) {
            clearCapture();
            return -1;
        }
        setCapture(java.util.List.of(StorageBus.segmentFor(devices.get(captureChoice - 1))));
        return captureChoice - 1;
    }

    @Override
    protected void saveDisplay(net.minecraft.nbt.CompoundTag tag) {
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (Segment segment : capture) {
            list.add(net.minecraft.nbt.StringTag.valueOf(segment.toString()));
        }
        tag.put("Capture", list);
        tag.putLong("CaptureAt", captureAt);
        tag.putLong("CapturedBytes", capturedBytes);
        tag.putInt("CaptureChoice", captureChoice);
    }

    @Override
    protected void loadDisplay(net.minecraft.nbt.CompoundTag tag) {
        java.util.List<Segment> parsed = new java.util.ArrayList<>();
        for (net.minecraft.nbt.Tag raw : tag.getList("Capture", net.minecraft.nbt.Tag.TAG_STRING)) {
            Segment segment = SegmentStore.parse(((net.minecraft.nbt.StringTag) raw).getAsString());
            if (segment != null) {
                parsed.add(segment);
            }
        }
        capture = java.util.List.copyOf(parsed);
        captureAt = Math.max(0L, tag.getLong("CaptureAt"));
        capturedBytes = Math.max(0L, tag.getLong("CapturedBytes"));
        captureChoice = Math.max(0, tag.getInt("CaptureChoice"));
    }

    private static BigInteger mask(BigInteger value, int bits) {
        return value.and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
    }

    public Direction inputFace() {
        return inputFace;
    }

    public void cycleInputFace() {
        inputFace = Direction.values()[(inputFace.ordinal() + 1) % Direction.values().length];
        lastWord = BigInteger.ZERO;
        setChanged();
        if (level != null && !level.isClientSide) {
            CableNetwork.bump(level);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    public int wordsDelivered() {
        return delivered;
    }

    public BigInteger lastWord() {
        return lastWord;
    }

    /** Faces the source on its own side only, mirroring the output controller. */
    @Nullable
    public BigInteger emittedValueForFace(int face, int cableBits) {
        Direction towards = towardsBound();
        if (towards == null || face != towards.ordinal()) {
            return null;
        }
        int bits = Math.min(BUS_BITS, cableBits);
        return mask(lastWord, bits);
    }

    /** Test seam: pushes one word at the bound device immediately. */
    public boolean debugPush(BlockPos target, BigInteger word) {
        if (!bind(target) || level == null) {
            return false;
        }
        BlockEntity sink = level.getBlockEntity(target);
        if (!(sink instanceof BusSink busSink)) {
            return false;
        }
        lastWord = word;
        captureWord(level, word);
        busSink.acceptBusWord(mask(word, busSink.busBits()));
        delivered++;
        return true;
    }
}
