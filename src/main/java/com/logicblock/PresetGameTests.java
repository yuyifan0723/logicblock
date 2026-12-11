package com.logicblock;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The compiled evaluator has to agree with the general one everywhere, and the recogniser has to
 * see through layout rather than match drawings.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class PresetGameTests {

    private static String table(Map<String, int[]> outputs) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, int[]> entry : outputs.entrySet()) {
            text.append(entry.getKey()).append('=');
            for (int bit : entry.getValue()) {
                text.append(bit != 0 ? '1' : '0');
            }
            text.append(';');
        }
        return text.toString();
    }

    private static Map<Integer, int[]> setInputs(CircuitDef circuit, int index) {
        Map<Integer, int[]> inputs = new HashMap<>();
        int cursor = 0;
        for (CircuitDef.Node node : circuit.nodes) {
            if (!"INPUT".equals(node.type)) {
                continue;
            }
            int bits = Math.max(1, node.bits);
            int[] values = new int[bits];
            for (int bit = 0; bit < bits; bit++) {
                values[bit] = (index >> (cursor + bit)) & 1;
            }
            inputs.put(node.id, values);
            cursor += bits;
        }
        return inputs;
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void everyPresetEvaluatesTheSameBothWays(GameTestHelper helper) {
        int checked = 0;
        for (Map.Entry<String, CircuitDef> preset : CircuitPresets.all().entrySet()) {
            CircuitDef circuit = preset.getValue();
            helper.assertTrue(CircuitSimulator.usesFastPath(circuit),
                    preset.getKey() + " should take the compiled path");
            int combinations = 1 << inputBits(circuit);
            for (int index = 0; index < combinations; index++) {
                Map<Integer, int[]> inputs = setInputs(circuit, index);
                String fast = table(CircuitSimulator.collectOutputs(circuit,
                        CircuitSimulator.evaluate(circuit, inputs)));
                String slow = table(CircuitSimulator.collectOutputs(circuit,
                        CircuitSimulator.evaluateSlow(circuit, inputs)));
                helper.assertTrue(fast.equals(slow),
                        preset.getKey() + " input " + index + " differs: fast " + fast + " slow " + slow);
            }
            checked += combinations;
        }
        helper.assertTrue(checked >= 16, "the sweep must actually cover the presets, got " + checked);
        helper.succeed();
    }

    private static int inputBits(CircuitDef circuit) {
        int bits = 0;
        for (CircuitDef.Node node : circuit.nodes) {
            if ("INPUT".equals(node.type)) {
                bits += Math.max(1, node.bits);
            }
        }
        return bits;
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aRedrawnHalfAdderIsStillRecognised(GameTestHelper helper) {
        // Built by hand at different positions, with different labels on the gates.
        CircuitDef def = CircuitDef.blank("My Adder");
        CircuitDef.Node a = def.addNode("INPUT", "A", 500, 120, 2, 1);
        CircuitDef.Node b = def.addNode("INPUT", "B", 40, 400, 5, 1);
        CircuitDef.Node sumGate = def.addNode("XOR", "DIFF", 900, 40, 1, 1);
        CircuitDef.Node carryGate = def.addNode("AND", "CARRY_GATE", 60, 660, 4, 1);
        CircuitDef.Node sum = def.addNode("OUTPUT", "S", 10, 10, 3, 1);
        CircuitDef.Node carry = def.addNode("OUTPUT", "C", 999, 999, 2, 1);
        def.connect(CircuitDef.End.of(a.id, "y", 0), CircuitDef.End.of(sumGate.id, "a", 0));
        def.connect(CircuitDef.End.of(b.id, "y", 0), CircuitDef.End.of(sumGate.id, "b", 0));
        def.connect(CircuitDef.End.of(sumGate.id, "y", 0), CircuitDef.End.of(sum.id, "a", 0));
        def.connect(CircuitDef.End.of(a.id, "y", 0), CircuitDef.End.of(carryGate.id, "b", 0));
        def.connect(CircuitDef.End.of(b.id, "y", 0), CircuitDef.End.of(carryGate.id, "a", 0));
        def.connect(CircuitDef.End.of(carryGate.id, "y", 0), CircuitDef.End.of(carry.id, "a", 0));
        def.refreshPorts();

        helper.assertTrue("Half Adder".equals(CircuitSignature.match(def)),
                "layout and gate names must not matter, got " + CircuitSignature.match(def));

        // The same wiring with one output renamed is a different function.
        CircuitDef renamed = CircuitDef.blank("Renamed");
        renamed.nodes.addAll(cloneNodes(def));
        renamed.wires.addAll(def.wires);
        renamed.nextId = def.nextId;
        renamed.refreshPorts();
        for (CircuitDef.Node node : renamed.nodes) {
            if ("S".equals(node.label)) {
                node.label = "TOTAL";
            }
        }
        renamed.refreshPorts();
        helper.assertTrue(CircuitSignature.match(renamed) == null,
                "an output name that no preset has must not match, got " + CircuitSignature.match(renamed));
        helper.succeed();
    }

    private static java.util.List<CircuitDef.Node> cloneNodes(CircuitDef source) {
        java.util.List<CircuitDef.Node> copies = new java.util.ArrayList<>();
        for (CircuitDef.Node node : source.nodes) {
            copies.add(node.copy());
        }
        return copies;
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theDecoderSelectsExactlyOneOutput(GameTestHelper helper) {
        CircuitDef decoder = CircuitPresets.create("Decoder 2to4");
        helper.assertTrue(decoder != null, "the decoder preset must exist");
        helper.assertTrue("Decoder 2to4".equals(CircuitSignature.match(decoder)),
                "a preset must match itself");

        for (int index = 0; index < 4; index++) {
            Map<String, int[]> outputs = CircuitSimulator.collectOutputs(decoder,
                    CircuitSimulator.evaluate(decoder, setInputs(decoder, index)));
            int asserted = 0;
            for (int line = 0; line < 4; line++) {
                int[] value = outputs.get("Y" + line);
                helper.assertTrue(value != null, "output Y" + line + " must exist");
                if (value[0] != 0) {
                    asserted++;
                    helper.assertTrue(line == index,
                            "with select " + index + " only Y" + index + " may be high, Y" + line
                                    + " was too");
                }
            }
            helper.assertTrue(asserted == 1, "exactly one line high, got " + asserted);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void statefulCircuitsKeepTheGeneralPath(GameTestHelper helper) {
        CircuitDef withCell = CircuitDef.blank("With Cell");
        // The editor no longer installs a cell, so a design that wants one places it here.
        CircuitDef.Node cell = withCell.addNode(CircuitDef.MEMORY_TYPE, "MEM", 250, 210,
                CircuitColors.DEFAULT, 4);
        CircuitDef.Node out = withCell.addNode("OUTPUT", "Q", 400, 0, 2, 4);
        withCell.connect(CircuitDef.End.of(cell.id, "q", 0), CircuitDef.End.of(out.id, "a", 0));
        withCell.refreshPorts();
        helper.assertTrue(!CircuitSimulator.usesFastPath(withCell),
                "the memory cell needs state, so it must not take the compiled path");
        helper.assertTrue(CircuitSignature.of(withCell) == null,
                "a design with no inputs has no truth table");

        CircuitDef gatesOnly = CircuitDef.blank("Gates");
        CircuitDef.Node a = gatesOnly.addNode("INPUT", "A", 0, 0, 3, 1);
        CircuitDef.Node y = gatesOnly.addNode("OUTPUT", "Y", 300, 0, 2, 1);
        CircuitDef.Node not = gatesOnly.addNode("NOT", "N", 150, 0, 5, 1);
        gatesOnly.connect(CircuitDef.End.of(a.id, "y", 0), CircuitDef.End.of(not.id, "a", 0));
        gatesOnly.connect(CircuitDef.End.of(not.id, "y", 0), CircuitDef.End.of(y.id, "a", 0));
        gatesOnly.refreshPorts();
        helper.assertTrue(CircuitSimulator.usesFastPath(gatesOnly), "plain gates compile");
        helper.assertTrue(CircuitSignature.match(gatesOnly) == null,
                "an inverter is not one of the presets, got " + CircuitSignature.match(gatesOnly));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theRecognitionTrophyIsLoaded(GameTestHelper helper) {
        var holder = helper.getLevel().getServer().getAdvancements().get(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "recognised"));
        helper.assertTrue(holder != null, "the recognition trophy must load from its json");
        Object instance = holder.value().criteria().get("recognise").triggerInstance();
        helper.assertTrue(instance instanceof StorageEventTrigger.Instance
                        && StorageEventTrigger.RECOGNISE_PRESET
                                .equals(((StorageEventTrigger.Instance) instance).event()),
                "its criterion must decode to the recognition event, got " + instance);
        helper.assertTrue(holder.value().parent().isPresent(), "and it must hang off the circuit line");
        helper.succeed();
    }

    /** A design built around a half adder, wired by port name so the kernel has something to read. */
    private static CircuitDef hostAround(CircuitDef inner, String... outs) {
        CircuitDef host = CircuitDef.blank("host");
        CircuitDef.Node a = host.addNode("INPUT", "A", 20, 20, 3, 1);
        CircuitDef.Node b = host.addNode("INPUT", "B", 20, 100, 4, 1);
        CircuitDef.Node chip = host.addNode("CHIP", inner.name, 180, 60, 5, 1);
        chip.chip = inner;
        host.connect(CircuitDef.End.of(a.id, "y", 0), CircuitDef.End.of(chip.id, "A", 0));
        host.connect(CircuitDef.End.of(b.id, "y", 0), CircuitDef.End.of(chip.id, "B", 0));
        int y = 20;
        for (String port : outs) {
            CircuitDef.Node out = host.addNode("OUTPUT", port, 380, y, 2, 1);
            host.connect(CircuitDef.End.of(chip.id, port, 0), CircuitDef.End.of(out.id, "a", 0));
            y += 80;
        }
        host.refreshPorts();
        return host;
    }

    private static CircuitDef orGateDesign() {
        CircuitDef def = CircuitDef.blank("A or B");
        CircuitDef.Node a = def.addNode("INPUT", "A", 20, 20, 3, 1);
        CircuitDef.Node b = def.addNode("INPUT", "B", 20, 100, 4, 1);
        CircuitDef.Node or = def.addNode("OR", "OR", 180, 60, 5, 1);
        CircuitDef.Node y = def.addNode("OUTPUT", "Y", 340, 60, 2, 1);
        def.connect(CircuitDef.End.of(a.id, "y", 0), CircuitDef.End.of(or.id, "a", 0));
        def.connect(CircuitDef.End.of(b.id, "y", 0), CircuitDef.End.of(or.id, "b", 0));
        def.connect(CircuitDef.End.of(or.id, "y", 0), CircuitDef.End.of(y.id, "a", 0));
        def.refreshPorts();
        return def;
    }

    private static java.util.Map<String, int[]> inputs(int a, int b) {
        return java.util.Map.of("A", new int[] {a}, "B", new int[] {b});
    }

    /** Recognition has to buy something, and what it buys here is skipping the gate walk. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aRecognisedChipEvaluatesAsAFormula(GameTestHelper helper) {
        CircuitDef host = hostAround(CircuitPresets.create("Half Adder"), "S", "C");
        helper.assertTrue(PresetKernels.forChip(CircuitPresets.create("Half Adder")) != null,
                "the half adder has a kernel");
        PresetKernels.resetHits();
        int wrong = 0;
        for (int index = 0; index < 4; index++) {
            int a = index & 1;
            int b = (index >> 1) & 1;
            java.util.Map<String, int[]> answers = CircuitSimulator.evaluateChip(host, inputs(a, b));
            if (answers.get("S")[0] != (a ^ b) || answers.get("C")[0] != (a & b)) {
                wrong++;
            }
        }
        helper.assertTrue(wrong == 0, "sum and carry agree over all four pairs, " + wrong + " differed");
        helper.assertTrue(PresetKernels.hits() >= 4, "the formula path ran, hits "
                + PresetKernels.hits());
        helper.succeed();
    }

    /** The negative leg: an unrecognised design must still settle, and must not count as a hit. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void anUnknownDesignStillWalksItsGates(GameTestHelper helper) {
        CircuitDef inner = orGateDesign();
        helper.assertTrue(PresetKernels.forChip(inner) == null, "an OR is not one of the presets");
        CircuitDef host = hostAround(inner, "Y");
        PresetKernels.resetHits();
        int wrong = 0;
        for (int index = 0; index < 4; index++) {
            int a = index & 1;
            int b = (index >> 1) & 1;
            if (CircuitSimulator.evaluateChip(host, inputs(a, b)).get("Y")[0] != (a | b)) {
                wrong++;
            }
        }
        helper.assertTrue(wrong == 0, "the netlist still gets OR right, " + wrong + " differed");
        helper.assertTrue(PresetKernels.hits() == 0, "and no kernel was used, hits "
                + PresetKernels.hits());
        helper.succeed();
    }

    /** Every shipped preset with a kernel has to compute the same answers as its own netlist. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theKernelsMatchTheDesignsTheyWereCutFrom(GameTestHelper helper) {
        helper.assertTrue(PresetKernels.kernelCount() == CircuitPresets.all().size(),
                "every preset should have a kernel, got " + PresetKernels.kernelCount() + " of "
                        + CircuitPresets.all().size());
        int checked = 0;
        for (String name : CircuitPresets.all().keySet()) {
            CircuitDef preset = CircuitPresets.create(name);
            PresetKernels.Kernel kernel = PresetKernels.forChip(preset);
            helper.assertTrue(kernel != null, name + " must resolve to a kernel");
            if (kernel == null) {
                continue;
            }
            for (int index = 0; index < 4; index++) {
                int a = index & 1;
                int b = (index >> 1) & 1;
                java.util.Map<String, int[]> byGates = CircuitSimulator.evaluateChip(preset, inputs(a, b));
                java.util.Map<String, int[]> byFormula = kernel.apply(inputs(a, b));
                for (String port : byFormula.keySet()) {
                    helper.assertTrue(byGates.get(port) != null
                                    && byGates.get(port)[0] == byFormula.get(port)[0],
                            name + " port " + port + " disagreed at " + a + ',' + b + ", got "
                                    + byGates.get(port)[0] + " against " + byFormula.get(port)[0]);
                    checked++;
                }
            }
        }
        helper.assertTrue(checked >= 24, "a real number of ports compared, got " + checked);
        helper.succeed();
    }

    /**
     * The editor previews on the render thread while placed chips settle on the server thread, and both
     * reach the same static compile cache. This keeps the two honest with each other: every round must
     * agree with the general evaluator. It is a smoke test rather than a proof of the locking it now runs
     * against, since an unsynchronised weak map is not guaranteed to misbehave inside a single run.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 400)
    public static void theCompileCacheSurvivesTwoThreads(GameTestHelper helper) throws InterruptedException {
        java.util.List<Throwable> broken = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.util.concurrent.atomic.AtomicInteger answered = new java.util.concurrent.atomic.AtomicInteger();
        Runnable body = () -> {
            for (int round = 0; round < 150; round++) {
                try {
                    CircuitDef circuit = CircuitPresets.create("Half Adder");
                    Map<Integer, int[]> inputs = setInputs(circuit, round & 3);
                    String fast = table(CircuitSimulator.collectOutputs(circuit,
                            CircuitSimulator.evaluate(circuit, inputs)));
                    String slow = table(CircuitSimulator.collectOutputs(circuit,
                            CircuitSimulator.evaluateSlow(circuit, inputs)));
                    if (!fast.equals(slow)) {
                        broken.add(new IllegalStateException("fast " + fast + " but slow " + slow));
                    }
                    answered.incrementAndGet();
                } catch (Throwable thrown) {
                    broken.add(thrown);
                }
            }
        };
        Thread preview = new Thread(body, "logicblock-preview");
        Thread world = new Thread(body, "logicblock-world");
        preview.start();
        world.start();
        preview.join(20000L);
        world.join(20000L);
        helper.assertTrue(!preview.isAlive() && !world.isAlive(), "both threads must finish");
        helper.assertTrue(broken.isEmpty(), "concurrent evaluation must stay correct, got " + broken);
        helper.assertTrue(answered.get() == 300, "every round must answer, got " + answered.get());
        helper.succeed();
    }
}
