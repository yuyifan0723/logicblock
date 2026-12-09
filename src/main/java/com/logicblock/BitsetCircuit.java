package com.logicblock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A compiled form of a simple circuit, evaluated with one integer per signal instead of an array
 * per port per pass.
 *
 * The general evaluator is correct but expensive: every pass of the fixed point allocates an
 * {@code int[]} for every port of every node, reads wires by string lookup, and then builds a
 * string of the whole state to decide whether anything changed. For a bus of a few dozen gates
 * that is the entire cost of a tick.
 *
 * Here each driven pin becomes one numbered signal held in a packed {@code long} (eight bits per
 * byte, so up to sixty four signals per word), wires become integer subscripts resolved once at
 * compile time, and a pass is a few array reads. Circuits with nested chips or the memory cell
 * need real per node state and fall back to the general path instead.
 */
final class BitsetCircuit {
    private static final int MAX_SIGNALS = 4096;

    int stamp() {
        return stamp;
    }

    void setStamp(int value) {
        stamp = value;
    }

    /** One driven pin: which node, which port, and where its value lives in the signal array. */
    private record Sink(int node, String port, int bit, int signal, int width) {
    }

    private final int[] gateKind;
    private final int[] gateLeft;
    private final int[] gateRight;
    private final int[] gateOut;
    private final int[] inputSignal;
    private final int[] inputNode;
    private final int[] inputBit;
    private final int[] inputWidth;
    private final List<Sink> outputSinks;
    private final int signalCount;
    private int stamp;

    private BitsetCircuit(int[] gateKind, int[] gateLeft, int[] gateRight, int[] gateOut,
            int[] inputSignal, int[] inputNode, int[] inputBit, int[] inputWidth,
            List<Sink> outputSinks, int signalCount) {
        this.gateKind = gateKind;
        this.gateLeft = gateLeft;
        this.gateRight = gateRight;
        this.gateOut = gateOut;
        this.inputSignal = inputSignal;
        this.inputNode = inputNode;
        this.inputBit = inputBit;
        this.inputWidth = inputWidth;
        this.outputSinks = outputSinks;
        this.signalCount = signalCount;
    }

    /**
     * Compiles a circuit, or returns null when it uses a feature this path does not cover. Callers
     * fall back to the general evaluator in that case, so this never changes a result.
     */
    static BitsetCircuit compile(CircuitDef circuit) {
        Map<String, Integer> signals = new LinkedHashMap<>();
        Map<Integer, Map<String, Integer>> widths = new HashMap<>();

        // A memory cell or nested chip only needs real state when something reads it. An unused
        // cell, which every design carries, must not push the whole circuit onto the slow path.
        java.util.Set<Integer> driving = new java.util.HashSet<>();
        for (CircuitDef.Wire wire : circuit.wires) {
            driving.add(wire.from.node);
        }

        for (CircuitDef.Node node : circuit.nodes) {
            if (("CHIP".equals(node.type) || CircuitDef.MEMORY_TYPE.equals(node.type))) {
                if (driving.contains(node.id)) {
                    return null;
                }
                continue;
            }
            CircuitDef.Ports ports = CircuitDef.ports(node);
            for (String port : ports.outs()) {
                int bits = ports.bits().getOrDefault(port, 1);
                if (bits > 64) {
                    return null;
                }
                widths.computeIfAbsent(node.id, key -> new HashMap<>()).put(port, bits);
                for (int bit = 0; bit < bits; bit++) {
                    if (signals.size() >= MAX_SIGNALS) {
                        return null;
                    }
                    signals.put(key(node.id, port, bit), signals.size());
                }
            }
        }

        Map<String, Integer> drivers = new HashMap<>();
        for (CircuitDef.Wire wire : circuit.wires) {
            drivers.put(key(wire.to.node, wire.to.port, wire.to.idx),
                    signals.get(key(wire.from.node, wire.from.port, wire.from.idx)));
        }

        List<Integer> kinds = new ArrayList<>();
        List<Integer> lefts = new ArrayList<>();
        List<Integer> rights = new ArrayList<>();
        List<Integer> outs = new ArrayList<>();
        List<Integer> inputSignals = new ArrayList<>();
        List<Integer> inputNodes = new ArrayList<>();
        List<Integer> inputBits = new ArrayList<>();
        List<Integer> inputWidths = new ArrayList<>();
        List<Sink> outputs = new ArrayList<>();

        for (CircuitDef.Node node : circuit.nodes) {
            int kind = kindOf(node.type);
            if (kind >= 0) {
                Integer left = drivers.get(key(node.id, "a", 0));
                Integer right = drivers.get(key(node.id, "b", 0));
                kinds.add(kind);
                lefts.add(left == null ? -1 : left);
                rights.add(right == null ? -1 : right);
                outs.add(signals.getOrDefault(key(node.id, "y", 0), -1));
                continue;
            }
            if ("INPUT".equals(node.type)) {
                int bits = Math.max(1, node.bits);
                for (int bit = 0; bit < bits; bit++) {
                    inputSignals.add(signals.getOrDefault(key(node.id, "y", bit), -1));
                    inputNodes.add(node.id);
                    inputBits.add(bit);
                }
                inputWidths.add(bits);
                continue;
            }
            if ("OUTPUT".equals(node.type)) {
                int bits = Math.max(1, node.bits);
                for (int bit = 0; bit < bits; bit++) {
                    Integer driver = drivers.get(key(node.id, "a", bit));
                    outputs.add(new Sink(node.id, "a", bit, driver == null ? -1 : driver, bits));
                }
            }
        }

        return new BitsetCircuit(toArray(kinds), toArray(lefts), toArray(rights), toArray(outs),
                toArray(inputSignals), toArray(inputNodes), toArray(inputBits), toArray(inputWidths),
                outputs, signals.size());
    }

    private static String key(int node, String port, int bit) {
        return node + "|" + port + "|" + bit;
    }

    private static int[] toArray(List<Integer> values) {
        int[] array = new int[values.size()];
        for (int index = 0; index < array.length; index++) {
            array[index] = values.get(index);
        }
        return array;
    }

    private static int kindOf(String type) {
        return switch (type) {
            case "AND" -> 0;
            case "OR" -> 1;
            case "NOT" -> 2;
            case "NAND" -> 3;
            case "NOR" -> 4;
            case "XOR" -> 5;
            case "XNOR" -> 6;
            default -> -1;
        };
    }

    /**
     * Runs the fixed point. The state is one bit per signal packed into longs, so a pass touches
     * each gate once and the equality check is a short array comparison rather than a formatted
     * string of the whole circuit.
     */
    Map<Integer, Map<String, int[]>> evaluate(Map<Integer, int[]> inputsByNode) {
        int words = (signalCount + 63) / 64;
        long[] state = new long[Math.max(1, words)];
        long[] next = new long[Math.max(1, words)];

        for (int pass = 0; pass < CircuitSimulator.maxIterations(); pass++) {
            long[] previous = state;
            System.arraycopy(previous, 0, next, 0, previous.length);
            for (int index = 0; index < inputSignal.length; index++) {
                int signal = inputSignal[index];
                if (signal < 0) {
                    continue;
                }
                int[] bits = inputsByNode.get(inputNode[index]);
                set(next, signal, bits != null && inputBit[index] < bits.length && bits[inputBit[index]] != 0);
            }
            for (int gate = 0; gate < gateOut.length; gate++) {
                int out = gateOut[gate];
                if (out < 0) {
                    continue;
                }
                boolean left = gateLeft[gate] >= 0 && get(previous, gateLeft[gate]);
                boolean right = gateRight[gate] >= 0 && get(previous, gateRight[gate]);
                boolean value = switch (gateKind[gate]) {
                    case 0 -> left && right;
                    case 1 -> left || right;
                    case 2 -> !left;
                    case 3 -> !(left && right);
                    case 4 -> !(left || right);
                    case 5 -> left ^ right;
                    default -> !(left ^ right);
                };
                set(next, out, value);
            }
            boolean stable = Arrays.equals(previous, next);
            long[] swap = state;
            state = next;
            next = swap;
            if (stable) {
                break;
            }
        }

        Map<Integer, Map<String, int[]>> result = new LinkedHashMap<>();
        for (Sink sink : outputSinks) {
            int[] bits = result.computeIfAbsent(sink.node(), key -> new HashMap<>())
                    .computeIfAbsent(sink.port(), key -> new int[sink.width()]);
            if (sink.bit() < bits.length) {
                bits[sink.bit()] = sink.signal() >= 0 && get(state, sink.signal()) ? 1 : 0;
            }
        }
        return result;
    }

    private static boolean get(long[] state, int signal) {
        return (state[signal >>> 6] & (1L << (signal & 63))) != 0L;
    }

    private static void set(long[] state, int signal, boolean value) {
        long mask = 1L << (signal & 63);
        int word = signal >>> 6;
        if (value) {
            state[word] |= mask;
        } else {
            state[word] &= ~mask;
        }
    }
}
