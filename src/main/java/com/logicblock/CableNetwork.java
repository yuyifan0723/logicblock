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

/**
 * Resolves cable networks once per change instead of once per block: every cable in a
 * connected component gets its value from the best reachable source, minus the distance
 * based loss. The whole component is recomputed when a source, a cable or the loss
 * setting changes, which keeps multi-bit buses consistent inside a single tick.
 */
public final class CableNetwork {
    private static final int MAX_NODES = 20000;
    private static final Map<Level, Long> EPOCHS = new IdentityHashMap<>();

    private CableNetwork() {
    }

    public static synchronized void bump(Level level) {
        EPOCHS.merge(level, 1L, Long::sum);
    }

    private static synchronized long epochOf(Level level) {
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

        List<CableBlockEntity> component = collectComponent(level, start);
        if (component.size() > MAX_NODES) {
            // Refuse to evaluate absurdly large networks; the epoch is not advanced so the
            // player can still see stale values instead of a frozen server thread.
            return;
        }

        Map<BlockPos, CableBlockEntity> byPos = new HashMap<>();
        for (CableBlockEntity cable : component) {
            byPos.put(cable.getBlockPos(), cable);
        }

        PriorityQueue<State> queue = new PriorityQueue<>(Comparator.comparing((State s) -> s.value).reversed());
        for (CableBlockEntity cable : component) {
            for (Direction direction : Direction.values()) {
                BigInteger source = sourceValueAt(level, cable.getBlockPos(), direction, cable.getCableType());
                if (source != null && source.signum() > 0) {
                    queue.add(new State(cable.getBlockPos(), source, source, 0));
                }
            }
        }

        int blocksPerLoss = CableSettings.blocksPerLossPoint();
        Map<BlockPos, BigInteger> resolved = new HashMap<>();
        while (!queue.isEmpty()) {
            State state = queue.poll();
            if (resolved.containsKey(state.pos)) {
                continue;
            }
            resolved.put(state.pos, state.value);
            CableBlockEntity node = byPos.get(state.pos);
            if (node == null) {
                continue;
            }
            for (Direction direction : Direction.values()) {
                BlockPos next = state.pos.relative(direction);
                if (resolved.containsKey(next)) {
                    continue;
                }
                CableBlockEntity neighbour = byPos.get(next);
                if (neighbour == null) {
                    continue;
                }
                int distance = state.distance + 1;
                BigInteger value = state.sourceValue;
                if (node.getCableType().lossy) {
                    int lost = distance / blocksPerLoss;
                    value = lost <= 0 ? state.sourceValue : state.sourceValue.subtract(BigInteger.valueOf(lost));
                    if (value.signum() < 0) {
                        value = BigInteger.ZERO;
                    }
                }
                queue.add(new State(next, value, state.sourceValue, distance));
            }
        }

        List<CableBlockEntity> changed = new ArrayList<>();
        for (CableBlockEntity cable : component) {
            BigInteger value = resolved.getOrDefault(cable.getBlockPos(), BigInteger.ZERO);
            cable.markEpoch(epoch);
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
                BlockEntity other = level.getBlockEntity(next);
                if (other instanceof CableBlockEntity otherCable && otherCable.getCableType() == cable.getCableType()) {
                    stack.add(otherCable);
                }
            }
        }
        return result;
    }

    /** Value a neighbouring machine pushes into the cable at {@code face} of {@code from}. */
    private static BigInteger sourceValueAt(ServerLevel level, BlockPos from, Direction face, CableType type) {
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
        return null;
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

        State(BlockPos pos, BigInteger value, BigInteger sourceValue, int distance) {
            this.pos = pos;
            this.value = value;
            this.sourceValue = sourceValue;
            this.distance = distance;
        }
    }
}
