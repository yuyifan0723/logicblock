package com.logicblock;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The memory cell: a component an author wires into a design, which latches its data input on a rising clock
 * edge while load is high. The packaging table no longer installs one on its own - storage belongs to the
 * memory bank's own panel - so these designs place the node explicitly, and an old file that already has one
 * keeps working.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class MemoryCellGameTests {

    private static CircuitDef.Node cellOf(CircuitDef def) {
        for (CircuitDef.Node node : def.nodes) {
            if (CircuitDef.MEMORY_TYPE.equals(node.type)) {
                return node;
            }
        }
        return null;
    }

    /** Builds a design with D, LOAD and CLOCK inputs feeding the cell and Q coming out of it. */
    private static CircuitDef wired(GameTestHelper helper) {
        CircuitDef def = CircuitDef.blank("Cell");
        CircuitDef.Node cell = def.addNode(CircuitDef.MEMORY_TYPE, "MEM", 250, 210, CircuitColors.DEFAULT, 1);
        helper.assertTrue(cellOf(def) == cell, "the author placed the cell the design runs on");

        CircuitDef.Node data = def.addNode("INPUT", "D", 0, 0, 3, 4);
        CircuitDef.Node load = def.addNode("INPUT", "L", 0, 70, 4, 1);
        CircuitDef.Node clock = def.addNode("INPUT", "C", 0, 140, 2, 1);
        CircuitDef.Node out = def.addNode("OUTPUT", "Q", 340, 0, 5, 4);
        for (int bit = 0; bit < 4; bit++) {
            def.connect(CircuitDef.End.of(data.id, "y", bit), CircuitDef.End.of(cell.id, "d", bit));
            def.connect(CircuitDef.End.of(cell.id, "q", bit), CircuitDef.End.of(out.id, "a", bit));
        }
        def.connect(CircuitDef.End.of(load.id, "y", 0), CircuitDef.End.of(cell.id, "ld", 0));
        def.connect(CircuitDef.End.of(clock.id, "y", 0), CircuitDef.End.of(cell.id, "clk", 0));
        def.refreshPorts();
        return def;
    }

    private static int step(GameTestHelper helper, CircuitDef def, int data, int load, int clock) {
        Map<Integer, int[]> inputs = new HashMap<>();
        for (CircuitDef.Node node : def.nodes) {
            if (!"INPUT".equals(node.type)) {
                continue;
            }
            int value = switch (node.label) {
                case "D" -> data;
                case "L" -> load;
                case "C" -> clock;
                default -> 0;
            };
            inputs.put(node.id, CircuitSimulator.valueToBits(value, node.bits));
        }
        Map<String, int[]> outputs = CircuitSimulator.collectOutputs(def,
                CircuitSimulator.evaluateStep(def, inputs));
        int[] q = outputs.get("Q");
        helper.assertTrue(q != null, "the design should expose Q");
        return CircuitSimulator.bitsToValue(q);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theCellLatchesOnARisingClockEdge(GameTestHelper helper) {
        CircuitDef def = wired(helper);
        int seen;

        seen = step(helper, def, 5, 1, 0);
        helper.assertTrue(seen == 0, "no edge means no store, saw " + seen);

        seen = step(helper, def, 5, 1, 1);
        helper.assertTrue(seen == 0, "the edge commits for the next tick, saw " + seen);

        seen = step(helper, def, 9, 1, 1);
        helper.assertTrue(seen == 5, "the cell should hold 5 while data moves on, saw " + seen);

        seen = step(helper, def, 12, 1, 1);
        helper.assertTrue(seen == 5, "a held clock must not re-latch, saw " + seen);

        seen = step(helper, def, 12, 1, 0);
        helper.assertTrue(seen == 5, "falling keeps the value, saw " + seen);

        seen = step(helper, def, 12, 1, 1);
        helper.assertTrue(seen == 5, "this edge stores 12 for next tick, saw " + seen);

        seen = step(helper, def, 6, 1, 0);
        helper.assertTrue(seen == 12, "12 should now be visible, saw " + seen);

        seen = step(helper, def, 6, 0, 1);
        helper.assertTrue(seen == 12, "load low blocks the edge, saw " + seen);

        seen = step(helper, def, 6, 1, 0);
        helper.assertTrue(seen == 12, "the blocked edge stored nothing, saw " + seen);

        seen = step(helper, def, 6, 1, 1);
        helper.assertTrue(seen == 12, "this edge finally latches the 6, saw " + seen);

        seen = step(helper, def, 3, 1, 0);
        helper.assertTrue(seen == 6, "the 6 should appear one tick late, saw " + seen);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void loadLowBlocksTheEdge(GameTestHelper helper) {
        CircuitDef def = wired(helper);
        step(helper, def, 1, 0, 0);
        step(helper, def, 7, 0, 1);
        int held = step(helper, def, 7, 0, 0);
        helper.assertTrue(held == 0, "an edge with load low must not store, got " + held);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theEditorAddsNoCellAndAnAuthorPlacedOneIsDeletable(GameTestHelper helper) {
        helper.assertTrue(cellOf(CircuitDef.blank("Fresh")) == null,
                "opening the packaging table must not drop a memory cell onto the canvas");
        helper.assertTrue(cellOf(CircuitDef.fromJson("{\"name\":\"Empty\",\"nodes\":[]}")) == null,
                "and reading an old file with no cell must not add one either");

        CircuitDef def = wired(helper);
        CircuitDef.Node cell = cellOf(def);
        def.removeNode(cell.id);
        helper.assertTrue(cellOf(def) == null, "a cell the author placed is theirs to remove");

        // Opening a design in the table must not address it. The uuid arrives when the player commits the
        // design, which is what keeps a player who opens the editor a hundred times from leaving a hundred
        // numbered programs behind.
        helper.assertTrue("-".equals(def.identity()),
                "an unsaved design carries no uuid, got " + def.identity());
        def.ensureIdentity();
        String identity = def.identity();
        helper.assertTrue(identity.length() > 20, "committing a design gives it a uuid, got " + identity);
        def.ensureIdentity();
        helper.assertTrue(def.identity().equals(identity), "and committing it again keeps the same one");
        helper.assertTrue(CircuitDef.fromJson(def.toJson()).identity().equals(identity),
                "the uuid must survive saving and loading");

        CircuitDef legacy = CircuitDef.fromJson(
                "{\"name\":\"Old\",\"nodes\":[{\"id\":0,\"type\":\"MEM\",\"x\":0,\"y\":0}]}");
        helper.assertTrue(cellOf(legacy) != null, "a file that already has a cell keeps it");
        helper.assertTrue("-".equals(legacy.identity()),
                "but reading a file does not address it, got " + legacy.identity());
        legacy.ensureIdentity();
        helper.assertTrue(legacy.identity().length() > 20, "committing it is what gives it a uuid");
        helper.succeed();
    }
}
