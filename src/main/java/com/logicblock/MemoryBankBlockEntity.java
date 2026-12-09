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
import net.minecraft.core.component.DataComponents;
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
 * Memory bank: holds up to four RAM sticks and answers a 32-bit control word.
 *
 * Word layout: 0 cpu clock, 1 memory clock, 2-3 stick select, 4-13 row, 14-22 column,
 * 23-25 sector, 26-28 bit index, 29 write data, 30 enable, 31 write command.
 * Contents live in a file so a 64 KB bank never touches the Java heap, and only pages that
 * were actually written occupy disk.
 */
public class MemoryBankBlockEntity extends BlockEntity {
    public static final int MAX_STICKS = 4;
    public static final int MIN_TICKS_BETWEEN_OPERATIONS = 4; // five operations per second

    private final List<ItemStack> sticks = new ArrayList<>();
    private UUID storeId = UUID.randomUUID();
    @Nullable
    private MemoryStore store;
    private int inputFace = Direction.WEST.ordinal();
    private int outputFace = Direction.EAST.ordinal();
    private BigInteger outputWord = BigInteger.ZERO;
    private boolean lastMemoryClock;
    private int cooldown;
    private int operations;
    private int lastAddress = -1;

    public MemoryBankBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.MEMORY_BANK_ENTITY.get(), pos, state);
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
        if (cooldown > 0) {
            cooldown--;
        }

        BigInteger word = readInputWord();
        boolean clock = word.testBit(1);
        boolean rising = clock && !lastMemoryClock;
        lastMemoryClock = clock;

        if (!rising) {
            return;
        }
        tryOperate(word);
    }

    /** Rate limit: at most one operation every four ticks, i.e. five operations per second. */
    void tryOperate(BigInteger word) {
        if (cooldown > 0 || capacityBytes() == 0) {
            return;
        }
        cooldown = MIN_TICKS_BETWEEN_OPERATIONS;
        operate(word);
    }

    /** One memory operation for the given control word; split out so tests can drive it. */
    void operate(BigInteger word) {
        if (!word.testBit(30)) {
            outputWord = BigInteger.ZERO;
            publish();
            return;
        }

        int stickIndex = field(word, 2, 2);
        if (stickIndex >= sticks.size()) {
            return;
        }

        int row = field(word, 4, 10);
        int column = field(word, 14, 9);
        int sector = field(word, 23, 3);
        int bitIndex = field(word, 26, 3);
        int stickSize = MemoryStickItem.getSizeBytes(sticks.get(stickIndex));
        int byteAddress = ((row << 12) | (column << 3) | sector) % Math.max(1, stickSize);
        int global = baseOf(stickIndex) + byteAddress;
        lastAddress = global;

        try {
            MemoryStore memory = store();
            if (word.testBit(31)) {
                int current = memory.readByte(global);
                int updated = word.testBit(29) ? (current | (1 << bitIndex)) : (current & ~(1 << bitIndex));
                memory.writeByte(global, updated);
                // Writes are rare (max five per second) and must survive a crash, so flush now.
                memory.flush();
            }
            outputWord = BigInteger.valueOf(memory.readInt(global & ~3) & 0xFFFFFFFFL);
            operations++;
            publish();
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Memory bank at {} could not access its file", worldPosition, e);
        }
    }

    private BigInteger readInputWord() {
        Direction direction = Direction.values()[inputFace];
        BlockPos source = worldPosition.relative(direction);
        if (level.getBlockEntity(source) instanceof CableBlockEntity cable) {
            return cable.getValue();
        }
        if (level.getBlockEntity(source) instanceof ShiftRegisterBlockEntity register) {
            BigInteger value = register.outputWord();
            if (value != null) {
                return value;
            }
        }
        return BigInteger.valueOf(level.getSignal(source, direction));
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
            base += MemoryStickItem.getSizeBytes(sticks.get(i));
        }
        return base;
    }

    private static int field(BigInteger word, int start, int width) {
        return word.shiftRight(start).and(BigInteger.ONE.shiftLeft(width).subtract(BigInteger.ONE)).intValue();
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
            total += MemoryStickItem.getSizeBytes(stick);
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

    private void onConfigurationChanged() {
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

    public int lastAddress() {
        return lastAddress;
    }

    public UUID storeId() {
        return storeId;
    }

    /** Test and inspection helper: writes without going through the bus. */
    public void debugWrite(int address, int value) throws IOException {
        MemoryStore memory = store();
        memory.writeInt(address, value);
        memory.flush();
        lastAddress = address;
    }

    public int debugReadInt(int address) throws IOException {
        return store().readInt(address);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        reopenStore();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putUUID("StoreId", storeId);
        tag.putInt("InputFace", inputFace);
        tag.putInt("OutputFace", outputFace);
        tag.putByteArray("Output", outputWord.toByteArray());
        tag.putInt("LastAddress", lastAddress);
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
        reopenStore();
        if (tag.hasUUID("StoreId")) {
            storeId = tag.getUUID("StoreId");
        }
        inputFace = tag.getInt("InputFace");
        outputFace = tag.getInt("OutputFace");
        lastAddress = tag.getInt("LastAddress");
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
            sticks.add(MemoryStickItem.withSize(StorageSettings.stickSizeBytes()));
            sticks.add(MemoryStickItem.withSize(StorageSettings.stickSizeBytes()));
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
