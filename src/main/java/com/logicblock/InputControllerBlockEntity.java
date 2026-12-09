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
        busSink.acceptBusWord(mask(word, busSink.busBits()));
        delivered++;
        return true;
    }
}
