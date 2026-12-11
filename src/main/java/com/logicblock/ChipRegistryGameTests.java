package com.logicblock;

import java.nio.file.Path;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The chip ledger an operator reads: what a placed design records, what survives a restart, and
 * what the commands see. Every case points the registry at a scratch folder first, so no test here
 * touches a real config directory.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class ChipRegistryGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    private static void isolate(GameTestHelper helper) {
        try {
            Path scratch = java.nio.file.Files.createTempDirectory("logicblock-chips-");
            ChipRegistry.useDirectory(scratch);
        } catch (java.io.IOException e) {
            helper.fail("could not make a scratch folder: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aPlacedChipRecordsItsIdentity(GameTestHelper helper) {
        isolate(helper);
        helper.setBlock(HERE, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity chip = helper.getBlockEntity(HERE);
        CircuitDef def = CircuitDef.blank("Ledger Test");
        def.addNode("INPUT", "A", 0, 0, 3, 1);
        chip.setCircuit(def);

        String uuid = chip.identity();
        helper.assertTrue(uuid != null && uuid.length() > 20, "the design carries a uuid, got " + uuid);
        ChipRegistry.Entry entry = ChipRegistry.find(uuid);
        helper.assertTrue(entry != null, "the placed chip must be remembered");
        helper.assertTrue("Ledger Test".equals(entry.name()), "and named, got " + entry.name());
        helper.assertTrue(entry.nodes() >= 2, "with its node count, got " + entry.nodes());
        helper.assertTrue(helper.absolutePos(HERE).getY() == entry.y(),
                "at the block's own position, got " + entry.y());
        helper.succeed();
    }

    /**
     * Both design write paths run on the server thread and parse whatever a client sends, so they need a ceiling
     * on size and a rate limit per player: without them, opening and saving a panel in a loop is a way to spend
     * the server's tick for free.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void designWritesAreBounded(GameTestHelper helper) {
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        String small = "{\"name\":\"Bounded\",\"nodes\":[]}";

        helper.assertTrue(!ModNetwork.designWritesAllowed(player, "x".repeat(ModNetwork.MAX_DESIGN_CHARS + 1)),
                "a document longer than the cap is refused before it is parsed");
        helper.assertTrue(ModNetwork.designWritesAllowed(player, small), "an ordinary design gets through");
        helper.assertTrue(!ModNetwork.designWritesAllowed(player, small),
                "and the same player is held off until the cooldown passes");
        helper.assertTrue(ModNetwork.designWritesAllowed(player, null) == false, "nothing is not a design");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theLedgerSurvivesAFlushAndReload(GameTestHelper helper) {
        isolate(helper);
        ChipRegistry.touch("11111111-1111-1111-1111-111111111111", "Old", helper.getLevel(), HERE, 4, 3);
        ChipRegistry.touch("22222222-2222-2222-2222-222222222222", "New", helper.getLevel(), HERE, 9, 7);
        ChipRegistry.flush();
        helper.assertTrue(java.nio.file.Files.exists(ChipRegistry.file()), "the file must be written");

        ChipRegistry.useDirectory(ChipRegistry.directoryForTests());
        ChipRegistry.load();
        helper.assertTrue(ChipRegistry.size() == 2, "both entries reload, got " + ChipRegistry.size());
        helper.assertTrue("New".equals(ChipRegistry.find("22222222-2222-2222-2222-222222222222").name()),
                "with their names");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void staleEntriesAreListedOldestFirst(GameTestHelper helper) {
        isolate(helper);
        ChipRegistry.touch("aaaaaaaa-0000-0000-0000-000000000001", "Fresh",
                helper.getLevel(), HERE, 1, 1);
        List<ChipRegistry.Entry> unused = ChipRegistry.unusedFor(7);
        helper.assertTrue(unused.isEmpty(), "nothing is stale yet, got " + unused.size());

        // Backdated by hand, since the registry only ever records the present moment.
        ChipRegistry.touch("bbbbbbbb-0000-0000-0000-000000000002", "Stale",
                helper.getLevel(), HERE, 2, 2);
        for (ChipRegistry.Entry entry : ChipRegistry.all()) {
            if ("bbbbbbbb-0000-0000-0000-000000000002".equals(entry.uuid())) {
                ChipRegistry.replace(entry, System.currentTimeMillis() - 10L * 86400000L);
            }
        }

        List<ChipRegistry.Entry> found = ChipRegistry.unusedFor(7);
        helper.assertTrue(found.size() == 1, "one entry is a week old, got " + found.size());
        helper.assertTrue("Stale".equals(found.get(0).name()), "and it is the stale one");
        helper.assertTrue(!ChipRegistry.forget("cccccccc-0000-0000-0000-000000000003"),
                "forgetting an unknown uuid reports nothing to do");
        helper.assertTrue(ChipRegistry.forget("bbbbbbbb-0000-0000-0000-000000000002"),
                "and a known one is removed");
        helper.assertTrue(ChipRegistry.size() == 1, "one entry left");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theChipSubcommandsAreRegistered(GameTestHelper helper) {
        isolate(helper);
        var root = helper.getLevel().getServer().getCommands().getDispatcher().getRoot().getChild("logicblock");
        helper.assertTrue(root != null, "the root command must exist");
        var chip = root.getChild("chip");
        helper.assertTrue(chip != null, "the chip subtree must be registered");
        helper.assertTrue(chip.getChild("list") != null && chip.getChild("info") != null
                        && chip.getChild("delete") != null && chip.getChild("unused") != null,
                "list, info, delete and unused must all exist");
        helper.assertTrue(chip.getChild("info").getChild("uuid") != null,
                "info must name the design it reports on");
        helper.assertTrue(chip.getChild("unused").getChild("days") != null,
                "and unused must take an age in days");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void anEmptyRegistryWritesNothingWrong(GameTestHelper helper) {
        isolate(helper);
        helper.assertTrue(ChipRegistry.size() == 0, "a fresh ledger is empty");
        ChipRegistry.flush();
        helper.assertTrue(!java.nio.file.Files.exists(ChipRegistry.file()),
                "nothing is written until something changes");
        ChipRegistry.touch(null, "Nope", helper.getLevel(), HERE, 0, 0);
        ChipRegistry.touch("", "Nope", helper.getLevel(), HERE, 0, 0);
        helper.assertTrue(ChipRegistry.size() == 0, "and an anonymous design is not recorded");
        helper.succeed();
    }
}
