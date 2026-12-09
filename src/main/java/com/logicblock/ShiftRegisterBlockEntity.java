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
 * Shift register: the fast storage element. It reacts to both edges of the clock bit, which is
 * what makes 20 Hz possible, and moves 128-bit words in and out.
 *
 * Input word: 0 clock, 1 enable, 2 write command, 3-10 byte address, 11-18 data in.
 * Output word: 0-7 last read byte, 8 ack, everything else zero.
 */
public class ShiftRegisterBlockEntity extends BlockEntity {
    public static final int WORD_BITS = 128;

    private byte[] data = new byte[StorageSettings.registerCapacityBits() / 8];
    private boolean lastClock;
    private BigInteger outputWord = BigInteger.ZERO;
    private Direction inputFace = Direction.WEST;
    private Direction outputFace = Direction.EAST;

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
        BigInteger word = readInputWord();
        boolean clock = bit(word, 0);
        if (clock == lastClock) {
            return;
        }
        // Both edges count, so one clock cycle can carry two operations.
        lastClock = clock;

        if (!bit(word, 1)) {
            outputWord = BigInteger.ZERO;
            publish();
            return;
        }

        int address = field(word, 3, 8) % data.length;
        if (bit(word, 2)) {
            data[address] = (byte) field(word, 11, 8);
        }
        int value = data[address] & 0xFF;
        outputWord = BigInteger.valueOf(value | 0x100);
        publish();
    }

    private BigInteger readInputWord() {
        BlockPos source = worldPosition.relative(inputFace);
        if (level.getBlockEntity(source) instanceof CableBlockEntity cable) {
            return cable.getValue().min(BigInteger.ONE.shiftLeft(WORD_BITS).subtract(BigInteger.ONE));
        }
        int raw = level.getSignal(source, inputFace);
        return BigInteger.valueOf(raw);
    }

    private void publish() {
        setChanged();
        level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        CableNetwork.bump(level);
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private static boolean bit(BigInteger word, int index) {
        return index >= 0 && index < word.bitLength() && word.testBit(index);
    }

    private static int field(BigInteger word, int start, int width) {
        return word.shiftRight(start).and(BigInteger.ONE.shiftLeft(width).subtract(BigInteger.ONE)).intValue();
    }

    public BigInteger outputWord() {
        return outputWord;
    }

    /** Value driven onto a cable touching {@code face}. */
    @Nullable
    public BigInteger emittedValueForFace(int face, int cableBits) {
        if (Direction.values()[face] != outputFace) {
            return null;
        }
        return outputWord.and(BigInteger.ONE.shiftLeft(Math.min(WORD_BITS, cableBits)).subtract(BigInteger.ONE));
    }

    public int getFaceStrength(int face) {
        if (Direction.values()[face] != outputFace) {
            return 0;
        }
        return outputWord.intValue() & 15;
    }

    public Direction inputFace() {
        return inputFace;
    }

    public Direction outputFace() {
        return outputFace;
    }

    public void cycleInputFace() {
        inputFace = Direction.values()[(inputFace.ordinal() + 1) % Direction.values().length];
        onConfigurationChanged();
    }

    public void cycleOutputFace() {
        outputFace = Direction.values()[(outputFace.ordinal() + 1) % Direction.values().length];
        onConfigurationChanged();
    }

    private void onConfigurationChanged() {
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
            setChanged();
        }
    }

    /** Applies the operator configured capacity; existing contents are kept where possible. */
    public void resize(int bits) {
        int bytes = Math.max(1, bits / 8);
        if (bytes == data.length) {
            return;
        }
        byte[] resized = new byte[bytes];
        System.arraycopy(data, 0, resized, 0, Math.min(data.length, bytes));
        data = resized;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putByteArray("Data", data);
        tag.putBoolean("LastClock", lastClock);
        tag.putByteArray("Output", outputWord.toByteArray());
        tag.putInt("InputFace", inputFace.ordinal());
        tag.putInt("OutputFace", outputFace.ordinal());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        byte[] stored = tag.getByteArray("Data");
        data = stored.length == 0 ? new byte[StorageSettings.registerCapacityBits() / 8] : stored;
        lastClock = tag.getBoolean("LastClock");
        byte[] output = tag.getByteArray("Output");
        outputWord = output.length == 0 ? BigInteger.ZERO : new BigInteger(output);
        inputFace = Direction.values()[clampFace(tag.getInt("InputFace"))];
        outputFace = Direction.values()[clampFace(tag.getInt("OutputFace"))];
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
