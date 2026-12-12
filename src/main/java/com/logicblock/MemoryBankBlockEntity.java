package com.logicblock;

import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Memory bank on a 32-bit multiplexed bus.
 *
 * Word layout: 31-30 opcode (0 NOP, 1 READ, 2 WRITE, 3 REFRESH), 25 idle strobe, 24 enable,
 * 23-0 byte address in a 16 MB space. The top two address bits pick one of four sticks, so a
 * stick tops out at four megabytes.
 *
 * Every change of the input word is one bus cycle. A write commits on the following cycle,
 * whose word is the pure 32-bit payload, so the transaction is armed while the bank is enabled
 * and the data phase keeps all thirty-two bits. A read returns three cycles later, i.e. on the
 * fourth cycle, and several reads may be in flight at once so a pipelined master such as the
 * shift register's DMA sustains one word every four ticks. The bank releases its output when
 * the enable bit is low and no more than five cycles per second are accepted, so read and write
 * timing is fixed. Contents live in a file, never on the heap.
 */
public class MemoryBankBlockEntity extends BlockEntity implements Clocked {
    public static final int MAX_STICKS = 4;
    public static final int MAX_ADDRESS_SPACE = 16 * 1024 * 1024;
    public static final int MAX_STICK_BYTES = 4 * 1024 * 1024;
    public static final int MIN_TICKS_BETWEEN_CYCLES = 3; // five hertz, with a tick of wiring slack
    public static final int READ_LATENCY_CYCLES = 4;

    public static final int OPCODE_NOP = 0;
    public static final int OPCODE_READ = 1;
    public static final int OPCODE_WRITE = 2;
    public static final int OPCODE_REFRESH = 3;
    /**
     * Spare command bit that turns a write into a read modify write: the word after the value carries
     * the bit mask, so one bit of memory can be changed without a read back through the bus. This is the
     * bit select field the design sketch asked for, which does not fit in the thirty two bit word
     * alongside a full address.
     */
    public static final int BIT_MASK_PHASE = 26;

    private final List<ItemStack> sticks = new ArrayList<>();
    private UUID storeId = UUID.randomUUID();
    @Nullable
    private MemoryStore store;
    private int inputFace = Direction.WEST.ordinal();
    private int outputFace = Direction.EAST.ordinal();
    private BigInteger outputWord = BigInteger.ZERO;
    private BigInteger lastWord = BigInteger.ZERO;
    private int cooldown;
    private final StorageClock clock = new StorageClock(MIN_TICKS_BETWEEN_CYCLES);
    private final ClockLine clockLine = new ClockLine();
    /** The gate design that decides what a bus word means; its label is all the client needs. */
    private final MachineProgram.Slot program = new MachineProgram.Slot();
    private int viewOffset;
    private byte[] viewBytes = new byte[256];
    private int operations;
    private int refreshes;
    private int lastAddress = -1;
    private int pendingWriteAddress = -1;
    /** 0 idle, 1 awaiting a data word, 2 awaiting a data word that is followed by a mask, 3 awaiting a mask. */
    private int writePhase;
    private int pendingValue;
    private int cycleNumber;
    private int beats;
    /** Reads waiting for their answer cycle, oldest first; {@code releaseCycle} is absolute. */
    private final int[] readAddresses = new int[READ_LATENCY_CYCLES];
    private final int[] readRelease = new int[READ_LATENCY_CYCLES];
    private int outstandingReads;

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

    public MemoryBankBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.MEMORY_BANK_ENTITY.get(), pos, state);
        installDefaultSticks();
    }

    private void installDefaultSticks() {
        sticks.add(MemoryStickItem.withSize(StorageSettings.stickSizeBytes()));
        sticks.add(MemoryStickItem.withSize(StorageSettings.stickSizeBytes()));
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, MemoryBankBlockEntity bank) {
        bank.tick();
    }

    private void tick() {
        if (level == null || level.isClientSide) {
            return;
        }
        boolean clocked = clockFace() != null;
        if (!clocked && cooldown > 0) {
            cooldown--;
        }
        // With a clock line plugged in the line sets the beat and the internal divider is ignored; without one
        // the machine keeps counting ticks, which is what every existing build and save expects.
        boolean ready = clocked
                ? clockLine.step(level, worldPosition, clockFace())
                : clock.tick();
        if (!ready) {
            return;
        }
        // One beat per accepted step, whether or not the word moved: a clock line that beats against an
        // unchanged word is doing its job, and the microscope should be able to show it.
        beats++;
        BigInteger word = programmedWord(readInputWord());
        if (word.equals(lastWord)) {
            // An unchanged bus word is an idle beat, not a cycle.
            return;
        }
        if (!clocked && cooldown > 0) {
            // Faster than five hertz: the cycle is dropped so the pipeline never races.
            return;
        }
        lastWord = word;
        if (!clocked) {
            cooldown = MIN_TICKS_BETWEEN_CYCLES;
        }
        cycle(word);
    }

    /** One bus cycle: the controller presented a new word. */
    void cycle(BigInteger word) {
        cycleNumber++;
        int payload = word.and(BigInteger.valueOf(0xFFFFFFFFL)).intValue();
        if (writePhase == 1) {
            writeWord(pendingWriteAddress, payload);
            pendingWriteAddress = -1;
            writePhase = 0;
            drainReads();
            publish();
            return;
        }
        if (writePhase == 2) {
            // The value arrived; the mask is the next cycle, and until then nothing is committed.
            pendingValue = payload;
            writePhase = 3;
            drainReads();
            publish();
            return;
        }
        if (writePhase == 3) {
            int kept = readWord(pendingWriteAddress);
            writeWord(pendingWriteAddress, (kept & ~payload) | (pendingValue & payload));
            pendingWriteAddress = -1;
            pendingValue = 0;
            writePhase = 0;
            drainReads();
            publish();
            return;
        }
        if (!word.testBit(24)) {
            outstandingReads = 0;
            outputWord = BigInteger.ZERO;
            publish();
            return;
        }

        int opcode = word.shiftRight(30).intValue() & 0x3;
        int address = word.and(BigInteger.valueOf(0xFFFFFFL)).intValue();
        switch (opcode) {
            case OPCODE_READ -> {
                if (outstandingReads < READ_LATENCY_CYCLES) {
                    readAddresses[outstandingReads] = address;
                    readRelease[outstandingReads] = cycleNumber + READ_LATENCY_CYCLES - 1;
                    outstandingReads++;
                }
                lastAddress = address;
            }
            case OPCODE_WRITE -> {
                pendingWriteAddress = address;
                writePhase = word.testBit(BIT_MASK_PHASE) ? 2 : 1;
                lastAddress = address;
            }
            case OPCODE_REFRESH -> refreshes++;
            default -> {
                // NOP: the bus is idle.
            }
        }
        drainReads();
        publish();
    }

    /** Drives the answer of every read whose release cycle has arrived, keeping the newest. */
    private void drainReads() {
        int released = 0;
        while (outstandingReads > 0 && readRelease[0] <= cycleNumber) {
            outputWord = BigInteger.valueOf(readWord(readAddresses[0]) & 0xFFFFFFFFL);
            operations++;
            released++;
            for (int i = 0; i < outstandingReads - 1; i++) {
                readAddresses[i] = readAddresses[i + 1];
                readRelease[i] = readRelease[i + 1];
            }
            outstandingReads--;
        }
        if (released > 1) {
            LogicBlockMod.LOGGER.warn("Memory bank at {} released {} reads in one cycle", worldPosition, released);
        }
    }

    /** The top two address bits pick a stick, the low 22 address a byte inside it. */
    private int globalAddress(int wordAddress) {
        int stickSelect = (wordAddress >> 22) & 0x3;
        int offset = wordAddress & 0x3FFFFF;
        if (stickSelect >= sticks.size()) {
            return -1;
        }
        int stickSize = Math.min(MAX_STICK_BYTES, MemoryStickItem.getSizeBytes(sticks.get(stickSelect)));
        if (offset + 3 >= stickSize) {
            return -1;
        }
        return baseOf(stickSelect) + offset;
    }

    private int readWord(int wordAddress) {
        int address = globalAddress(wordAddress);
        if (address < 0) {
            return 0;
        }
        try {
            MemoryStore memory = store();
            return (memory.readByte(address) & 0xFF)
                    | ((memory.readByte(address + 1) & 0xFF) << 8)
                    | ((memory.readByte(address + 2) & 0xFF) << 16)
                    | ((memory.readByte(address + 3) & 0xFF) << 24);
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Memory bank at {} could not read", worldPosition, e);
            return 0;
        }
    }

    private void writeWord(int wordAddress, int value) {
        int address = globalAddress(wordAddress);
        if (address < 0) {
            return;
        }
        try {
            MemoryStore memory = store();
            for (int i = 0; i < 4; i++) {
                memory.writeByte(address + i, (value >> (8 * i)) & 0xFF);
            }
            memory.flush();
            operations++;
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Memory bank at {} could not write", worldPosition, e);
        }
    }

    private BigInteger readInputWord() {
        Direction direction = Direction.values()[inputFace];
        BigInteger machine = CableNetwork.machineValueAt(level, worldPosition, direction, 32);
        if (machine != null) {
            return machine.and(BigInteger.valueOf(0xFFFFFFFFL));
        }
        return BigInteger.valueOf(level.getSignal(worldPosition.relative(direction), direction));
    }

    private void publish() {
        setChanged();
        level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        CableNetwork.bump(level);
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private int baseOf(int stickIndex) {
        int base = 0;
        for (int i = 0; i < stickIndex; i++) {
            base += Math.min(MAX_STICK_BYTES, MemoryStickItem.getSizeBytes(sticks.get(i)));
        }
        return base;
    }

    private MemoryStore store() throws IOException {
        if (store == null) {
            store = MemoryStore.open(storeId, Math.max(1, capacityBytes()));
        }
        return store;
    }

    public int capacityBytes() {
        int total = 0;
        for (ItemStack stick : sticks) {
            total += Math.min(MAX_STICK_BYTES, MemoryStickItem.getSizeBytes(stick));
        }
        return total;
    }

    public List<ItemStack> sticks() {
        return sticks;
    }

    public boolean installStick(ItemStack stack) {
        if (!(stack.getItem() instanceof MemoryStickItem) || sticks.size() >= MAX_STICKS) {
            return false;
        }
        if (MemoryStickItem.getSizeBytes(stack) > MAX_STICK_BYTES) {
            return false;
        }
        // The design wants a hard stop on unbounded memory growth, and this is where growth happens.
        long after = capacityBytes() + MemoryStickItem.getSizeBytes(stack);
        if (!MemoryBudget.allowsImage(storeId, after)) {
            LogicBlockMod.LOGGER.warn("Memory bank at {} refused a stick, the server is out of allocated"
                    + " virtual memory", worldPosition);
            return false;
        }
        sticks.add(stack.copy());
        reopenStore();
        onConfigurationChanged();
        return true;
    }

    @Nullable
    public ItemStack ejectStick() {
        if (sticks.isEmpty()) {
            return null;
        }
        ItemStack removed = sticks.remove(sticks.size() - 1);
        reopenStore();
        onConfigurationChanged();
        return removed;
    }

    private void reopenStore() {
        if (store != null) {
            store.close();
            store = null;
        }
    }

    /**
     * Forget the pages this bank is holding. Another machine can write the same image through shared
     * storage, and a cache that was correct when it was filled is simply out of date afterwards.
     */
    public void invalidateCache() {
        if (store != null) {
            store.close();
            store = null;
        }
        if (level != null) {
            showPage(viewOffset);
        }
    }

    public void onConfigurationChanged() {
        setChanged();
        if (level != null && !level.isClientSide) {
            CableNetwork.bump(level);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public int getInputFace() {
        return inputFace;
    }

    public int getOutputFace() {
        return outputFace;
    }

    public void cycleInputFace() {
        inputFace = (inputFace + 1) % CircuitBlockEntity.FACES;
        onConfigurationChanged();
    }

    public void cycleOutputFace() {
        outputFace = (outputFace + 1) % CircuitBlockEntity.FACES;
        onConfigurationChanged();
    }

    /**
     * Burn a drawn design into the bank, taken from the chip in hand. Nothing is consumed: this is a
     * configuration, the way a PLC is loaded, so the same chip can program several machines.
     */
    public boolean installProgram(ItemStack stack) {
        if (!program.install(stack)) {
            return false;
        }
        onConfigurationChanged();
        return true;
    }

    public void clearProgram() {
        program.clear();
        lastWord = BigInteger.ZERO;
        onConfigurationChanged();
    }

    public String programLabel() {
        return program.label();
    }

    /**
     * What the bank actually decodes. A program that emits fewer than thirty two bits narrows the
     * command, which is the contract rather than a bug: the design decides what the word is.
     */
    BigInteger programmedWord(BigInteger raw) {
        return program.apply(raw);
    }

    public BigInteger outputWord() {
        return outputWord;
    }

    public int getFaceStrength(int face) {
        return face == outputFace ? outputWord.intValue() & 15 : 0;
    }

    @Nullable
    public BigInteger emittedValueForFace(int face, int cableBits) {
        if (face != outputFace) {
            return null;
        }
        return outputWord.and(BigInteger.ONE.shiftLeft(Math.min(32, cableBits)).subtract(BigInteger.ONE));
    }

    public int operationsPerformed() {
        return operations;
    }

    public int refreshCount() {
        return refreshes;
    }

    public int lastAddress() {
        return lastAddress;
    }

    public UUID storeId() {
        return storeId;
    }

    public boolean awaitingWriteData() {
        return pendingWriteAddress >= 0;
    }

    /** Command word: opcode, enable, the idle strobe that marks a live cycle, and the address. */
    /** A write whose second word is a bit mask, changing only the bits the mask selects. */
    public static BigInteger maskedWriteCommand(int address, boolean enable) {
        return command(OPCODE_WRITE, address, enable, 0, 1);
    }

    public static BigInteger command(int opcode, int address, boolean enable, int strobe) {
        return command(opcode, address, enable, strobe, 0);
    }

    /**
     * The wire format: two opcode bits, four spare bits above the enable, a strobe, the enable and a
     * twenty four bit address. {@code extra} fills the spare nibble, which is where the mask phase lives.
     */
    public static BigInteger command(int opcode, int address, boolean enable, int strobe, int extra) {
        long value = ((long) (opcode & 0x3) << 30)
                | (address & 0xFFFFFFL)
                | (enable ? 1L << 24 : 0L)
                | ((strobe & 1L) << 25)
                | ((long) (extra & 0xF) << BIT_MASK_PHASE);
        return BigInteger.valueOf(value & 0xFFFFFFFFL);
    }

    /** The data phase that follows a write command: pure 32-bit payload. */
    public static BigInteger dataWord(int data) {
        return BigInteger.valueOf(data & 0xFFFFFFFFL);
    }

    public void debugWrite(int address, int value) throws IOException {
        MemoryStore memory = store();
        memory.writeInt(address, value);
        memory.flush();
        lastAddress = address;
    }

    /**
     * Load a block of bytes straight into the image, wrapping over the installed capacity. This is for
     * a machine refilling a frame buffer from a disk, not for a player: it costs no erase cycles because
     * nothing is being written to the disk itself.
     */
    public int loadWindow(byte[] data, int at) {
        if (data == null || data.length == 0 || capacityBytes() <= 0) {
            return 0;
        }
        try {
            MemoryStore memory = store();
            if (memory.size() < capacityBytes()) {
                // Sticks went in after the image was first opened, so the window has to widen.
                memory.close();
                store = null;
                memory = store();
            }
            int span = Math.max(1, memory.size());
            for (int index = 0; index < data.length; index++) {
                memory.writeByte(Math.floorMod(at + index, span), data[index] & 0xFF);
            }
            memory.flush();
            lastAddress = Math.floorMod(at, span);
            setChanged();
            return data.length;
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Memory bank at {} could not take a load", worldPosition, e);
            return 0;
        }
    }

    public int debugReadInt(int address) throws IOException {
        return store().readInt(address);
    }

    /** Loads a 256 byte window of the image so the panel can show it as hex. */
    public void showPage(int offset) {
        int usable = Math.max(0, capacityBytes() - viewBytes.length);
        int base = Math.max(0, Math.min(usable, offset));
        viewOffset = base;
        try {
            MemoryStore memory = store();
            for (int i = 0; i < viewBytes.length; i++) {
                int value = memory.readByte(base + i);
                viewBytes[i] = (byte) Math.max(0, value);
            }
        } catch (IOException e) {
            java.util.Arrays.fill(viewBytes, (byte) 0);
            LogicBlockMod.LOGGER.warn("Memory bank at {} could not be inspected", worldPosition, e);
        }
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public int viewOffset() {
        return viewOffset;
    }

    public byte[] viewBytes() {
        return viewBytes;
    }

    public StorageClock clock() {
        return clock;
    }

    /** Which stick owns a byte of the image, and the offset inside it. */
    public int stickAt(int address) {
        int base = 0;
        for (int i = 0; i < sticks.size(); i++) {
            int size = Math.min(MAX_STICK_BYTES, MemoryStickItem.getSizeBytes(sticks.get(i)));
            if (address < base + size) {
                return i;
            }
            base += size;
        }
        return -1;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            showPage(viewOffset);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        reopenStore();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ClockFaceTag.write(tag, clockFace);
        tag.putUUID("StoreId", storeId);
        tag.putInt("InputFace", inputFace);
        tag.putInt("OutputFace", outputFace);
        tag.putByteArray("Output", outputWord.toByteArray());
        tag.putInt("LastAddress", lastAddress);
        tag.putInt("Operations", operations);
        tag.putInt("Refreshes", refreshes);
        tag.putInt("PendingWrite", pendingWriteAddress);
        tag.putInt("WritePhase", writePhase);
        tag.putInt("PendingValue", pendingValue);
        tag.putInt("CycleNumber", cycleNumber);
        tag.putInt("Beats", beats);
        program.save(tag);
        int[] pending = new int[outstandingReads * 2];
        for (int i = 0; i < outstandingReads; i++) {
            pending[i * 2] = readAddresses[i];
            pending[i * 2 + 1] = readRelease[i];
        }
        tag.putIntArray("PendingReads", pending);
        tag.putByteArray("LastWord", lastWord.toByteArray());
        tag.putInt("ViewOffset", viewOffset);
        tag.putByteArray("ViewBytes", viewBytes);
        tag.putInt("ClockDivider", clock.divider());
        tag.putBoolean("ClockPaused", clock.paused());
        ListTag stickList = new ListTag();
        for (ItemStack stick : sticks) {
            CompoundTag stickTag = new CompoundTag();
            stick.save(registries, stickTag);
            stickList.add(stickTag);
        }
        tag.put("Sticks", stickList);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        clockFace = ClockFaceTag.read(tag);
        reopenStore();
        if (tag.hasUUID("StoreId")) {
            storeId = tag.getUUID("StoreId");
        }
        inputFace = tag.getInt("InputFace");
        outputFace = tag.getInt("OutputFace");
        lastAddress = tag.getInt("LastAddress");
        operations = tag.getInt("Operations");
        refreshes = tag.getInt("Refreshes");
        pendingWriteAddress = tag.contains("PendingWrite") ? tag.getInt("PendingWrite") : -1;
        writePhase = Math.max(0, Math.min(3, tag.getInt("WritePhase")));
        pendingValue = tag.getInt("PendingValue");
        cycleNumber = tag.getInt("CycleNumber");
        program.load(tag);
        outstandingReads = 0;
        int[] pending = tag.getIntArray("PendingReads");
        for (int i = 0; i + 1 < pending.length && outstandingReads < READ_LATENCY_CYCLES; i += 2) {
            readAddresses[outstandingReads] = pending[i];
            readRelease[outstandingReads] = pending[i + 1];
            outstandingReads++;
        }
        byte[] previous = tag.getByteArray("LastWord");
        lastWord = previous.length == 0 ? BigInteger.ZERO : new BigInteger(previous);
        viewOffset = tag.getInt("ViewOffset");
        byte[] window = tag.getByteArray("ViewBytes");
        if (window.length == viewBytes.length) {
            viewBytes = window;
        }
        clock.setDivider(tag.contains("ClockDivider") ? tag.getInt("ClockDivider") : MIN_TICKS_BETWEEN_CYCLES);
        clock.setPaused(tag.getBoolean("ClockPaused"));
        byte[] output = tag.getByteArray("Output");
        outputWord = output.length == 0 ? BigInteger.ZERO : new BigInteger(output);
        sticks.clear();
        for (Tag entry : tag.getList("Sticks", Tag.TAG_COMPOUND)) {
            ItemStack stack = ItemStack.parseOptional(registries, (CompoundTag) entry);
            if (!stack.isEmpty()) {
                sticks.add(stack);
            }
        }
        if (sticks.isEmpty()) {
            installDefaultSticks();
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveWithoutMetadata(registries);
        // A chunk sync carries what the program is called, not the schematic: that can be huge.
        program.stripDesign(tag);
        return tag;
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
