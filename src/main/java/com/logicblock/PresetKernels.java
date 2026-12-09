package com.logicblock;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import javax.annotation.Nullable;

/**
 * Closed form evaluation for a design that turns out to be one of the built in blocks.
 *
 * This is the payoff of preset recognition, and it is the second half of the design's performance ask:
 * recognising a hand built full adder is only worth something if the recognised thing then stops being
 * simulated gate by gate. A truth table match means the answer is a couple of bit operations, so the
 * netlist is skipped entirely rather than settled into.
 *
 * Only nested chips take this path. A design placed as a block still evaluates normally, because other
 * code reads the values on its interior nodes for the diagnostic view, and a shortcut that never
 * computed them would show an empty schematic.
 */
public final class PresetKernels {
    /** One recognised block, evaluated from its port names rather than its wiring. */
    interface Kernel {
        Map<String, int[]> apply(Map<String, int[]> inputs);
    }

    private static final Map<String, Kernel> KERNELS = kernels();
    /** Matched once per design, then remembered. The sentinel stands for "this computes something new". */
    private static final Kernel NONE = (inputs) -> Map.of();
    private static final Map<CircuitDef, Kernel> CACHE = new WeakHashMap<>();
    private static long hits;

    private PresetKernels() {
    }

    private static Map<String, Kernel> kernels() {
        Map<String, Kernel> out = new HashMap<>();
        out.put("AND Demo", (inputs) -> {
            int a = bit(inputs, "A");
            int b = bit(inputs, "B");
            return Map.of("Y", new int[] {a & b});
        });
        out.put("Half Adder", (inputs) -> {
            int a = bit(inputs, "A");
            int b = bit(inputs, "B");
            return Map.of("S", new int[] {a ^ b}, "C", new int[] {a & b});
        });
        out.put("Full Adder", (inputs) -> {
            int a = bit(inputs, "A");
            int b = bit(inputs, "B");
            int carryIn = bit(inputs, "Cin");
            int drawn = a ^ b;
            return Map.of("S", new int[] {drawn ^ carryIn},
                    "Cout", new int[] {(a & b) | (carryIn & drawn)});
        });
        out.put("Decoder 2to4", (inputs) -> {
            int a = bit(inputs, "A");
            int b = bit(inputs, "B");
            int selected = (b << 1) | a;
            Map<String, int[]> wires = new HashMap<>();
            for (int index = 0; index < 4; index++) {
                wires.put("Y" + index, new int[] {index == selected ? 1 : 0});
            }
            return wires;
        });
        return Map.copyOf(out);
    }

    /** The kernel for a design, evaluating and caching the truth table match the first time. */
    @Nullable
    public static Kernel forChip(CircuitDef chip) {
        if (chip == null) {
            return null;
        }
        Kernel cached = CACHE.get(chip);
        if (cached != null) {
            return cached == NONE ? null : cached;
        }
        String preset = CircuitSignature.match(chip);
        Kernel found = preset == null ? null : KERNELS.get(preset);
        CACHE.put(chip, found == null ? NONE : found);
        return found;
    }

    static Map<String, int[]> run(Kernel kernel, Map<String, int[]> inputs) {
        hits++;
        return kernel.apply(inputs);
    }

    private static int bit(Map<String, int[]> inputs, String port) {
        int[] value = inputs.get(port);
        return value == null || value.length == 0 ? 0 : value[0] & 1;
    }

    public static long hits() {
        return hits;
    }

    public static void resetHits() {
        hits = 0;
    }

    public static int kernelCount() {
        return KERNELS.size();
    }

    /** Tests only: the cache is keyed on the design, so a mutated design must not inherit one. */
    public static void forget(CircuitDef chip) {
        CACHE.remove(chip);
    }
}
