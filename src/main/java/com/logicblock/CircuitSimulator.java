package com.logicblock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Fixed-point evaluator for a circuit graph, mirroring the HTML editor's simulation. */
public final class CircuitSimulator {
    private static final int MAX_ITERATIONS = 160;
    /** Compiled fast path per circuit, invalidated whenever the graph is rebuilt. */
    private static final java.util.WeakHashMap<CircuitDef, BitsetCircuit> COMPILED =
            new java.util.WeakHashMap<>();
    private static final int MAX_CHIP_DEPTH = 16;

    private CircuitSimulator() {
    }

    /**
     * Evaluates the circuit. {@code inputsByNode} maps INPUT node ids to their bit values;
     * nodes without an entry read zero.
     */
    public static Map<Integer, Map<String, int[]>> evaluate(CircuitDef circuit, Map<Integer, int[]> inputsByNode) {
        BitsetCircuit compiled = compiled(circuit);
        if (compiled != null) {
            Map<Integer, Map<String, int[]>> fast = compiled.evaluate(inputsByNode);
            if (fast != null) {
                return mergeInputs(circuit, inputsByNode, fast);
            }
        }
        return settle(circuit, inputsByNode, buildWireMap(circuit));
    }

    /** The general path, always, so the compiled fast path can be checked against it. */
    public static Map<Integer, Map<String, int[]>> evaluateSlow(CircuitDef circuit,
            Map<Integer, int[]> inputsByNode) {
        return settle(circuit, inputsByNode, buildWireMap(circuit));
    }

    /** True when the last evaluation of this circuit took the compiled path. */
    public static boolean usesFastPath(CircuitDef circuit) {
        return compiled(circuit) != null;
    }

    static int maxIterations() {
        return MAX_ITERATIONS;
    }

    /**
     * The bitset path is only taken when the graph has not changed since it was compiled. Editing
     * a circuit produces a new object from JSON, but the editor mutates in place, so a structural
     * stamp is kept alongside the compiled plan.
     *
     * A weak map is not thread safe and this is reached from two of them: the render thread previews the
     * design being edited while the server thread settles the chips placed in the world.
     */
    private static BitsetCircuit compiled(CircuitDef circuit) {
        int stamp = circuit.structureStamp();
        synchronized (COMPILED) {
            BitsetCircuit cached = COMPILED.get(circuit);
            if (cached != null && cached.stamp() == stamp) {
                return cached;
            }
            BitsetCircuit compiled = BitsetCircuit.compile(circuit);
            if (compiled == null) {
                COMPILED.remove(circuit);
                return null;
            }
            compiled.setStamp(stamp);
            COMPILED.put(circuit, compiled);
            return compiled;
        }
    }

    /** Input nodes report their own levels, which the general path also returns. */
    private static Map<Integer, Map<String, int[]>> mergeInputs(CircuitDef circuit,
            Map<Integer, int[]> inputsByNode, Map<Integer, Map<String, int[]>> values) {
        Map<Integer, Map<String, int[]>> result = new java.util.LinkedHashMap<>(values);
        for (CircuitDef.Node node : circuit.nodes) {
            if ("INPUT".equals(node.type)) {
                result.computeIfAbsent(node.id, key -> new java.util.HashMap<>())
                        .put("y", pad(inputsByNode.get(node.id), node.bits));
            }
        }
        return result;
    }

    /**
     * One clock of the circuit: settle combinationally, then let every memory cell latch on a
     * rising clock edge while its load pin is high. The new value appears on the next call, which
     * is what a real register does and keeps the fixed point free of a second stable state.
     */
    public static Map<Integer, Map<String, int[]>> evaluateStep(CircuitDef circuit,
            Map<Integer, int[]> inputsByNode) {
        Map<String, CircuitDef.End> wireMap = buildWireMap(circuit);
        Map<Integer, Map<String, int[]>> values = settle(circuit, inputsByNode, wireMap);
        commitMemoryCells(circuit, wireMap, values);
        return values;
    }

    private static Map<Integer, Map<String, int[]>> settle(CircuitDef circuit, Map<Integer, int[]> inputsByNode,
            Map<String, CircuitDef.End> wireMap) {
        Map<Integer, Map<String, int[]>> values = new HashMap<>();
        for (CircuitDef.Node node : circuit.nodes) {
            values.put(node.id, new HashMap<>());
        }
        for (int iteration = 0; iteration < MAX_ITERATIONS; iteration++) {
            String before = signature(values);
            Map<Integer, Map<String, int[]>> next = new HashMap<>();
            for (CircuitDef.Node node : circuit.nodes) {
                next.put(node.id, computeNode(node, wireMap, values, inputsByNode, 0));
            }
            values = next;
            if (signature(values).equals(before)) {
                break;
            }
        }
        return values;
    }

    private static void commitMemoryCells(CircuitDef circuit, Map<String, CircuitDef.End> wireMap,
            Map<Integer, Map<String, int[]>> values) {
        for (CircuitDef.Node node : circuit.nodes) {
            if (!CircuitDef.MEMORY_TYPE.equals(node.type)) {
                continue;
            }
            CircuitDef.Ports ports = CircuitDef.ports(node);
            int clock = first(readIn(node, "clk", ports, wireMap, values));
            int load = first(readIn(node, "ld", ports, wireMap, values));
            int[] data = readIn(node, "d", ports, wireMap, values);
            if (clock == 1 && !node.cellClock && load == 1) {
                node.cell = Arrays.copyOf(data, CircuitDef.MEMORY_BITS);
            }
            node.cellClock = clock == 1;
        }
    }

    /** Ports of a top-level OUTPUT node by label, taken from the evaluation result. */
    public static Map<String, int[]> collectOutputs(CircuitDef circuit, Map<Integer, Map<String, int[]>> values) {
        Map<String, int[]> result = new LinkedHashMap<>();
        for (CircuitDef.Node node : circuit.nodes) {
            if ("OUTPUT".equals(node.type)) {
                int[] value = values.getOrDefault(node.id, Map.of()).getOrDefault("a", new int[node.bits]);
                result.put(node.label, Arrays.copyOf(value, Math.max(1, node.bits)));
            }
        }
        return result;
    }

    /** Evaluates a nested chip definition with inputs keyed by the chip's input names. */
    public static Map<String, int[]> evaluateChip(CircuitDef chip, Map<String, int[]> inputsByPort) {
        return computeNodeNested(chip, inputsByPort, 1);
    }

    private static Map<String, int[]> computeNodeNested(CircuitDef chip, Map<String, int[]> inputsByPort, int depth) {
        Map<Integer, int[]> byNode = new HashMap<>();
        for (CircuitDef.Node node : chip.nodes) {
            if ("INPUT".equals(node.type)) {
                byNode.put(node.id, pad(inputsByPort.get(node.label), node.bits));
            }
        }
        Map<Integer, Map<String, int[]>> values = new HashMap<>();
        for (CircuitDef.Node node : chip.nodes) {
            values.put(node.id, new HashMap<>());
        }
        Map<String, CircuitDef.End> wireMap = buildWireMap(chip);
        for (int iteration = 0; iteration < MAX_ITERATIONS; iteration++) {
            String before = signature(values);
            Map<Integer, Map<String, int[]>> next = new HashMap<>();
            for (CircuitDef.Node node : chip.nodes) {
                next.put(node.id, computeNode(node, wireMap, values, byNode, depth));
            }
            values = next;
            if (signature(values).equals(before)) {
                break;
            }
        }
        return collectOutputs(chip, values);
    }
    private static Map<String, int[]> computeNode(CircuitDef.Node node, Map<String, CircuitDef.End> wireMap,
            Map<Integer, Map<String, int[]>> values, Map<Integer, int[]> inputsByNode, int depth) {
        CircuitDef.Ports ports = CircuitDef.ports(node);
        Map<String, int[]> out = new HashMap<>();

        switch (node.type) {
            case "INPUT" -> out.put("y", pad(inputsByNode.get(node.id), Math.max(1, node.bits)));
            case "OUTPUT" -> out.put("a", readIn(node, "a", ports, wireMap, values));
            case "MEM" -> out.put("q", pad(node.cellBits(), CircuitDef.MEMORY_BITS));
            case "CHIP" -> {
                if (node.chip != null) {
                    Map<String, int[]> chipIn = new HashMap<>();
                    for (String port : ports.ins()) {
                        chipIn.put(port, readIn(node, port, ports, wireMap, values));
                    }
                    // A design that is really one of the built in blocks is evaluated as a formula,
                    // which is the whole reason the truth table match is worth computing at all.
                    PresetKernels.Kernel kernel = depth + 1 > MAX_CHIP_DEPTH
                            ? null : PresetKernels.forChip(node.chip);
                    Map<String, int[]> chipOut = depth + 1 > MAX_CHIP_DEPTH
                            ? Map.of()
                            : kernel != null
                                    ? PresetKernels.run(kernel, chipIn)
                                    : computeNodeNested(node.chip, chipIn, depth + 1);
                    for (String port : ports.outs()) {
                        out.put(port, pad(chipOut.get(port), ports.bits().getOrDefault(port, 1)));
                    }
                }
            }
            default -> {
                int a = first(readIn(node, "a", ports, wireMap, values));
                int b = ports.ins().contains("b") ? first(readIn(node, "b", ports, wireMap, values)) : 0;
                int y = switch (node.type) {
                    case "AND" -> a & b;
                    case "OR" -> a | b;
                    case "NOT" -> a != 0 ? 0 : 1;
                    case "NAND" -> (a & b) != 0 ? 0 : 1;
                    case "NOR" -> (a | b) != 0 ? 0 : 1;
                    case "XOR" -> a ^ b;
                    case "XNOR" -> (a ^ b) != 0 ? 0 : 1;
                    default -> 0;
                };
                out.put("y", new int[] {y});
            }
        }
        return out;
    }

    private static Map<String, int[]> evaluateNested(CircuitDef chip, Map<String, int[]> inputsByPort, int depth) {
        return computeNodeNested(chip, inputsByPort, depth);
    }

    private static int[] readIn(CircuitDef.Node node, String port, CircuitDef.Ports ports,
            Map<String, CircuitDef.End> wireMap, Map<Integer, Map<String, int[]>> values) {
        int bits = Math.max(1, ports.bits().getOrDefault(port, 1));
        int[] result = new int[bits];
        for (int i = 0; i < bits; i++) {
            CircuitDef.End source = wireMap.get(node.id + "|" + port + "|" + i);
            if (source == null) {
                continue;
            }
            Map<String, int[]> sourceValues = values.get(source.node);
            if (sourceValues == null) {
                continue;
            }
            int[] arr = sourceValues.get(source.port);
            if (arr != null && source.idx >= 0 && source.idx < arr.length) {
                result[i] = arr[source.idx] != 0 ? 1 : 0;
            }
        }
        return result;
    }

    private static Map<String, CircuitDef.End> buildWireMap(CircuitDef circuit) {
        Map<String, CircuitDef.End> map = new HashMap<>();
        for (CircuitDef.Wire wire : circuit.wires) {
            map.put(wire.to.node + "|" + wire.to.port + "|" + wire.to.idx, wire.from);
        }
        return map;
    }

    private static String signature(Map<Integer, Map<String, int[]>> values) {
        StringBuilder sb = new StringBuilder();
        List<Integer> ids = new ArrayList<>(values.keySet());
        ids.sort(Integer::compareTo);
        for (int id : ids) {
            sb.append(id).append(':');
            Map<String, int[]> ports = values.get(id);
            List<String> names = new ArrayList<>(ports.keySet());
            names.sort(String::compareTo);
            for (String name : names) {
                sb.append(name).append('=').append(Arrays.toString(ports.get(name))).append(';');
            }
        }
        return sb.toString();
    }

    private static int first(int[] arr) {
        return arr.length > 0 ? arr[0] : 0;
    }

    public static int[] pad(int[] arr, int bits) {
        int size = Math.max(1, bits);
        int[] result = new int[size];
        if (arr != null) {
            System.arraycopy(arr, 0, result, 0, Math.min(arr.length, size));
        }
        return result;
    }

    public static int bitsToValue(int[] bits) {
        int value = 0;
        for (int i = 0; i < bits.length && i < 4; i++) {
            if (bits[i] != 0) {
                value |= 1 << i;
            }
        }
        return value;
    }

    public static int[] rawToBits(int raw, int bits) {
        int value = switch (bits) {
            case 1 -> raw > 0 ? 1 : 0;
            case 2 -> raw / 4;
            default -> raw;
        };
        return valueToBits(value, bits);
    }

    /** Binary representation of a value, least significant bit first. */
    public static int[] valueToBits(int value, int bits) {
        int size = Math.max(1, bits);
        int[] result = new int[size];
        for (int i = 0; i < size; i++) {
            result[i] = (value >> i) & 1;
        }
        return result;
    }

    public static int maskOf(int bits) {
        return bits == 1 ? 1 : bits == 2 ? 3 : bits >= 31 ? Integer.MAX_VALUE : (1 << bits) - 1;
    }

    public static int valueToRaw(int value, int bits) {
        int mask = bits == 1 ? 1 : bits == 2 ? 3 : 15;
        value &= mask;
        return switch (bits) {
            case 1 -> value == 0 ? 0 : 15;
            // Two-bit values map onto the four strength segments, using the top of each
            // segment so that value 3 is full strength and every value round-trips.
            case 2 -> value == 0 ? 0 : value * 4 + 3;
            default -> value;
        };
    }

    /** Convenience used by the editor's debug panel. */
    public static Map<String, int[]> simulateForDebug(CircuitDef circuit) {
        Map<Integer, int[]> inputs = new HashMap<>();
        for (CircuitDef.Node node : circuit.nodes) {
            if ("INPUT".equals(node.type)) {
                inputs.put(node.id, pad(node.debugValues(), node.bits));
            }
        }
        return collectOutputs(circuit, evaluate(circuit, inputs));
    }
}
