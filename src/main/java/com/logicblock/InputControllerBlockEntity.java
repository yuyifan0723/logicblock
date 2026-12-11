package com.logicblock;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * Input controller: reads a sixty four bit word off its own input face and hands it to a bound
 * device up to ten blocks away. This is how a keyboard or a terminal in one room feeds a register
 * in another without cabling the whole bus between them.
 */
public class InputControllerBlockEntity extends ControllerBlockEntity {
    public static final int BUS_BITS = 64;

    /** Where the word comes from: the face, or a vanilla item drop the operator pointed at. */
    public static final int SOURCE_BUS = 0;
    public static final int SOURCE_ITEM_COUNT = 1;
    public static final int SOURCE_ITEM_TEXT = 2;
    /** An item identifier is a label, not a stream, so it is written where the name still fits. */
    public static final int MAX_LABEL_BYTES = 64;

    private Direction inputFace = Direction.WEST;
    private BigInteger lastWord = BigInteger.ZERO;
    private int delivered;
    /** Where an input writes to, which is the design's other half of shared storage. */
    private java.util.List<Segment> capture = java.util.List.of();

    /** The blocks this controller was pointed at while linking, in the order they were attached. */
    private final java.util.List<BlockPos> attached = new java.util.ArrayList<>();

    /**
     * What the operator says the gathered word means. The devices this controller reads are the input, and this
     * is the output side of the same machine: a design turns the captured word into whatever the bus wants,
     * exactly like the rack and the bank use theirs.
     */
    private final MachineProgram.Slot program = new MachineProgram.Slot();
    private long captureAt;
    private long capturedBytes;
    private int captureChoice;
    private int sourceMode;
    @Nullable
    private UUID itemTarget;
    @Nullable
    private String lastLabel;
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
        if (sourceMode == SOURCE_ITEM_TEXT) {
            writeItemLabel(level);
            return;
        }
        BigInteger word = sourceMode == SOURCE_ITEM_COUNT ? itemCount(level) : readInput(level);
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

    /**
     * The other input the design names: a vanilla item, read as a number or as text. This is the same
     * thing Create's display linker does with a drop, and it is what lets a machine report what it just
     * made without anyone wiring a bus to the block that made it.
     */
    private BigInteger itemCount(Level level) {
        ItemStack stack = trackedStack(level);
        return stack.isEmpty() ? BigInteger.ZERO : BigInteger.valueOf(stack.getCount());
    }

    /** The item's registry identifier, written once into the capture region as a label. */
    private void writeItemLabel(Level level) {
        ItemStack stack = trackedStack(level);
        String label = stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (label.equals(lastLabel) || capture.isEmpty()) {
            return;
        }
        lastLabel = label;
        byte[] raw = label.getBytes(StandardCharsets.UTF_8);
        byte[] padded = new byte[Math.min(MAX_LABEL_BYTES, raw.length) + 1];
        System.arraycopy(raw, 0, padded, 0, padded.length - 1);
        if (SegmentStore.write(capture, 0L, padded) > 0L) {
            capturedBytes = Math.max(capturedBytes, padded.length);
            captureAt = padded.length;
            setChanged();
            refreshCapturedBanks(level);
        }
    }

    /** The tracked drop, or an empty stack when it was picked up and no new one is in reach. */
    private ItemStack trackedStack(Level level) {
        ItemEntity existing = trackedItem(level);
        return existing == null ? ItemStack.EMPTY : existing.getItem();
    }

    /**
     * The drop this controller is reading. A picked up or despawned item is replaced by the nearest one
     * still in reach, so a line that drops its output where the controller can see it keeps reporting.
     */
    @Nullable
    private ItemEntity trackedItem(Level level) {
        if (itemTarget != null && level instanceof net.minecraft.server.level.ServerLevel server
                && server.getEntity(itemTarget) instanceof ItemEntity stillThere
                && !stillThere.isRemoved()) {
            return stillThere;
        }
        ItemEntity nearest = nearestItem(level);
        itemTarget = nearest == null ? null : nearest.getUUID();
        return nearest;
    }

    @Nullable
    private ItemEntity nearestItem(Level level) {
        ItemEntity found = null;
        double best = Double.MAX_VALUE;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class,
                new AABB(worldPosition).inflate(RANGE))) {
            double distance = item.distanceToSqr(worldPosition.getX() + 0.5D, worldPosition.getY() + 0.5D,
                    worldPosition.getZ() + 0.5D);
            if (distance <= RANGE * RANGE && distance < best) {
                best = distance;
                found = item;
            }
        }
        return found;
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
    /**
     * A link adds the device under the cursor to the capture list rather than replacing it: the design has this
     * controller reading from several storages because one bank rarely holds a whole program, and the volume of
     * what it can reach is bounded by the same ten block radius every other binding uses.
     */
    @Override
    public boolean attachTo(BlockPos target) {
        if (level == null) {
            return false;
        }
        java.util.List<Segment> next = new java.util.ArrayList<>(capture);
        for (StorageBus.DeviceRef ref : StorageBus.devicesAt(level.getBlockEntity(target))) {
            Segment segment = StorageBus.segmentFor(ref);
            if (!next.contains(segment)) {
                next.add(segment);
            }
        }
        if (next.size() == capture.size()) {
            // Nothing to capture here. Fall back to the plain bind only for a machine that is a device at all,
            // so a bank with no sticks still shows up as attached rather than silently dropped.
            return level != null && DiagnosticView.isReadable(level.getBlockEntity(target))
                    && bind(target);
        }
        setCapture(next);
        if (!attached.contains(target)) {
            attached.add(target);
        }
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
        return true;
    }

    @Override
    public java.util.List<BlockPos> bindings() {
        return attached.isEmpty() ? super.bindings() : java.util.List.copyOf(attached);
    }

    @Override
    public void clearBinding() {
        attached.clear();
        setCapture(java.util.List.of());
        super.clearBinding();
        if (level != null) {
            setChanged();
        }
    }

    public void setCapture(java.util.List<Segment> segments) {
        capture = SegmentStore.normalise(segments);
        captureAt = 0L;
        lastLabel = null;
        setChanged();
    }

    public void clearCapture() {
        capture = java.util.List.of();
        captureAt = 0L;
        lastLabel = null;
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

    /** Installs the circuit in hand as this controller output transform. */
    public boolean installProgram(ItemStack stack) {
        if (!program.install(stack)) {
            return false;
        }
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
        return true;
    }

    public void clearProgram() {
        program.clear();
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    public String programLabel() {
        return program.label();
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
        tag.putInt("Source", sourceMode);
        if (itemTarget != null) {
            tag.putUUID("ItemTarget", itemTarget);
        }
        // The blocks the operator pointed at, so the panel can still name them after a reload: a segment knows
        // which store it writes to, not where the machine stands.
        int[] flat = new int[attached.size() * 3];
        for (int i = 0; i < attached.size(); i++) {
            BlockPos at = attached.get(i);
            flat[i * 3] = at.getX();
            flat[i * 3 + 1] = at.getY();
            flat[i * 3 + 2] = at.getZ();
        }
        tag.putIntArray("Attached", flat);
        program.save(tag);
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
        sourceMode = Math.max(0, Math.min(2, tag.getInt("Source")));
        itemTarget = tag.hasUUID("ItemTarget") ? tag.getUUID("ItemTarget") : null;
        lastLabel = null;
        program.load(tag);
        attached.clear();
        int[] flat = tag.getIntArray("Attached");
        for (int i = 0; i + 2 < flat.length; i += 3) {
            attached.add(new BlockPos(flat[i], flat[i + 1], flat[i + 2]));
        }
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

    /** Bus, then count, then text, then bus again. Returns the mode now in force. */
    public int cycleSource(Level level) {
        sourceMode = (sourceMode + 1) % 3;
        itemTarget = null;
        lastLabel = null;
        lastWord = BigInteger.ZERO;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
        return sourceMode;
    }

    public int sourceMode() {
        return sourceMode;
    }

    /** What the panel and the microscope show: the mode and whichever drop it is reading. */
    public String sourceLabel(Level level) {
        String mode = switch (sourceMode) {
            case SOURCE_ITEM_COUNT -> "count";
            case SOURCE_ITEM_TEXT -> "text";
            default -> "bus";
        };
        if (sourceMode == SOURCE_BUS) {
            return mode;
        }
        ItemStack stack = trackedStack(level);
        return stack.isEmpty() ? mode + " -"
                : mode + " " + BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath() + " x"
                        + stack.getCount();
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
        return mask(program.apply(lastWord), bits);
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
