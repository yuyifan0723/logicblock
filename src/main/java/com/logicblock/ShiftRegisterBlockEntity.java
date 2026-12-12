package com.logicblock;

import java.math.BigInteger;
import java.util.ArrayDeque;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Shift register: the fast storage element that sits between a processor and the slow memory
 * bank. The 128-bit duplex cable is split into two independent 64-bit lines, so a command and
 * the result of the previous command travel in the same tick.
 *
 * Uplink, one frame per tick at 20 Hz:
 *   63-60 op, 59-55 slot, 54-31 address or immediate, 30-24 flags, 23-0 reserved.
 *   op: 0 NOP, 1 READ, 2 WRITE, 3 SHIFT, 4 LOAD, 5 STORE, 6 STATUS.
 *   flags: 0 wide, 1 shift right, 3-2 shift mode (logical, arithmetic, rotate), 4 serial.
 * A WRITE is followed on the next tick by a frame that is the bare 64-bit data.
 *
 * Downlink:
 *   63-60 status, 59-55 slot, 54-48 flags, 47-0 data, or the whole 64 bits when wide. A status
 *   of zero means the line is quiet. Reads answer two ticks after the command, a write
 *   acknowledges one tick after its data frame and a shift one tick after the command.
 *
 * The cache is 32 slots of 64 bits. READ, WRITE and SHIFT touch it directly, while LOAD and
 * STORE only mark the slot and queue a request. The background DMA puts one 32-bit transaction
 * on the memory bus every four ticks and keeps up to four reads in flight, so a 64-bit slot
 * moves in two transactions and the front end never waits for the 5 Hz bank.
 */
public class ShiftRegisterBlockEntity extends BlockEntity implements BusSink, Clocked {
    public static final int SLOT_BYTES = 8;
    public static final int MAX_SLOTS = 32;
    public static final int BUS_BITS = 64;
    public static final int MEMORY_BITS = 32;
    public static final int DMA_TICKS = 4; // one 32-bit transaction every four ticks
    public static final int READ_TICKS = 2;
    /** Extra beats a read waits past the bank's own latency before the answer is taken. */
    public static final int LOAD_SETTLE_BEATS = 2;
    public static final int WRITE_TICKS = 2;
    public static final int SHIFT_TICKS = 1;
    public static final int RESPONSE_LIMIT = 8;
    public static final int DMA_QUEUE_LIMIT = 32;

    public static final int OP_NOP = 0;
    public static final int OP_READ = 1;
    public static final int OP_WRITE = 2;
    public static final int OP_SHIFT = 3;
    public static final int OP_LOAD = 4;
    public static final int OP_STORE = 5;
    public static final int OP_STATUS = 6;

    public static final int ST_NONE = 0;
    public static final int ST_OK = 1;
    public static final int ST_BUSY = 2;
    public static final int ST_BAD = 3;

    public static final int FLAG_WIDE = 1;
    public static final int FLAG_RIGHT = 2;
    public static final int FLAG_SERIAL = 16;

    private static final BigInteger MASK64 = BigInteger.ONE.shiftLeft(BUS_BITS).subtract(BigInteger.ONE);

    /** One queued memory word: a slot, where to read or write it and which half it fills. */
    private record Dma(int slot, int address, boolean load, int half, long value, int releaseBeat) {
    }

    private record Response(int dueTick, long word) {
    }

    private byte[] data = new byte[slotsFromSettings() * SLOT_BYTES];
    private int validMask;
    private int dirtyMask;
    private int busyMask;
    private int mappedMask;
    private final int[] slotAddress = new int[MAX_SLOTS];

    private int tickCount;
    private final StorageClock clock = new StorageClock(1);
    private final ClockLine clockLine = new ClockLine();
    private int dmaBeat;
    private int strobe;
    private BigInteger outputWord = BigInteger.ZERO;
    private BigInteger memoryWord = BigInteger.ZERO;
    private BigInteger lastPublishedOut = BigInteger.ZERO;
    private BigInteger lastPublishedBus = BigInteger.ZERO;
    private int lastPublishedValid;
    private int lastPublishedDirty;
    private int lastPublishedBusy;

    private Direction upFace = Direction.WEST;
    private Direction downFace = Direction.EAST;
    private Direction busOutFace = Direction.SOUTH;
    private Direction busInFace = Direction.NORTH;

    private final ArrayDeque<Response> responses = new ArrayDeque<>();
    private final ArrayDeque<Dma> dmaQueue = new ArrayDeque<>();
    private final ArrayDeque<Dma> dmaInFlight = new ArrayDeque<>();
    private int awaitingSlot = -1;
    private int awaitingTick;
    private long pendingStoreData = NO_STORE;
    private int serialSlot = -1;
    private int serialFlags;
    private int droppedResponses;

    private static final long NO_STORE = Long.MIN_VALUE;

    /**
     * The face this machine takes its clock from, or null when no clock line is plugged in. Machines no longer
     * keep their own tempo: they step when the line on this face changes, which is what makes two stores in one
     * circuit move together instead of each counting its own ticks.
     */
    @javax.annotation.Nullable
    private net.minecraft.core.Direction clockFace;

    @Override
    @javax.annotation.Nullable
    public net.minecraft.core.Direction clockFace() {
        return clockFace;
    }

    @Override
    public boolean isClockFace(net.minecraft.core.Direction face) {
        return clockFace == face;
    }

    @Override
    public void setClockFace(@javax.annotation.Nullable net.minecraft.core.Direction face) {
        this.clockFace = face;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    public ShiftRegisterBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.SHIFT_REGISTER_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, ShiftRegisterBlockEntity register) {
        register.tick();
    }

    private void tick() {
        if (level == null || level.isClientSide) {
            return;
        }
        boolean ready = clockFace() != null
                ? clockLine.step(level, worldPosition, clockFace())
                : clock.tick();
        if (!ready) {
            return;
        }
        beat(readWordAt(upFace, BUS_BITS), readWordAt(busInFace, MEMORY_BITS));
    }

    /**
     * One tick of the register. Kept separate from the level reads so the protocol can be driven
     * frame by frame in tests and so a cable delay never changes what a frame means.
     */
    void beat(BigInteger uplink, BigInteger bankAnswer) {
        tickCount++;
        dmaStep(bankAnswer);

        long frame = mask(uplink, BUS_BITS).longValue();
        if (awaitingSlot >= 0) {
            if (awaitingTick == tickCount) {
                commitWrite(frame);
            } else {
                awaitingSlot = -1;
            }
        } else {
            decode(frame);
        }

        if (serialSlot >= 0) {
            setSlotValue(serialSlot, shift(slotValue(serialSlot), 1, serialFlags));
            validMask |= 1 << serialSlot;
            dirtyMask |= 1 << serialSlot;
        }
        release();
        publish();
    }

    private void decode(long frame) {
        int op = (int) (frame >>> 60) & 0xF;
        if (op == OP_NOP) {
            return;
        }
        int slot = (int) (frame >>> 55) & 0x1F;
        int immediate = (int) ((frame >>> 31) & 0xFFFFFFL);
        int flags = (int) ((frame >>> 24) & 0x7F);
        if (op != OP_STATUS && slot >= slotCount()) {
            respond(tickCount + SHIFT_TICKS, ST_BAD, slot, flags, 0L);
            return;
        }
        switch (op) {
            case OP_READ -> {
                if (isBusy(slot)) {
                    respond(tickCount + READ_TICKS, ST_BUSY, slot, flags, 0L);
                } else {
                    respond(tickCount + READ_TICKS, ST_OK, slot, flags, slotValue(slot));
                }
            }
            case OP_WRITE -> {
                awaitingSlot = slot;
                awaitingTick = tickCount + 1;
            }
            case OP_SHIFT -> {
                if ((flags & FLAG_SERIAL) != 0) {
                    if (immediate == 0) {
                        serialSlot = -1;
                    } else {
                        serialSlot = slot;
                        serialFlags = flags;
                    }
                    respond(tickCount + SHIFT_TICKS, ST_OK, slot, flags, slotValue(slot));
                } else {
                    long moved = shift(slotValue(slot), Math.min(64, immediate), flags);
                    setSlotValue(slot, moved);
                    validMask |= 1 << slot;
                    dirtyMask |= 1 << slot;
                    respond(tickCount + SHIFT_TICKS, ST_OK, slot, flags, moved);
                }
            }
            case OP_LOAD -> queue(slot, immediate & ~0x7, true, flags);
            case OP_STORE -> queue(slot, immediate & ~0x7, false, flags);
            case OP_STATUS -> {
                int statusFlags = (dmaInFlight.isEmpty() ? 0 : 1) | (awaitingSlot >= 0 ? 2 : 0)
                        | (serialSlot >= 0 ? 4 : 0);
                respond(tickCount + SHIFT_TICKS, ST_OK, dmaQueue.size(), statusFlags,
                        dirtyMask & 0xFFFFFFFFFFFFL);
            }
            default -> respond(tickCount + SHIFT_TICKS, ST_BAD, slot, flags, 0L);
        }
    }

    /** LOAD and STORE only queue work: the slot is marked and the DMA drains it at bus speed. */
    private void queue(int slot, int address, boolean load, int flags) {
        if (isBusy(slot) && load) {
            respond(tickCount + SHIFT_TICKS, ST_BUSY, slot, flags, 0L);
            return;
        }
        if (dmaQueue.size() + dmaInFlight.size() + 2 > DMA_QUEUE_LIMIT) {
            respond(tickCount + SHIFT_TICKS, ST_BAD, slot, flags, 0L);
            return;
        }
        slotAddress[slot] = address;
        mappedMask |= 1 << slot;
        if (load) {
            busyMask |= 1 << slot;
            dmaQueue.add(new Dma(slot, address, true, 0, 0L, 0));
            dmaQueue.add(new Dma(slot, address + 4, true, 1, 0L, 0));
            // The line reports a miss now; the slot is valid once the two words land.
            respond(tickCount + SHIFT_TICKS, ST_BUSY, slot, flags, 0L);
        } else {
            dirtyMask |= 1 << slot;
            long value = slotValue(slot);
            dmaQueue.add(new Dma(slot, address, false, 0, value & 0xFFFFFFFFL, 0));
            dmaQueue.add(new Dma(slot, address + 4, false, 1, value >>> 32, 0));
            respond(tickCount + SHIFT_TICKS, ST_OK, slot, flags, 0L);
        }
    }

    private void commitWrite(long value) {
        int slot = awaitingSlot;
        awaitingSlot = -1;
        setSlotValue(slot, value);
        validMask |= 1 << slot;
        dirtyMask |= 1 << slot;
        respond(tickCount + SHIFT_TICKS, ST_OK, slot, 0, value & 0xFFFFFFFFFFFFL);
    }

    /** Shifts one 64-bit slot left or right, logically, arithmetically or rotated. */
    private static long shift(long value, int amount, int flags) {
        int n = amount & 0x3F;
        if (amount > 64) {
            n = 64;
        }
        boolean right = (flags & FLAG_RIGHT) != 0;
        int mode = (flags >>> 2) & 3;
        if (n == 0) {
            return value;
        }
        if (mode == 2 || (mode == 3)) {
            return right ? Long.rotateRight(value, n) : Long.rotateLeft(value, n);
        }
        if (right) {
            long moved = value >>> n;
            // Arithmetic keeps the sign bit, which is the top bit of the 64-bit slot.
            return mode == 1 && value < 0 ? moved | (-1L << (64 - n)) : moved;
        }
        return value << n;
    }

    /** One memory-bus beat every four ticks: retire answers, then present at most one word. */
    private void dmaStep(BigInteger bankAnswer) {
        if (tickCount % DMA_TICKS != 0) {
            return;
        }
        dmaBeat++;
        while (!dmaInFlight.isEmpty() && dmaInFlight.peekFirst().releaseBeat() <= dmaBeat) {
            Dma done = dmaInFlight.pollFirst();
            if (done.load()) {
                long word = mask(bankAnswer, MEMORY_BITS).longValue() & 0xFFFFFFFFL;
                setSlotHalf(done.slot(), done.half(), word);
                if (done.half() == 1) {
                    validMask |= 1 << done.slot();
                    busyMask &= ~(1 << done.slot());
                    dirtyMask &= ~(1 << done.slot());
                }
            } else {
                dirtyMask &= ~(1 << done.slot());
            }
        }

        if (dmaQueue.isEmpty() && pendingStoreData == NO_STORE && dmaInFlight.isEmpty()) {
            scheduleWriteback();
        }
        if (pendingStoreData != NO_STORE) {
            memoryWord = MemoryBankBlockEntity.dataWord((int) pendingStoreData);
            pendingStoreData = NO_STORE;
        } else if (!dmaInFlight.isEmpty()) {
            // One transaction at a time. The bank runs on its own five hertz clock, so the answer to a
            // read can land a beat or two after the command; issuing the next request while one is still
            // outstanding would pair an answer with the wrong half of a slot.
            strobe ^= 1;
            memoryWord = MemoryBankBlockEntity.command(
                    MemoryBankBlockEntity.OPCODE_NOP, 0, true, strobe);
        } else if (!dmaQueue.isEmpty()) {
            Dma next = dmaQueue.pollFirst();
            strobe ^= 1;
            if (next.load()) {
                memoryWord = MemoryBankBlockEntity.command(
                        MemoryBankBlockEntity.OPCODE_READ, next.address(), true, strobe);
                // The bank needs a cycle to accept the read and then its own read latency, all measured in
                // its three tick cycles, so the answer is claimed a couple of beats later than a bare
                // latency count would suggest.
                dmaInFlight.add(new Dma(next.slot(), next.address(), true, next.half(), 0L,
                        dmaBeat + MemoryBankBlockEntity.READ_LATENCY_CYCLES + LOAD_SETTLE_BEATS));
            } else {
                memoryWord = MemoryBankBlockEntity.command(
                        MemoryBankBlockEntity.OPCODE_WRITE, next.address(), true, strobe);
                pendingStoreData = next.value();
                dmaInFlight.add(new Dma(next.slot(), next.address(), false, next.half(), 0L, dmaBeat + 1));
            }
        } else if (!dmaInFlight.isEmpty() || pendingStoreData != NO_STORE) {
            // The pipeline still has to advance while the register waits for an answer.
            strobe ^= 1;
            memoryWord = MemoryBankBlockEntity.command(
                    MemoryBankBlockEntity.OPCODE_NOP, 0, true, strobe);
        } else {
            memoryWord = BigInteger.ZERO;
        }
    }

    /** Presents the oldest response whose latency has elapsed, one word per tick. */
    private void release() {
        Response next = responses.peekFirst();
        if (next != null && next.dueTick() <= tickCount) {
            responses.pollFirst();
            outputWord = mask(BigInteger.valueOf(next.word()), BUS_BITS);
        } else if (serialSlot >= 0) {
            outputWord = mask(BigInteger.valueOf(slotValue(serialSlot)), BUS_BITS);
        } else {
            outputWord = BigInteger.ZERO;
        }
    }

    private void respond(int dueTick, int status, int slot, int flags, long data) {
        long word = (flags & FLAG_WIDE) != 0 ? data : responseWord(status, slot, flags, data).longValue();
        if (responses.size() >= RESPONSE_LIMIT) {
            droppedResponses++;
            return;
        }
        responses.addLast(new Response(dueTick, word));
    }

    /** Background writeback: a dirty slot with a known address is stored without a command. */
    private void scheduleWriteback() {
        for (int slot = 0; slot < slotCount(); slot++) {
            int bit = 1 << slot;
            if ((dirtyMask & bit) != 0 && (mappedMask & bit) != 0 && !isBusy(slot)) {
                long value = slotValue(slot);
                int address = slotAddress[slot] & ~0x7;
                dmaQueue.add(new Dma(slot, address, false, 0, value & 0xFFFFFFFFL, 0));
                dmaQueue.add(new Dma(slot, address + 4, false, 1, value >>> 32, 0));
                return;
            }
        }
    }

    /** Operator emergency stop: nothing in flight, nothing queued, the bus goes quiet. */
    public void halt() {
        dmaQueue.clear();
        dmaInFlight.clear();
        responses.clear();
        awaitingSlot = -1;
        serialSlot = -1;
        pendingStoreData = NO_STORE;
        busyMask = 0;
        memoryWord = BigInteger.ZERO;
        onConfigurationChanged();
    }

    private boolean isBusy(int slot) {
        return (busyMask & (1 << slot)) != 0;
    }

    private long slotValue(int slot) {
        long value = 0L;
        for (int i = 0; i < SLOT_BYTES; i++) {
            int at = slot * SLOT_BYTES + i;
            if (at < data.length) {
                value |= (data[at] & 0xFFL) << (8 * i);
            }
        }
        return value;
    }

    private void setSlotValue(int slot, long value) {
        for (int i = 0; i < SLOT_BYTES; i++) {
            int at = slot * SLOT_BYTES + i;
            if (at < data.length) {
                data[at] = (byte) (value >>> (8 * i));
            }
        }
        setChanged();
    }

    private void setSlotHalf(int slot, int half, long value) {
        int base = slot * SLOT_BYTES + half * 4;
        for (int i = 0; i < 4; i++) {
            if (base + i < data.length) {
                data[base + i] = (byte) (value >>> (8 * i));
            }
        }
        setChanged();
    }

    private int slotCount() {
        return Math.max(1, data.length / SLOT_BYTES);
    }

    /** Slots the operator setting asks for, clamped to what a 5-bit slot field can name. */
    private static int slotsFromSettings() {
        return Math.max(1, Math.min(MAX_SLOTS, StorageSettings.registerCapacityBits() / (SLOT_BYTES * 8)));
    }

    private BigInteger readWordAt(Direction face, int bits) {
        if (level == null) {
            return BigInteger.ZERO;
        }
        BigInteger machine = CableNetwork.machineValueAt(level, worldPosition, face, bits);
        if (machine != null) {
            return mask(machine, bits);
        }
        return mask(BigInteger.valueOf(level.getSignal(worldPosition.relative(face), face)), bits);
    }

    private static BigInteger mask(BigInteger value, int bits) {
        if (value.signum() < 0) {
            return value.and(MASK64).and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
        }
        return value.and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
    }

    private void publish() {
        if (level == null || level.isClientSide) {
            return;
        }
        if (outputWord.equals(lastPublishedOut) && memoryWord.equals(lastPublishedBus)
                && validMask == lastPublishedValid && dirtyMask == lastPublishedDirty
                && busyMask == lastPublishedBusy) {
            return;
        }
        lastPublishedOut = outputWord;
        lastPublishedBus = memoryWord;
        lastPublishedValid = validMask;
        lastPublishedDirty = dirtyMask;
        lastPublishedBusy = busyMask;
        setChanged();
        level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        CableNetwork.bump(level);
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /** Uplink command frame: op, slot, address or immediate, flags. */
    public static BigInteger frame(int op, int slot, int addressOrImmediate, int flags) {
        long value = ((long) (op & 0xF) << 60) | ((long) (slot & 0x1F) << 55)
                | (((long) addressOrImmediate & 0xFFFFFFL) << 31) | ((long) (flags & 0x7F) << 24);
        return BigInteger.valueOf(value);
    }

    /** Downlink response frame: status, slot, flags and 48 bits of data. */
    public static BigInteger responseWord(int status, int slot, int flags, long data) {
        long value = ((long) (status & 0xF) << 60) | ((long) (slot & 0x1F) << 55)
                | ((long) (flags & 0x7F) << 48) | (data & 0xFFFFFFFFFFFFL);
        return BigInteger.valueOf(value);
    }

    /** A wide downlink frame carries the whole 64-bit value and leaves status to the timing. */
    public static BigInteger wideResponse(long value) {
        return mask(BigInteger.valueOf(value), BUS_BITS);
    }

    public BigInteger outputWord() {
        return outputWord;
    }

    /** Frames taken so far, which is also the processor's clock for response latency. */
    public int currentTick() {
        return tickCount;
    }

    @Override
    public int busBits() {
        return BUS_BITS;
    }

    /** An input controller delivers a frame here instead of onto the uplink face. */
    @Override
    public void acceptBusWord(BigInteger uplink) {
        beat(uplink, level == null ? BigInteger.ZERO : readWordAt(busInFace, MEMORY_BITS));
    }

    /**
     * Load bytes into the cache, wrapping over its extent the way a masked address does. This is how a
     * disk rack refills video memory: the register is the fast end, the disk is never read per frame.
     */
    public int loadWindow(byte[] bytes, int at) {
        if (bytes == null || bytes.length == 0 || data.length == 0) {
            return 0;
        }
        int span = data.length;
        for (int index = 0; index < bytes.length; index++) {
            writeByte(Math.floorMod(at + index, span), bytes[index] & 0xFF);
        }
        return bytes.length;
    }

    /** Bytes from the cache, addressed the way the hex editor shows them. */
    public byte[] range(long from, int length) {
        byte[] out = new byte[Math.max(0, Math.min(length, SegmentStore.MAX_REQUEST_BYTES))];
        int base = (int) Math.max(0L, Math.min(data.length, from));
        System.arraycopy(data, base, out, 0, Math.min(out.length, data.length - base));
        return out;
    }

    /** A copy of the slot cache for the hex view; it is at most 256 bytes. */
    public byte[] storageBytes() {
        return data.clone();
    }

    public StorageClock clock() {
        return clock;
    }

    /** Which slot owns a byte offset, or -1 outside the cache. */
    public int slotAtByte(int offset) {
        return offset >= 0 && offset < data.length ? offset / SLOT_BYTES : -1;
    }

    /** The 32-bit word the memory DMA presents to the bank this tick. */
    public BigInteger busCommand() {
        return memoryWord.signum() == 0 ? null : memoryWord;
    }

    /** Value driven onto a cable touching {@code face}: downlink or memory command. */
    @Nullable
    public BigInteger emittedValueForFace(int face, int cableBits) {
        Direction direction = Direction.values()[face];
        if (direction == downFace) {
            return mask(outputWord, Math.min(BUS_BITS, cableBits));
        }
        if (direction == busOutFace) {
            return mask(memoryWord, Math.min(MEMORY_BITS, cableBits));
        }
        return null;
    }

    public int getFaceStrength(int face) {
        BigInteger word = Direction.values()[face] == downFace ? outputWord
                : Direction.values()[face] == busOutFace ? memoryWord : BigInteger.ZERO;
        return word.intValue() & 15;
    }

    public Direction upFace() {
        return upFace;
    }

    public Direction downFace() {
        return downFace;
    }

    public Direction busOutFace() {
        return busOutFace;
    }

    public Direction busInFace() {
        return busInFace;
    }

    public void cycleUpFace() {
        upFace = nextFace(upFace);
        onConfigurationChanged();
    }

    public void cycleDownFace() {
        downFace = nextFace(downFace);
        onConfigurationChanged();
    }

    public void cycleBusOutFace() {
        busOutFace = nextFace(busOutFace);
        onConfigurationChanged();
    }

    public void cycleBusInFace() {
        busInFace = nextFace(busInFace);
        onConfigurationChanged();
    }

    private static Direction nextFace(Direction face) {
        return Direction.values()[(face.ordinal() + 1) % Direction.values().length];
    }

    public void onConfigurationChanged() {
        setChanged();
        if (level != null && !level.isClientSide) {
            CableNetwork.bump(level);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public int capacityBytes() {
        return data.length;
    }

    public int readByte(int address) {
        return address >= 0 && address < data.length ? data[address] & 0xFF : -1;
    }

    public void writeByte(int address, int value) {
        if (address >= 0 && address < data.length) {
            data[address] = (byte) (value & 0xFF);
            dirtyMask |= 1 << (address / SLOT_BYTES);
            validMask |= 1 << (address / SLOT_BYTES);
            setChanged();
        }
    }

    public long slotValueOf(int slot) {
        return slot >= 0 && slot < slotCount() ? slotValue(slot) : 0L;
    }

    public boolean slotValid(int slot) {
        return (validMask & (1 << slot)) != 0;
    }

    public boolean slotDirty(int slot) {
        return (dirtyMask & (1 << slot)) != 0;
    }

    public boolean slotBusy(int slot) {
        return isBusy(slot);
    }

    public int dmaQueueDepth() {
        return dmaQueue.size();
    }

    public int dmaInFlightDepth() {
        return dmaInFlight.size();
    }

    public int droppedResponseCount() {
        return droppedResponses;
    }

    /** Applies the operator configured capacity, clamped to the 32 slots the frame can name. */
    public void resize(int bits) {
        int bytes = Math.max(SLOT_BYTES, Math.min(MAX_SLOTS * SLOT_BYTES, bits / 8));
        if (bytes == data.length) {
            return;
        }
        byte[] resized = new byte[bytes];
        System.arraycopy(data, 0, resized, 0, Math.min(data.length, bytes));
        data = resized;
        int allowed = bytes / SLOT_BYTES;
        validMask &= (1 << allowed) - 1;
        dirtyMask &= (1 << allowed) - 1;
        busyMask &= (1 << allowed) - 1;
        mappedMask &= (1 << allowed) - 1;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ClockFaceTag.write(tag, clockFace);
        tag.putByteArray("Data", data);
        tag.putInt("Valid", validMask);
        tag.putInt("Dirty", dirtyMask);
        tag.putInt("Busy", busyMask);
        tag.putInt("Mapped", mappedMask);
        tag.putIntArray("SlotAddress", slotAddress);
        tag.putInt("Tick", tickCount);
        tag.putInt("ClockDivider", clock.divider());
        tag.putBoolean("ClockPaused", clock.paused());
        tag.putInt("DmaBeat", dmaBeat);
        tag.putInt("Strobe", strobe);
        tag.putByteArray("Output", outputWord.toByteArray());
        tag.putByteArray("Memory", memoryWord.toByteArray());
        tag.putInt("AwaitingSlot", awaitingSlot);
        tag.putInt("AwaitingTick", awaitingTick);
        tag.putLong("PendingStore", pendingStoreData);
        tag.putInt("SerialSlot", serialSlot);
        tag.putInt("SerialFlags", serialFlags);
        tag.putInt("Dropped", droppedResponses);
        tag.putInt("UpFace", upFace.ordinal());
        tag.putInt("DownFace", downFace.ordinal());
        tag.putInt("BusOutFace", busOutFace.ordinal());
        tag.putInt("BusInFace", busInFace.ordinal());
        ListTag pending = new ListTag();
        for (Response response : responses) {
            CompoundTag entry = new CompoundTag();
            entry.putInt("Due", response.dueTick());
            entry.putLong("Word", response.word());
            pending.add(entry);
        }
        tag.put("Responses", pending);
        tag.put("DmaQueue", writeOps(dmaQueue));
        tag.put("DmaInFlight", writeOps(dmaInFlight));
    }

    private ListTag writeOps(ArrayDeque<Dma> ops) {
        ListTag list = new ListTag();
        for (Dma op : ops) {
            CompoundTag entry = new CompoundTag();
            entry.putInt("Slot", op.slot());
            entry.putInt("Address", op.address());
            entry.putBoolean("Load", op.load());
            entry.putInt("Half", op.half());
            entry.putLong("Value", op.value());
            entry.putInt("Release", op.releaseBeat());
            list.add(entry);
        }
        return list;
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        clockFace = ClockFaceTag.read(tag);
        byte[] stored = tag.getByteArray("Data");
        data = stored.length == 0 ? new byte[slotCount() * SLOT_BYTES] : stored;
        validMask = tag.getInt("Valid");
        dirtyMask = tag.getInt("Dirty");
        busyMask = tag.getInt("Busy");
        mappedMask = tag.getInt("Mapped");
        int[] addresses = tag.getIntArray("SlotAddress");
        for (int i = 0; i < Math.min(addresses.length, slotAddress.length); i++) {
            slotAddress[i] = addresses[i];
        }
        tickCount = tag.getInt("Tick");
        clock.setDivider(tag.contains("ClockDivider") ? tag.getInt("ClockDivider") : 1);
        clock.setPaused(tag.getBoolean("ClockPaused"));
        dmaBeat = tag.getInt("DmaBeat");
        strobe = tag.getInt("Strobe");
        awaitingSlot = tag.contains("AwaitingSlot") ? tag.getInt("AwaitingSlot") : -1;
        awaitingTick = tag.getInt("AwaitingTick");
        pendingStoreData = tag.contains("PendingStore") ? tag.getLong("PendingStore") : NO_STORE;
        serialSlot = tag.contains("SerialSlot") ? tag.getInt("SerialSlot") : -1;
        serialFlags = tag.getInt("SerialFlags");
        droppedResponses = tag.getInt("Dropped");
        upFace = Direction.values()[clampFace(tag.getInt("UpFace"))];
        downFace = Direction.values()[clampFace(tag.getInt("DownFace"))];
        busOutFace = Direction.values()[clampFace(tag.getInt("BusOutFace"))];
        busInFace = Direction.values()[clampFace(tag.getInt("BusInFace"))];
        outputWord = readWord(tag, "Output");
        memoryWord = readWord(tag, "Memory");
        responses.clear();
        for (Tag entry : tag.getList("Responses", Tag.TAG_COMPOUND)) {
            CompoundTag record = (CompoundTag) entry;
            responses.addLast(new Response(record.getInt("Due"), record.getLong("Word")));
        }
        readOps(tag.getList("DmaQueue", Tag.TAG_COMPOUND), dmaQueue);
        readOps(tag.getList("DmaInFlight", Tag.TAG_COMPOUND), dmaInFlight);
    }

    private static BigInteger readWord(CompoundTag tag, String key) {
        byte[] bytes = tag.getByteArray(key);
        return bytes.length == 0 ? BigInteger.ZERO : new BigInteger(bytes);
    }

    private static void readOps(ListTag list, ArrayDeque<Dma> target) {
        target.clear();
        for (Tag entry : list) {
            CompoundTag record = (CompoundTag) entry;
            target.addLast(new Dma(record.getInt("Slot"), record.getInt("Address"),
                    record.getBoolean("Load"), record.getInt("Half"), record.getLong("Value"),
                    record.getInt("Release")));
        }
    }

    private static int clampFace(int value) {
        return value >= 0 && value < Direction.values().length ? value : 0;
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

    /** First bytes of storage, for tests and operator inspection. */
    public int[] debugSnapshot() {
        int[] snapshot = new int[Math.min(data.length, 16)];
        for (int i = 0; i < snapshot.length; i++) {
            snapshot[i] = data[i] & 0xFF;
        }
        return snapshot;
    }
}
