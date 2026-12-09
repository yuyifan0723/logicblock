package com.logicblock;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/**
 * A drawn circuit used as a word transform, which is what the design means by programming the input
 * and output semantics of a storage machine with gate logic.
 *
 * The contract is positional and boring on purpose: the machine's word fills the design's input ports
 * in order, lowest port taking the low bits, and the output ports concatenate back in order. Anything
 * cleverer would need a wiring diagram inside a panel that already has one.
 *
 * A machine without a program is not broken; it just reads its bus word directly, which is the default
 * the design asks for. The program is how an operator says "no, on this rack the low four bits are a
 * page selector and bit nine is write enable" without waiting for a code change.
 */
public final class MachineProgram {
    /** Enough for the widest bus in the mod, and a guard against a design with a thousand ports. */
    public static final int MAX_BITS = 256;

    private final CircuitDef circuit;
    private final List<CircuitDef.Port> inputs;
    private final List<CircuitDef.Port> outputs;
    private final int inputBits;
    private final int outputBits;

    private MachineProgram(CircuitDef circuit) {
        this.circuit = circuit;
        this.inputs = List.copyOf(circuit.inputs);
        this.outputs = List.copyOf(circuit.outputs);
        this.inputBits = total(this.inputs);
        this.outputBits = total(this.outputs);
    }

    private static int total(List<CircuitDef.Port> ports) {
        int bits = 0;
        for (CircuitDef.Port port : ports) {
            bits += Math.max(1, port.bits);
        }
        return Math.min(MAX_BITS, bits);
    }

    /** The program carried by a chip item, or null when the stack is not a usable design. */
    @Nullable
    public static MachineProgram of(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof CircuitItem)) {
            return null;
        }
        CircuitDef def = CircuitItem.getCircuit(stack);
        if (def == null || def.outputs.isEmpty()) {
            // A design with no outputs cannot say anything, so it is not a program.
            return null;
        }
        def.refreshPorts();
        return new MachineProgram(def);
    }

    /** A program stored in a block, which is how it survives a chunk reload. */
    @Nullable
    public static MachineProgram fromNbt(CompoundTag tag, String key) {
        if (!tag.contains(key)) {
            return null;
        }
        CircuitDef def = CircuitDef.fromJson(tag.getString(key));
        return def == null || def.outputs.isEmpty() ? null : new MachineProgram(def);
    }

    public BigInteger apply(BigInteger word) {
        Map<String, int[]> given = new LinkedHashMap<>();
        int at = 0;
        for (CircuitDef.Port port : inputs) {
            int width = Math.max(1, port.bits);
            int[] bits = new int[width];
            for (int index = 0; index < width; index++) {
                bits[index] = word.testBit(at + index) ? 1 : 0;
            }
            given.put(port.name, bits);
            at += width;
        }
        Map<String, int[]> answers = CircuitSimulator.evaluateChip(circuit, given);
        BigInteger result = BigInteger.ZERO;
        int shift = 0;
        for (CircuitDef.Port port : outputs) {
            int width = Math.max(1, port.bits);
            int[] bits = answers.getOrDefault(port.name, new int[0]);
            for (int index = 0; index < width && index < bits.length; index++) {
                if (bits[index] != 0) {
                    result = result.setBit(shift + index);
                }
            }
            shift += width;
        }
        return result;
    }

    public int inputBits() {
        return inputBits;
    }

    public int outputBits() {
        return outputBits;
    }

    /** A one line description for the panel: what the design is called and which ports it uses. */
    public String describe() {
        StringBuilder text = new StringBuilder(circuit.name);
        text.append(" in ").append(portNames(inputs)).append(" out ").append(portNames(outputs));
        return text.toString();
    }

    private static String portNames(List<CircuitDef.Port> ports) {
        if (ports.isEmpty()) {
            return "-";
        }
        StringBuilder text = new StringBuilder();
        for (CircuitDef.Port port : ports) {
            if (text.length() > 0) {
                text.append('+');
            }
            text.append(port.name).append(':').append(Math.max(1, port.bits));
        }
        return text.toString();
    }

    /**
     * The slot half: a machine owns one of these, installs from whatever chip is in hand, and keeps the
     * design in its own data rather than holding the item, so pulling the chip out of the inventory
     * cannot silently change what a running bus means.
     */
    public static final class Slot {
        private static final String RAW = "raw";
        @Nullable
        private MachineProgram program;
        private String label = RAW;

        public boolean install(ItemStack stack) {
            MachineProgram candidate = MachineProgram.of(stack);
            if (candidate == null) {
                return false;
            }
            program = candidate;
            label = candidate.describe();
            return true;
        }

        public void clear() {
            program = null;
            label = RAW;
        }

        public boolean isEmpty() {
            return program == null;
        }

        @Nullable
        public MachineProgram get() {
            return program;
        }

        /** Pass an unprogrammed slot straight through, which is the documented default. */
        public BigInteger apply(BigInteger word) {
            return program == null ? word : program.apply(word);
        }

        /** Short enough to travel to the client, which needs it for the panel but not the design. */
        public String label() {
            return label;
        }

        public int outputBits() {
            return program == null ? 0 : program.outputBits();
        }

        public void save(CompoundTag tag) {
            tag.putString("ProgramLabel", label);
            if (program == null) {
                tag.remove("Program");
                return;
            }
            tag.putString("Program", program.circuit.toJson());
        }

        public void load(CompoundTag tag) {
            program = MachineProgram.fromNbt(tag, "Program");
            String text = tag.getString("ProgramLabel");
            label = text.isEmpty() ? (program == null ? RAW : program.describe()) : text;
        }

        /** The design itself stays on the server: a chunk sync has no business carrying a schematic. */
        public void stripDesign(CompoundTag tag) {
            tag.remove("Program");
        }
    }
}
