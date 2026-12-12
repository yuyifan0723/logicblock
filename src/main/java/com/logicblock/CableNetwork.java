package com.logicblock;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves cable networks once per change instead of once per block: every cable in a
 * connected component gets its value from the best reachable source, minus the distance based
 * loss. The result is cached against an epoch counter, so a long bus is walked once per change
 * rather than twenty times a second.
 *
 * Two limits keep the walk affordable on a server. A single resolve only covers
 * {@link #NODES_PER_TICK} cables outward from the cable that asked, so an enormous grid settles
 * over several ticks instead of stalling one; and a cable in a chunk that is loaded but not
 * ticking is skipped and left dirty, so unloading a chunk stops all of this arithmetic rather
 * than spreading it into neighbouring chunks.
 */
public final class CableNetwork {
    private static final int MAX_NODES = 20000;
    /** Cables evaluated per resolve, so a huge network settles in the background. */
    private static final int NODES_PER_TICK = 1024;
    private static final Map<Level, Long> EPOCHS = new IdentityHashMap<>();

    private CableNetwork() {
    }

    public static synchronized void bump(Level level) {
        EPOCHS.merge(level, 1L, Long::sum);
    }

    public static synchronized long epochOf(Level level) {
        return EPOCHS.getOrDefault(level, 0L);
    }

    public static void invalidate(Level level, BlockPos pos) {
        bump(level);
    }

    public static void resolve(ServerLevel level, CableBlockEntity start) {
        long epoch = epochOf(level);
        if (start.getNetworkEpoch() == epoch) {
            return;
        }
        // A cable outside a loaded chunk must not pull work or values out of loaded chunks.
        if (!level.isLoaded(start.getBlockPos())) {
            return;
        }

        List<CableBlockEntity> component = collectComponent(level, start);
        if (component.size() > MAX_NODES) {
            // Refuse to evaluate absurdly large networks; the epoch is not advanced so the
            // player can still see stale values instead of a frozen server thread.
            return;
        }
        // Only the nearest run of cables is settled here; the rest picks up on their own ticks.
        int evaluated = Math.min(component.size(), NODES_PER_TICK);
        List<CableBlockEntity> window = component.subList(0, evaluated);

        Map<BlockPos, CableBlockEntity> byPos = new HashMap<>();
        for (CableBlockEntity cable : window) {
            byPos.put(cable.getBlockPos(), cable);
        }

        PriorityQueue<State> queue = new PriorityQueue<>(Comparator.comparing((State s) -> s.value).reversed());
        for (CableBlockEntity cable : window) {
            for (Direction direction : Direction.values()) {
                BigInteger source = sourceValueAt(level, cable.getBlockPos(), direction, cable.getCableType());
                if (source != null && source.signum() > 0) {
                    // The width is asked for unmasked: a forty bit word into a four bit cable is what the
                    // microscope is supposed to notice, and the masked value can never show that.
                    // The word enters through the face the driver touches and travels away from it.
                    queue.add(new State(cable.getBlockPos(), source, source, 0,
                            sourceWidthAt(level, cable.getBlockPos(), direction),
                            direction.getOpposite()));
                }
            }
        }

        int blocksPerLoss = CableSettings.blocksPerLossPoint();
        Map<BlockPos, State> winners = new HashMap<>();
        while (!queue.isEmpty()) {
            State state = queue.poll();
            if (winners.containsKey(state.pos)) {
                continue;
            }
            winners.put(state.pos, state);
            CableBlockEntity node = byPos.get(state.pos);
            if (node == null) {
                continue;
            }
            for (Direction direction : Direction.values()) {
                if (state.travel != null && direction == state.travel.getOpposite()) {
                    continue;
                }
                if (state.travel != null && !node.getCableType().freeRouting
                        && direction != state.travel) {
                    // A wide run goes straight through. It may sit beside anything it likes - placement no
                    // longer refuses that - but the word does not turn the corner, which is what forces a
                    // junction box for a bend without forbidding the block itself.
                    continue;
                }
                if (node.isCut(direction)) {
                    continue;
                }
                BlockPos next = state.pos.relative(direction);
                if (winners.containsKey(next)) {
                    continue;
                }
                CableBlockEntity neighbour = byPos.get(next);
                if (neighbour == null || neighbour.isCut(direction.getOpposite())) {
                    continue;
                }

                int distance = state.distance + 1;
                BigInteger value = state.sourceValue;
                if (node.getCableType().lossy) {
                    value = applyLoss(state.sourceValue, node.getCableType().bits, blocksPerLoss, distance);
                }
                queue.add(new State(next, value, state.sourceValue, distance, state.sourceBits,
                        direction));
            }
        }

        List<CableBlockEntity> changed = new ArrayList<>();
        for (CableBlockEntity cable : window) {
            State from = winners.get(cable.getBlockPos());
            cable.setDiagnosed(from == null ? 0 : from.sourceBits, from == null ? 0 : from.distance);
            BigInteger value = from == null ? BigInteger.ZERO : from.value;
            // Cables that touch an unloaded chunk stay dirty so they settle once it arrives.
            if (fullyLoaded(level, cable.getBlockPos())) {
                cable.markEpoch(epoch);
            }
            if (!value.equals(cable.getValue())) {
                cable.setValueInternal(value);
                changed.add(cable);
            }
        }

        for (CableBlockEntity cable : changed) {
            level.sendBlockUpdated(cable.getBlockPos(), cable.getBlockState(), cable.getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    /**
     * Attenuation on a lossy run. Each nibble of the bus is a four level redstone lane, so noise
     * eats one level from every lane at once rather than subtracting from the whole number: a
     * lane whose value falls to nothing is gone, and no lane survives more than fifteen lost
     * levels. That is why an eight bit payload on a wide lossy cable dies at thirty blocks with
     * the default two blocks per level, whatever the cable width.
     */
    public static BigInteger applyLoss(BigInteger value, int bits, int blocksPerLoss, int distance) {
        int lost = Math.max(0, distance / Math.max(1, blocksPerLoss));
        if (lost == 0) {
            return value;
        }
        if (lost >= 16) {
            return BigInteger.ZERO;
        }
        int lanes = Math.max(1, (bits + 3) / 4);
        BigInteger result = BigInteger.ZERO;
        BigInteger nibble = BigInteger.valueOf(15);
        for (int lane = 0; lane < lanes; lane++) {
            int level = value.shiftRight(lane * 4).and(nibble).intValue();
            if (level > lost) {
                result = result.or(BigInteger.valueOf(level - lost).shiftLeft(lane * 4));
            }
        }
        return result;
    }

    /**
     * Whether a cable at this position may do work at all. The design asks that a run reaching into
     * weakly loaded or unloaded ground simply stops, because the whole computation is expensive and
     * pulling a chunk awake to settle a wire is the worse trade.
     */
    public static boolean settlesAt(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) && fullyLoaded(level, pos);
    }

    private static boolean fullyLoaded(ServerLevel level, BlockPos pos) {
        for (Direction direction : Direction.values()) {
            if (!level.isLoaded(pos.relative(direction))) {
                return false;
            }
        }
        return true;
    }

    private static List<CableBlockEntity> collectComponent(ServerLevel level, CableBlockEntity start) {
        List<CableBlockEntity> result = new ArrayList<>();
        Map<BlockPos, Boolean> seen = new HashMap<>();
        ArrayDeque<CableBlockEntity> stack = new ArrayDeque<>();
        stack.add(start);
        seen.put(start.getBlockPos(), Boolean.TRUE);
        while (!stack.isEmpty() && result.size() <= MAX_NODES) {
            CableBlockEntity cable = stack.pop();
            result.add(cable);
            for (Direction direction : Direction.values()) {
                BlockPos next = cable.getBlockPos().relative(direction);
                if (seen.containsKey(next)) {
                    continue;
                }
                seen.put(next, Boolean.TRUE);
                if (!level.isLoaded(next)) {
                    continue;
                }
                BlockEntity other = level.getBlockEntity(next);
                if (other instanceof CableBlockEntity otherCable && otherCable.getCableType() == cable.getCableType()) {
                    stack.add(otherCable);
                }
            }
        }
        return result;
    }

    /**
     * Value the machine touching {@code from} on side {@code face} pushes into it, or null when
     * nothing is driving that side. The storage blocks use this as well as cables, so configuring
     * two faces at each other is enough to move a bus.
     */
    public static BigInteger machineValueAt(Level level, BlockPos from, Direction face, int bits) {
        BlockEntity neighbour = level.getBlockEntity(from.relative(face));
        // The neighbour touches {@code from} at the opposite side of itself.
        return valueFrom(neighbour, face.getOpposite().ordinal(), bits);
    }

    /**
     * What {@code machine} drives out of the given face of its own block, or null if it is not a
     * bus device. Controllers use this to reach a machine they are not touching.
     */
    public static BigInteger valueFrom(@Nullable BlockEntity machine, int outwardFace, int bits) {
        if (machine instanceof CableBlockEntity cable) {
            return cable.getValue();
        }
        if (machine instanceof CircuitBlockEntity chip) {
            return chip.emittedValueForFace(outwardFace, bits);
        }
        if (machine instanceof CableBoxBlockEntity box) {
            return box.publishedForFace(outwardFace, bits);
        }
        if (machine instanceof RepeaterBlockEntity repeater) {
            return repeater.emittedValueForFace(outwardFace, bits);
        }
        if (machine instanceof ShiftRegisterBlockEntity register) {
            return register.emittedValueForFace(outwardFace, bits);
        }
        if (machine instanceof MemoryBankBlockEntity bank) {
            return bank.emittedValueForFace(outwardFace, bits);
        }
        if (machine instanceof DiskRackBlockEntity rack) {
            return rack.emittedValueForFace(outwardFace, bits);
        }
        if (machine instanceof OutputControllerBlockEntity controller) {
            return controller.emittedValueForFace(outwardFace, bits);
        }
        if (machine instanceof InputControllerBlockEntity controller) {
            return controller.emittedValueForFace(outwardFace, bits);
        }
        if (machine instanceof KeyboardBlockEntity keyboard) {
            return keyboard.emittedValueForFace(outwardFace, bits);
        }
        if (machine instanceof MouseBlockEntity mouse) {
            return mouse.emittedValueForFace(outwardFace, bits);
        }
        return null;
    }

    /**
     * Whether this entity is something the bus can talk to, answered from its class alone. Used to decide
     * which side of a wide cable counts as an end, where asking the machine for a value would be circular.
     */
    public static boolean isBusDevice(@Nullable BlockEntity machine) {
        return machine instanceof CableBlockEntity || machine instanceof CircuitBlockEntity
                || machine instanceof CableBoxBlockEntity || machine instanceof RepeaterBlockEntity
                || machine instanceof ShiftRegisterBlockEntity || machine instanceof MemoryBankBlockEntity
                || machine instanceof DiskRackBlockEntity || machine instanceof OutputControllerBlockEntity
                || machine instanceof InputControllerBlockEntity || machine instanceof KeyboardBlockEntity
                || machine instanceof MouseBlockEntity;
    }

    /** Value a neighbouring machine pushes into the cable at {@code face} of {@code from}. */
    /**
     * How wide the machine on that face actually speaks, asked without the cable's mask. The signal
     * itself is still carried at the cable's width; this number exists so a diagnostic can say that
     * forty bits went into four.
     */
    public static int sourceWidthAt(ServerLevel level, BlockPos from, Direction face) {
        BlockEntity neighbour = level.getBlockEntity(from.relative(face));
        BigInteger wide = valueFrom(neighbour, face.getOpposite().ordinal(), DIAG_BITS);
        return wide == null ? 0 : wide.bitLength();
    }

    /** Wide enough for every bus in the mod, and the cap on a diagnostic probe. */
    public static final int DIAG_BITS = 128;

    private static BigInteger sourceValueAt(ServerLevel level, BlockPos from, Direction face, CableType type) {
        if (level.getBlockEntity(from) instanceof CableBlockEntity self && self.isCut(face)) {
            return null;
        }
        BlockEntity neighbour = level.getBlockEntity(from.relative(face));
        // The cable touches the machine at the opposite face of that machine.
        if (neighbour instanceof CircuitBlockEntity chip) {
            return chip.emittedValueForFace(face.getOpposite().ordinal(), type.bits);
        }
        if (neighbour instanceof CableBoxBlockEntity box) {
            return box.publishedForFace(face.getOpposite().ordinal(), type.bits);
        }
        if (neighbour instanceof RepeaterBlockEntity repeater) {
            return repeater.emittedValueForFace(face.getOpposite().ordinal(), type.bits);
        }
        if (neighbour instanceof ShiftRegisterBlockEntity register) {
            return register.emittedValueForFace(face.getOpposite().ordinal(), type.bits);
        }
        if (neighbour instanceof MemoryBankBlockEntity bank) {
            return bank.emittedValueForFace(face.getOpposite().ordinal(), type.bits);
        }
        if (neighbour instanceof KeyboardBlockEntity keyboard) {
            return keyboard.emittedValueForFace(face.getOpposite().ordinal(), type.bits);
        }
        if (neighbour instanceof MouseBlockEntity mouse) {
            return mouse.emittedValueForFace(face.getOpposite().ordinal(), type.bits);
        }
        // A plain redstone line drives a redstone cable too, and it fills every lane with its strength - which
        // is what makes an eight bit lossy run behave like the two redstone lines it is physically made of. A
        // lossless run has nothing to decay, so any signal at all arrives as full strength. The data bus is not
        // a redstone line and takes nothing this way, and our own machines are excluded because they answer
        // with a word: reading their nibble here would throw most of it away.
        BlockPos neighbourPos = from.relative(face);
        BlockState neighbourState = level.getBlockState(neighbourPos);
        if (type == CableType.HIGH_THROUGHPUT || neighbour instanceof CableBlockEntity || isBusDevice(neighbour)
                || !neighbourState.isSignalSource()) {
            return null;
        }
        // The state answers for itself, without the weak power a level query would add: a lamp beside the cable
        // is not a source, and asking the level would hand the cable its own strength back through it.
        int strength = neighbourState.getSignal(level, neighbourPos, face);
        if (strength <= 0) {
            return null;
        }
        return redstoneLanes(type.lossy ? Math.min(15, strength) : 15, type.bits);
    }

    /** The same strength on every four bit lane of a cable of this width, masked to the width itself. */
    private static BigInteger redstoneLanes(int strength, int bits) {
        BigInteger lane = BigInteger.valueOf(strength & 0xF);
        int lanes = Math.max(1, (bits + 3) / 4);
        BigInteger value = BigInteger.ZERO;
        for (int index = 0; index < lanes; index++) {
            value = value.or(lane.shiftLeft(index * 4));
        }
        return value.and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
    }

    /**
     * Machines hanging off the same cable run as {@code start}, of one specific type. The wide bus
     * has no value of its own to resolve here, only membership: what is plugged in decides which
     * storage a terminal or a controller is allowed to see.
     */
    public static List<BlockEntity> attachedMachines(ServerLevel level, BlockPos start, CableType type) {
        List<BlockEntity> machines = new ArrayList<>();
        Map<BlockPos, Boolean> seen = new HashMap<>();
        ArrayDeque<BlockPos> stack = new ArrayDeque<>();
        seen.put(start, Boolean.TRUE);
        stack.add(start);
        while (!stack.isEmpty() && machines.size() < MAX_NODES) {
            BlockPos pos = stack.pop();
            for (Direction direction : Direction.values()) {
                BlockPos next = pos.relative(direction);
                if (!level.isLoaded(next)) {
                    continue;
                }
                BlockEntity other = level.getBlockEntity(next);
                if (other instanceof CableBlockEntity cable && cable.getCableType() == type
                        && !seen.containsKey(next)) {
                    seen.put(next, Boolean.TRUE);
                    stack.add(next);
                    continue;
                }
                if (other != null && !(other instanceof CableBlockEntity)
                        && DiagnosticView.isReadable(other) && !machines.contains(other)) {
                    machines.add(other);
                }
            }
        }
        return machines;
    }

    /** Directions a cable may link to, used by the placement rules of the cable item. */
    public static List<Direction> connections(ServerLevel level, BlockPos pos, CableType type) {
        List<Direction> result = new ArrayList<>();
        for (Direction direction : Direction.values()) {
            BlockEntity other = level.getBlockEntity(pos.relative(direction));
            if (other instanceof CableBlockEntity cable && cable.getCableType() == type) {
                result.add(direction);
            } else if (other instanceof CircuitBlockEntity chip && chip.hasPaintedFace(direction.getOpposite().ordinal())) {
                result.add(direction);
            } else if (other instanceof CableBoxBlockEntity || other instanceof RepeaterBlockEntity
                    || other instanceof ShiftRegisterBlockEntity || other instanceof MemoryBankBlockEntity) {
                result.add(direction);
            }
        }
        return result;
    }

    private static final class State {
        final BlockPos pos;
        final BigInteger value;
        final BigInteger sourceValue;
        final int distance;
        final int sourceBits;
        /** Which way the word is moving through this cable, or null when it has not started. */
        @Nullable
        final Direction travel;

        State(BlockPos pos, BigInteger value, BigInteger sourceValue, int distance, int sourceBits,
                @Nullable Direction travel) {
            this.pos = pos;
            this.value = value;
            this.sourceValue = sourceValue;
            this.distance = distance;
            this.sourceBits = sourceBits;
            this.travel = travel;
        }
    }
}
