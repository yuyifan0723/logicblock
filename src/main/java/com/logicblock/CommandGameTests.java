package com.logicblock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The command family from the design, tested as something an operator actually types rather than as a
 * tree of nodes that exists. Two things were unproven before this: that the attenuation knob reaches the
 * cable solver, and that the command asks for the operator permission the design says it needs.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class CommandGameTests {

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theAttenuationKnobReachesTheSolver(GameTestHelper helper) {
        int previous = CableSettings.blocksPerLossPoint();
        var server = helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                "logicblock cable loss 6");
        helper.assertTrue(CableSettings.blocksPerLossPoint() == 6,
                "and the setting must follow, got " + CableSettings.blocksPerLossPoint());

        // The solver reads the same value, so a bus now survives twice the distance it used to.
        helper.assertTrue(DiagnosticView.reachBlocks(CableType.LOSSY_4,
                        CableSettings.blocksPerLossPoint()) == 15 * 6,
                "reach must move with the knob, got " + DiagnosticView.reachBlocks(CableType.LOSSY_4,
                        CableSettings.blocksPerLossPoint()));
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                "logicblock cable loss 2");
        helper.assertTrue(CableSettings.blocksPerLossPoint() == 2, "and can be put back");
        CableSettings.setBlocksPerLossPoint(previous);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theCommandsAreOperatorOnly(GameTestHelper helper) {
        var root = helper.getLevel().getServer().getCommands().getDispatcher().getRoot()
                .getChild("logicblock");
        helper.assertTrue(root != null, "the root command must exist");
        if (root == null) {
            return;
        }
        var server = helper.getLevel().getServer();
        var stranger = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        // The root itself is open so a plain player can read the guide; what has to refuse is each group
        // that changes shared state, and the guide leg in GuideGameTests pins the other half.
        for (String group : new String[] {"cable", "storage", "disk", "chip", "computer"}) {
            var node = root.getChild(group);
            helper.assertTrue(node != null, "the " + group + " group has to be offered");
            helper.assertTrue(node.getRequirement().test(server.createCommandSourceStack()),
                    "an operator may use " + group);
            helper.assertTrue(!node.getRequirement().test(stranger.createCommandSourceStack()),
                    "a player who is not opped may not use " + group + ", which is what the design asks for");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void tabCompletionListsTheGroups(GameTestHelper helper) {
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        Set<String> groups = offered(dispatcher, helper, "logicblock ");
        helper.assertTrue(groups.contains("cable") && groups.contains("storage")
                        && groups.contains("disk") && groups.contains("chip"),
                "the four groups must be offered, got " + groups);
        Set<String> disk = offered(dispatcher, helper, "logicblock disk ");
        helper.assertTrue(disk.containsAll(Set.of("list", "info", "view", "unused", "delete")),
                "disk must complete all five actions, got " + disk);
        Set<String> storage = offered(dispatcher, helper, "logicblock storage ");
        helper.assertTrue(storage.containsAll(Set.of("registerCapacity", "stickSize", "diskSize",
                        "heapMemory", "virtualMemory", "terminalUpload")),
                "storage must complete every knob in the design, got " + storage);
        helper.succeed();
    }

    /** The design says Tab completes a disk identifier, so it has to come from the installed images. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void tabCompletionOffersInstalledImages(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        try (DiskStore store = DiskStore.open(id, 4 * 1024)) {
            store.format();
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }
        try {
            Set<String> offered = offered(helper.getLevel().getServer().getCommands().getDispatcher(),
                    helper, "logicblock disk info ");
            helper.assertTrue(offered.contains(id.toString()),
                    "an installed image must be offered by its identifier, got " + offered);
        } finally {
            try {
                DiskStore.deleteImage(id.toString());
            } catch (IOException e) {
                LogicBlockMod.LOGGER.warn("cleanup failed for {}", id, e);
            }
        }
        helper.succeed();
    }

    /**
     * What the client would see when it presses Tab: brigadier's own completion path, asked for the
     * suggestions at the end of a partially typed command.
     */
    private static Set<String> offered(CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher,
            GameTestHelper helper, String prefix) {
        Set<String> found = new LinkedHashSet<>();
        var parsed = dispatcher.parse(prefix, helper.getLevel().getServer().createCommandSourceStack());
        var suggestions = dispatcher.getCompletionSuggestions(parsed).join();
        for (com.mojang.brigadier.suggestion.Suggestion suggestion : suggestions.getList()) {
            found.add(suggestion.getText());
        }
        return found;
    }

    /**
     * The design's cleanup flow: an operator lists what nobody has used, clicks the name in chat and gets the
     * delete command handed back with the design's name in it. Both halves were wrong before this: the click
     * suggested the info command, and a name could not address a chip for deletion at all.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aStaleChipCanBeDeletedByItsName(GameTestHelper helper) throws IOException {
        ChipRegistry.useDirectory(java.nio.file.Files.createTempDirectory("logicblock-cmd-"));
        var server = helper.getLevel().getServer();
        ChipRegistry.touch("dddddddd-0000-0000-0000-000000000001", "Half Adder",
                helper.getLevel(), new net.minecraft.core.BlockPos(1, 1, 1), 4, 3);
        for (ChipRegistry.Entry each : ChipRegistry.all()) {
            ChipRegistry.replace(each, System.currentTimeMillis() - 30L * 86400000L);
        }
        ChipRegistry.flush();
        ChipRegistry.Entry entry = ChipRegistry.find("dddddddd-0000-0000-0000-000000000001");
        helper.assertTrue(entry != null && "Half Adder".equals(entry.name()),
                "the design must be in the ledger");

        java.util.List<String> stale = new ArrayList<>();
        collectClicks(ModCommands.chipRow(entry, "chip delete"), stale);
        helper.assertTrue(stale.contains("/logicblock chip delete dddddddd-0000-0000-0000-000000000001"),
                "a cleanup row must offer the delete by identifier, got " + stale);
        helper.assertTrue(stale.contains("/logicblock chip delete \"Half Adder\""),
                "and by name, quoted because it has a space, got " + stale);
        java.util.List<String> browse = new ArrayList<>();
        collectClicks(ModCommands.chipRow(entry, "chip info"), browse);
        helper.assertTrue(browse.contains("/logicblock chip info dddddddd-0000-0000-0000-000000000001")
                        && !browse.toString().contains("delete"),
                "a browse row only offers a look, got " + browse);

        Set<String> offered = offered(server.getCommands().getDispatcher(), helper,
                "logicblock chip delete half");
        helper.assertTrue(offered.contains("\"Half Adder\""),
                "Tab has to offer the name as well, got " + offered);

        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                "logicblock chip delete \"Half Adder\"");
        helper.assertTrue(ChipRegistry.size() == 0,
                "typing the name must delete the design, left " + ChipRegistry.size());
        helper.succeed();
    }

    private static void collectClicks(net.minecraft.network.chat.Component component,
            java.util.List<String> found) {
        var event = component.getStyle().getClickEvent();
        if (event != null) {
            found.add(event.getValue());
        }
        if (component.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents contents) {
            for (Object argument : contents.getArgs()) {
                if (argument instanceof net.minecraft.network.chat.Component nested) {
                    collectClicks(nested, found);
                }
            }
        }
    }
}
