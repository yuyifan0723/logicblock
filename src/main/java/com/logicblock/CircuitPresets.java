package com.logicblock;

import java.util.LinkedHashMap;
import java.util.Map;

/** Built-in circuits available in the packaging table as black-box chips. */
public final class CircuitPresets {
    private static final Map<String, CircuitDef> PRESETS = new LinkedHashMap<>();

    static {
        PRESETS.put("AND Demo", andDemo());
        PRESETS.put("Half Adder", halfAdder());
        PRESETS.put("Full Adder", fullAdder());
    }

    private CircuitPresets() {
    }

    public static Map<String, CircuitDef> all() {
        return PRESETS;
    }

    public static CircuitDef create(String name) {
        CircuitDef def = PRESETS.get(name);
        return def == null ? null : def.copy();
    }

    private static CircuitDef andDemo() {
        CircuitDef def = CircuitDef.blank("AND Demo");
        CircuitDef.Node a = def.addNode("INPUT", "A", 20, 30, 3, 1);
        CircuitDef.Node b = def.addNode("INPUT", "B", 20, 110, 4, 1);
        CircuitDef.Node and = def.addNode("AND", "AND", 170, 70, 5, 1);
        CircuitDef.Node y = def.addNode("OUTPUT", "Y", 320, 70, 2, 1);
        link(def, a, "y", 0, and, "a", 0);
        link(def, b, "y", 0, and, "b", 0);
        link(def, and, "y", 0, y, "a", 0);
        def.refreshPorts();
        return def;
    }

    private static CircuitDef halfAdder() {
        CircuitDef def = CircuitDef.blank("Half Adder");
        CircuitDef.Node a = def.addNode("INPUT", "A", 20, 30, 3, 1);
        CircuitDef.Node b = def.addNode("INPUT", "B", 20, 110, 4, 1);
        CircuitDef.Node xor = def.addNode("XOR", "XOR", 170, 20, 5, 1);
        CircuitDef.Node and = def.addNode("AND", "AND", 170, 120, 5, 1);
        CircuitDef.Node sum = def.addNode("OUTPUT", "S", 330, 20, 2, 1);
        CircuitDef.Node carry = def.addNode("OUTPUT", "C", 330, 120, 1, 1);

        link(def, a, "y", 0, xor, "a", 0);
        link(def, b, "y", 0, xor, "b", 0);
        link(def, a, "y", 0, and, "a", 0);
        link(def, b, "y", 0, and, "b", 0);
        link(def, xor, "y", 0, sum, "a", 0);
        link(def, and, "y", 0, carry, "a", 0);
        def.refreshPorts();
        return def;
    }

    private static CircuitDef fullAdder() {
        CircuitDef def = CircuitDef.blank("Full Adder");
        CircuitDef.Node a = def.addNode("INPUT", "A", 20, 30, 3, 1);
        CircuitDef.Node b = def.addNode("INPUT", "B", 20, 110, 4, 1);
        CircuitDef.Node cin = def.addNode("INPUT", "Cin", 20, 190, 5, 1);
        CircuitDef.Node xor1 = def.addNode("XOR", "XOR1", 160, 60, 5, 1);
        CircuitDef.Node xor2 = def.addNode("XOR", "XOR2", 290, 60, 5, 1);
        CircuitDef.Node and1 = def.addNode("AND", "AND1", 160, 150, 5, 1);
        CircuitDef.Node and2 = def.addNode("AND", "AND2", 290, 150, 5, 1);
        CircuitDef.Node or = def.addNode("OR", "OR", 420, 150, 5, 1);
        CircuitDef.Node sum = def.addNode("OUTPUT", "S", 560, 60, 2, 1);
        CircuitDef.Node cout = def.addNode("OUTPUT", "Cout", 560, 150, 1, 1);

        link(def, a, "y", 0, xor1, "a", 0);
        link(def, b, "y", 0, xor1, "b", 0);
        link(def, xor1, "y", 0, xor2, "a", 0);
        link(def, cin, "y", 0, xor2, "b", 0);
        link(def, xor2, "y", 0, sum, "a", 0);
        link(def, a, "y", 0, and1, "a", 0);
        link(def, b, "y", 0, and1, "b", 0);
        link(def, xor1, "y", 0, and2, "a", 0);
        link(def, cin, "y", 0, and2, "b", 0);
        link(def, and1, "y", 0, or, "a", 0);
        link(def, and2, "y", 0, or, "b", 0);
        link(def, or, "y", 0, cout, "a", 0);
        def.refreshPorts();
        return def;
    }

    private static void link(CircuitDef def, CircuitDef.Node from, String fromPort, int fromIdx,
            CircuitDef.Node to, String toPort, int toIdx) {
        def.connect(CircuitDef.End.of(from.id, fromPort, fromIdx), CircuitDef.End.of(to.id, toPort, toIdx));
    }
}
