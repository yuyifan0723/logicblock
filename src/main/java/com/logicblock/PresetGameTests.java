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
        CircuitDef.Node out = withCell.addNode("OUTPUT", "Q", 400, 0, 2, 4);
        for (CircuitDef.Node node : withCell.nodes) {
            if (CircuitDef.MEMORY_TYPE.equals(node.type)) {
                withCell.connect(CircuitDef.End.of(node.id, "q", 0),
                        CircuitDef.End.of(out.id, "a", 0));
            }
        }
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
}
