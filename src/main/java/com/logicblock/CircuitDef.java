package com.logicblock;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;

/**
 * A logic circuit definition. The JSON layout mirrors the standalone HTML editor
 * (.logicblock files) so circuits can be exchanged with it.
 */
public final class CircuitDef {
    public static final String FORMAT = "logicblock";
    public static final int VERSION = 1;

    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public String format = FORMAT;
    public int version = VERSION;
    public String name = "Circuit";
    public List<Port> inputs = new ArrayList<>();
    public List<Port> outputs = new ArrayList<>();
    public List<Node> nodes = new ArrayList<>();
    public List<Wire> wires = new ArrayList<>();
    public int nextId = 1;

    public static CircuitDef blank(String name) {
        CircuitDef def = new CircuitDef();
        def.name = name;
        return def;
    }

    public static CircuitDef fromJson(String json) {
        CircuitDef def = GSON.fromJson(json, CircuitDef.class);
        if (def == null) {
            throw new JsonSyntaxException("empty circuit");
        }
        def.normalize();
        return def;
    }

    public String toJson() {
        refreshPorts();
        return GSON.toJson(this);
    }

    public CircuitDef copy() {
        return fromJson(GSON.toJson(this));
    }

    private void normalize() {
        if (inputs == null) {
            inputs = new ArrayList<>();
        }
        if (outputs == null) {
            outputs = new ArrayList<>();
        }
        if (nodes == null) {
            nodes = new ArrayList<>();
        }
        if (wires == null) {
            wires = new ArrayList<>();
        }
        int maxId = 0;
        for (Node node : nodes) {
            maxId = Math.max(maxId, node.id);
            if (node.type == null) {
                node.type = "AND";
            }
            if (node.color == null) {
                node.color = CircuitColors.hex(CircuitColors.DEFAULT);
            }
            if (node.label == null) {
                node.label = node.type;
            }
            if (node.bits != 1 && node.bits != 2 && node.bits != 4) {
                node.bits = 1;
            }
            if (node.chip != null) {
                node.chip.normalize();
            }
        }
        nextId = Math.max(nextId, maxId + 1);
        // Drop wires pointing at nodes that no longer exist.
        wires.removeIf(w -> w == null || w.from == null || w.to == null
                || findNode(w.from.node) == null || findNode(w.to.node) == null);
    }

    public Node findNode(int id) {
        for (Node node : nodes) {
            if (node.id == id) {
                return node;
            }
        }
        return null;
    }

    public Node addNode(String type, String label, int x, int y, int color, int bits) {
        Node node = new Node();
        node.id = nextId++;
        node.type = type;
        node.label = label;
        node.x = x;
        node.y = y;
        node.color = CircuitColors.hex(color);
        node.bits = bits;
        nodes.add(node);
        return node;
    }

    public void removeNode(int id) {
        nodes.removeIf(n -> n.id == id);
        wires.removeIf(w -> w.from.node == id || w.to.node == id);
    }

    public Wire connect(End from, End to) {
        wires.removeIf(w -> w.to.node == to.node && w.to.port.equals(to.port) && w.to.idx == to.idx);
        Wire wire = new Wire();
        wire.from = from;
        wire.to = to;
        wires.add(wire);
        return wire;
    }

    public void removeWire(Wire wire) {
        wires.remove(wire);
    }

    /** Drops wires whose pin index no longer exists after a port width change. */
    public void removeWiresBeyondBits(int nodeId) {
        Node node = findNode(nodeId);
        if (node == null) {
            return;
        }
        Ports ports = ports(node);
        wires.removeIf(w -> {
            if (w.from != null && w.from.node == nodeId) {
                int bits = Math.max(1, ports.bits.getOrDefault(w.from.port, 1));
                if (w.from.idx >= bits || !ports.outs.contains(w.from.port)) {
                    return true;
                }
            }
            if (w.to != null && w.to.node == nodeId) {
                int bits = Math.max(1, ports.bits.getOrDefault(w.to.port, 1));
                return w.to.idx >= bits || !ports.ins.contains(w.to.port);
            }
            return false;
        });
    }

    /** Rebuild the external port list from the INPUT/OUTPUT nodes. */
    public void refreshPorts() {
        inputs.clear();
        outputs.clear();
        for (Node node : nodes) {
            if ("INPUT".equals(node.type)) {
                Port port = new Port();
                port.name = node.label;
                port.bits = node.bits;
                port.color = node.color;
                inputs.add(port);
            } else if ("OUTPUT".equals(node.type)) {
                Port port = new Port();
                port.name = node.label;
                port.bits = node.bits;
                port.color = node.color;
                outputs.add(port);
            }
        }
    }

    public static Ports ports(Node node) {
        List<String> ins = new ArrayList<>();
        List<String> outs = new ArrayList<>();
        Map<String, Integer> bits = new LinkedHashMap<>();
        if (node == null) {
            return new Ports(ins, outs, bits);
        }
        switch (node.type) {
            case "INPUT" -> {
                outs.add("y");
                bits.put("y", node.bits);
            }
            case "OUTPUT" -> {
                ins.add("a");
                bits.put("a", node.bits);
            }
            case "LATCH" -> {
                ins.add("S");
                ins.add("R");
                outs.add("Q");
                outs.add("Qn");
                bits.put("S", 1);
                bits.put("R", 1);
                bits.put("Q", 1);
                bits.put("Qn", 1);
            }
            case "NOT" -> {
                ins.add("a");
                outs.add("y");
                bits.put("a", 1);
                bits.put("y", 1);
            }
            case "CHIP" -> {
                if (node.chip != null) {
                    for (Port port : node.chip.inputs) {
                        ins.add(port.name);
                        bits.put(port.name, Math.max(1, port.bits));
                    }
                    for (Port port : node.chip.outputs) {
                        outs.add(port.name);
                        bits.put(port.name, Math.max(1, port.bits));
                    }
                }
            }
            default -> {
                ins.add("a");
                ins.add("b");
                outs.add("y");
                bits.put("a", 1);
                bits.put("b", 1);
                bits.put("y", 1);
            }
        }
        return new Ports(ins, outs, bits);
    }

    public String toNbtString() {
        return toJson();
    }

    public static CircuitDef fromNbt(CompoundTag tag, String key) {
        if (tag == null || !tag.contains(key)) {
            return null;
        }
        try {
            return fromJson(tag.getString(key));
        } catch (RuntimeException e) {
            return null;
        }
    }

    public void writeNbt(CompoundTag tag, String key) {
        tag.put(key, StringTag.valueOf(toJson()));
    }

    public record Ports(List<String> ins, List<String> outs, Map<String, Integer> bits) {
    }

    public static final class Port {
        public String name;
        public int bits = 1;
        public String color = CircuitColors.hex(CircuitColors.DEFAULT);

        public Port copy() {
            Port port = new Port();
            port.name = name;
            port.bits = bits;
            port.color = color;
            return port;
        }
    }

    public static final class Node {
        public int id;
        public String type = "AND";
        public int x;
        public int y;
        public String label = "AND";
        public String color = CircuitColors.hex(CircuitColors.DEFAULT);
        public int bits = 1;
        public CircuitDef chip;
        /** Debug input levels, editor only (never serialized). */
        public transient int[] debugValues;

        public int[] debugValues() {
            int size = Math.max(1, bits);
            if (debugValues == null || debugValues.length != size) {
                debugValues = new int[size];
            }
            return debugValues;
        }

        public Node copy() {
            Node node = new Node();
            node.id = id;
            node.type = type;
            node.x = x;
            node.y = y;
            node.label = label;
            node.color = color;
            node.bits = bits;
            node.chip = chip == null ? null : chip.copy();
            return node;
        }
    }

    public static final class Wire {
        public End from;
        public End to;
    }

    public static final class End {
        public int node;
        public String port;
        public int idx;

        public static End of(int node, String port, int idx) {
            End end = new End();
            end.node = node;
            end.port = port;
            end.idx = idx;
            return end;
        }
    }
}
