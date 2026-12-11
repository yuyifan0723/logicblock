package com.logicblock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The design lists ten operator commands. They were proven to exist as a node tree, which is not the same
 * thing: a subcommand that throws, or one that runs and silently does nothing, keeps the tree intact. This
 * types each one against the live dispatcher and checks what it was supposed to change.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class CommandFamilyGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void theStorageKnobsAllReachTheirSettings(GameTestHelper helper) {
        CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher =
                helper.getLevel().getServer().getCommands().getDispatcher();
        var source = helper.getLevel().getServer().createCommandSourceStack();
        int heap = StorageSettings.maxHeapMemoryMb();
        int virtual = StorageSettings.maxVirtualMemoryMb();
        int stick = StorageSettings.stickSizeKb();
        int disk = StorageSettings.diskSizeMb();
        int capacity = StorageSettings.registerCapacityBits();
        int upload = StorageSettings.terminalUploadMb();
        try {
            run(dispatcher, source, "logicblock storage heapMemory 32");
            run(dispatcher, source, "logicblock storage virtualMemory 128");
            run(dispatcher, source, "logicblock storage stickSize 24");
            run(dispatcher, source, "logicblock storage diskSize 8");
            run(dispatcher, source, "logicblock storage registerCapacity 4096");
            run(dispatcher, source, "logicblock storage terminalUpload 48");
            helper.assertTrue(StorageSettings.maxHeapMemoryMb() == 32, "heap budget moved, got "
                    + StorageSettings.maxHeapMemoryMb());
            helper.assertTrue(StorageSettings.maxVirtualMemoryMb() == 128, "virtual budget moved, got "
                    + StorageSettings.maxVirtualMemoryMb());
            helper.assertTrue(StorageSettings.stickSizeBytes() == 24 * 1024, "stick size moved, got "
                    + StorageSettings.stickSizeBytes());
            helper.assertTrue(StorageSettings.diskSizeMb() == 8, "disk size moved, got "
                    + StorageSettings.diskSizeMb());
            helper.assertTrue(StorageSettings.registerCapacityBits() == 4096, "register capacity moved, got "
                    + StorageSettings.registerCapacityBits());
            helper.assertTrue(StorageSettings.terminalUploadMb() == 48, "upload cap moved, got "
                    + StorageSettings.terminalUploadMb());
            // Out of range values must be refused by the argument type rather than clamped silently.
            helper.assertTrue(threw(dispatcher, source, "logicblock storage diskSize 9000"),
                    "a disk size past the documented maximum has to be rejected");
            helper.assertTrue(threw(dispatcher, source, "logicblock storage stickSize 0"),
                    "and a stick size under the minimum as well");
        } finally {
            StorageSettings.setMaxHeapMemoryMb(heap);
            StorageSettings.setMaxVirtualMemoryMb(virtual);
            StorageSettings.setStickSizeKb(stick);
            StorageSettings.setDiskSizeMb(disk);
            StorageSettings.setRegisterCapacityBits(capacity);
            StorageSettings.setTerminalUploadMb(upload);
        }
        helper.succeed();
    }

    /** All five disk subcommands, against an image that really exists on this server. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void everyDiskSubcommandDoesItsJob(GameTestHelper helper) throws IOException {
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var console = helper.getLevel().getServer().createCommandSourceStack();
        // A panel command needs both halves: the operator permission, which a mock player never gets
        // because its level is fixed at login, and a player to open the panel for, which the console is not.
        // While Create is loaded an in-level mock cannot exist either, since Create broadcasts to every
        // player each tick and a mock has no client, so that variant checks the console's answer instead.
        var source = console;
        UUID image = UUID.randomUUID();
        String id = image.toString();
        try (DiskStore store = DiskStore.open(image, 64 * 1024)) {
            store.format();
        }
        try {
            helper.assertTrue(run(dispatcher, source, "logicblock disk list") >= 1,
                    "the listing has to count the image");
            helper.assertTrue(run(dispatcher, source, "logicblock disk info " + id) == 1,
                    "info finds it by its identifier");
            if (net.neoforged.fml.ModList.get().isLoaded("create")) {
                helper.assertTrue(run(dispatcher, source, "logicblock disk view " + id) == 0,
                        "a view from the console has to say it needs a player");
            } else {
                net.minecraft.server.level.ServerPlayer panelPlayer = helper.makeMockServerPlayerInLevel();
                // The mock's own source lacks the permission level and the console lacks a player, so the
                // combination has to be assembled by hand.
                var panel = helper.getLevel().getServer().createCommandSourceStack().withEntity(panelPlayer);
                int viewed = opensPanel(dispatcher, panel, "logicblock disk view " + id);
                helper.assertTrue(viewed == 1 || viewed == -1,
                        "view either opens the panel or stops at the client send, got " + viewed);
                helper.assertTrue(ModNetwork.DiskAccess.allowed(panelPlayer.getUUID(), id),
                        "and the page grant the panel needs is issued either way");
                ModNetwork.DiskAccess.revoke(panelPlayer.getUUID(), id);
                helper.assertTrue(!ModNetwork.DiskAccess.allowed(panelPlayer.getUUID(), id),
                        "and can be taken back when the panel closes");
                panelPlayer.disconnect();
            }
            helper.assertTrue(run(dispatcher, source, "logicblock disk unused 3650") >= 0,
                    "the idle listing runs and answers");
            helper.assertTrue(run(dispatcher, source, "logicblock disk info 00000000-0000-0000-0000-000000000000")
                            == 0,
                    "an unknown identifier reports nothing to do rather than pretending");
            helper.assertTrue(run(dispatcher, source, "logicblock disk delete " + id) == 1,
                    "delete takes it away");
            helper.assertTrue(!Files.exists(java.nio.file.Path.of(DiskStore.directory().toString(), id + ".bin")),
                    "and the file is really gone");
        } finally {
            DiskStore.deleteImage(id);
        }
        helper.succeed();
    }

    /** All five chip subcommands, against a chip that was actually placed and programmed. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void everyChipSubcommandDoesItsJob(GameTestHelper helper) throws IOException {
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var console = helper.getLevel().getServer().createCommandSourceStack();
        var source = console;
        // Both ledgers have to point at scratch: the view command reads saved designs off disk, and a test
        // must never write into the real config directory.
        java.nio.file.Path scratch = java.nio.file.Files.createTempDirectory("logicblock-cmd-");
        ChipRegistry.useDirectory(scratch);
        CircuitFiles.useDirectory(scratch);
        helper.setBlock(HERE, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity chip = helper.getBlockEntity(HERE);
        CircuitDef def = CircuitDef.blank("Command Probe");
        def.addNode("INPUT", "A", 0, 0, 3, 1);
        chip.setCircuit(def);
        String id = chip.identity();
        helper.assertTrue(id != null, "the chip must be registered to be addressable");
        helper.assertTrue(run(dispatcher, source, "logicblock chip list") >= 1, "the listing counts it");
        helper.assertTrue(run(dispatcher, source, "logicblock chip info " + id) == 1, "info resolves it");
        // The picture is read from the saved design file, not the placed block, so with nothing saved yet
        // the command has to say so rather than open an empty window.
        helper.assertTrue(run(dispatcher, source, "logicblock chip view " + id) == 0,
                "an unsaved design must be reported as having no file to show");
        Files.createDirectories(CircuitFiles.directory());
        Files.writeString(CircuitFiles.directory().resolve("command-probe.logicblock"),
                "{\"uuid\": \"" + id + "\", \"name\": \"Command Probe\"}", StandardCharsets.UTF_8);
        if (net.neoforged.fml.ModList.get().isLoaded("create")) {
            helper.assertTrue(run(dispatcher, source, "logicblock chip view " + id) == 0,
                    "and a view from the console says it needs a player");
        } else {
            // The picture can only be shown to a client, so the same assembled source as the disk panel.
            net.minecraft.server.level.ServerPlayer panelPlayer = helper.makeMockServerPlayerInLevel();
            int shown = opensPanel(dispatcher,
                    helper.getLevel().getServer().createCommandSourceStack().withEntity(panelPlayer),
                    "logicblock chip view " + id);
            helper.assertTrue(shown == 1 || shown == -1,
                    "with the design saved, chip view either opens or stops at that send, got " + shown);
            panelPlayer.disconnect();
        }
        helper.assertTrue(run(dispatcher, source, "logicblock chip unused 3650") >= 0,
                "the idle listing runs and answers");
        helper.assertTrue(run(dispatcher, source, "logicblock chip delete \"Command Probe\"") == 1,
                "and the design can be forgotten by name");
        helper.assertTrue(ChipRegistry.size() == 0, "leaving the ledger empty, got " + ChipRegistry.size());
        helper.succeed();
    }

    /**
     * Run a command whose job is to open a client panel. A game test player has no client connection, so the
     * final send throws; that much is a limit of the harness, not of the command, so the leg treats it as
     * "got as far as the client" and still asserts everything the command decided before that point.
     */
    private static int opensPanel(CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher,
            net.minecraft.commands.CommandSourceStack source, String command) {
        try {
            return run(dispatcher, source, command);
        } catch (RuntimeException stoppedAtClient) {
            return stoppedAtClient.getMessage() != null
                    && stoppedAtClient.getMessage().contains("may not be sent to the client") ? -1 : 0;
        }
    }

    private static int run(CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher,
            net.minecraft.commands.CommandSourceStack source, String command) {
        try {
            return dispatcher.execute(dispatcher.parse(command, source));
        } catch (CommandSyntaxException e) {
            throw new IllegalStateException(command + " refused to run: " + e.getMessage(), e);
        }
    }

    private static boolean threw(CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher,
            net.minecraft.commands.CommandSourceStack source, String command) {
        try {
            dispatcher.execute(dispatcher.parse(command, source));
            return false;
        } catch (CommandSyntaxException expected) {
            return true;
        }
    }
}
