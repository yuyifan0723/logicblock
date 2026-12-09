package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Output controller: pulls the sixty four bit word a bound machine drives and re-emits it on every
 * face except the one pointing back at the source. It is the far end of a bus that cannot be
 * routed through a wall, and because it only reads, several controllers can share one source.
 */
public class OutputControllerBlockEntity extends ControllerBlockEntity {
    public static final int BUS_BITS = 64;

    private BigInteger word = BigInteger.ZERO;

    public OutputControllerBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.OUTPUT_CONTROLLER_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
            OutputControllerBlockEntity controller) {
        controller.tick(level);
    }

    private void tick(Level level) {
        if (!isBound() && !isScanning()) {
            requestScan(target -> level.getBlockEntity(target) != null);
        }
        BigInteger read = readSource(level);
        if (!read.equals(word)) {
            word = read;
            setChanged();
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            CableNetwork.bump(level);
        }
    }

    private BigInteger readSource(Level level) {
        Direction towards = towardsBound();
        if (bound == null || towards == null) {
            return BigInteger.ZERO;
        }
        BlockEntity source = level.getBlockEntity(bound);
        BigInteger pushed = CableNetwork.valueFrom(source, towards.getOpposite().ordinal(), BUS_BITS);
        if (pushed != null) {
            return pushed;
        }
        // Nothing bus capable is there, so fall back to plain redstone from that block.
        int power = Math.max(level.getSignal(bound, towards.getOpposite()),
                level.getDirectSignal(bound, towards.getOpposite()));
        return BigInteger.valueOf(power);
    }

    public BigInteger outputWord() {
        return word;
    }

    /** Faces the source on its own side only, so the controller never feeds itself. */
    @Nullable
    public BigInteger emittedValueForFace(int face, int cableBits) {
        Direction towards = towardsBound();
        if (towards != null && face == towards.ordinal()) {
            return null;
        }
        int bits = Math.min(BUS_BITS, cableBits);
        return word.and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
    }

    public int getFaceStrength(int face) {
        BigInteger value = emittedValueForFace(face, 4);
        return value == null ? 0 : value.intValue() & 15;
    }

    /** Test seam: binds and reads in one step, without waiting for a world tick. */
    public BigInteger debugPull(BlockPos target) {
        if (!bind(target)) {
            return BigInteger.ZERO;
        }
        word = level == null ? BigInteger.ZERO : readSource(level);
        return word;
    }
}
