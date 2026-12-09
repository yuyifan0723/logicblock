package com.logicblock;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The truth table of a design, as a string.
 *
 * Two circuits that compute the same thing are the same circuit for the purposes of the packaging
 * table, regardless of how they are drawn: node positions, labels, gate counts and wire routing all
 * differ between people. Sorting the input and output ports by name makes the signature depend only
 * on what the design does, which is what lets a hand built adder be recognised as a half adder and
 * offered as a chip.
 */
public final class CircuitSignature {
    /** Enough input bits to cover every preset and still fit a few thousand evaluations. */
    public static final int MAX_INPUT_BITS = 12;

    private CircuitSignature() {
    }

    /** Null when the design has too many inputs to enumerate, which keeps the check cheap. */
    public static String of(CircuitDef circuit) {
        List<CircuitDef.Node> inputs = ports(circuit, "INPUT");
        List<CircuitDef.Node> outputs = ports(circuit, "OUTPUT");
        int totalBits = 0;
        for (CircuitDef.Node node : inputs) {
            totalBits += Math.max(1, node.bits);
        }
        if (totalBits == 0 || totalBits > MAX_INPUT_BITS) {
            return null;
        }

        StringBuilder table = new StringBuilder();
        for (CircuitDef.Node node : outputs) {
            table.append(node.label).append('=');
        }
        table.append(';');

        int combinations = 1 << totalBits;
        for (int index = 0; index < combinations; index++) {
            Map<Integer, int[]> inputsByNode = new HashMap<>();
            int cursor = 0;
            for (CircuitDef.Node node : inputs) {
                int bits = Math.max(1, node.bits);
                int[] values = new int[bits];
                for (int bit = 0; bit < bits; bit++) {
                    values[bit] = (index >> (cursor + bit)) & 1;
                }
                inputsByNode.put(node.id, values);
                cursor += bits;
            }
            Map<String, int[]> results = CircuitSimulator.collectOutputs(circuit,
                    CircuitSimulator.evaluate(circuit, inputsByNode));
            for (CircuitDef.Node node : outputs) {
                int[] value = results.get(node.label);
                for (int bit = 0; bit < Math.max(1, node.bits); bit++) {
                    table.append(value != null && bit < value.length && value[bit] != 0 ? '1' : '0');
                }
            }
            table.append('|');
        }
        return table.toString();
    }

    private static List<CircuitDef.Node> ports(CircuitDef circuit, String type) {
        List<CircuitDef.Node> nodes = new ArrayList<>();
        for (CircuitDef.Node node : circuit.nodes) {
            if (type.equals(node.type)) {
                nodes.add(node);
            }
        }
        // By label rather than by id, so redrawing the same design cannot change the signature.
        nodes.sort(Comparator.comparing(node -> node.label == null ? "" : node.label));
        return nodes;
    }

    /** The preset a design matches, or null when it computes something new. */
    public static String match(CircuitDef circuit) {
        String signature = of(circuit);
        if (signature == null) {
            return null;
        }
        for (Map.Entry<String, CircuitDef> preset : CircuitPresets.all().entrySet()) {
            if (signature.equals(of(preset.getValue()))) {
                return preset.getKey();
            }
        }
        return null;
    }

    /** Signatures of the built-in designs, for the packaging table's suggestion line. */
    public static Map<String, String> presets() {
        Map<String, String> signatures = new LinkedHashMap<>();
        for (Map.Entry<String, CircuitDef> preset : CircuitPresets.all().entrySet()) {
            String signature = of(preset.getValue());
            if (signature != null) {
                signatures.put(preset.getKey(), signature);
            }
        }
        return signatures;
    }
}
