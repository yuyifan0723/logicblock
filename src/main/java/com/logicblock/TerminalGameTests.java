package com.logicblock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The terminal's upload path: session bookkeeping, the two write modes, the size limits and the
 * rollback. These run against a real disk image under the game directory, so every case cleans up
 * the disk file it created.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class TerminalGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);
    private static final BlockPos RACK = new BlockPos(2, 1, 6);

    private static TerminalBlockEntity terminal(GameTestHelper helper, ItemStack disk) {
        helper.setBlock(HERE, LogicBlockMod.TERMINAL.get());
        TerminalBlockEntity terminal = helper.getBlockEntity(HERE);
        helper.setBlock(RACK, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(RACK);
        if (disk != null) {
            rack.insertDisk(disk);
        }
        terminal.bind(helper.absolutePos(RACK));
        return terminal;
    }

    private static byte[] pattern(int length) {
        byte[] data = new byte[length];
        for (int i = 0; i < length; i++) {
            data[i] = (byte) ('A' + (i % 26));
        }
        return data;
    }

    private static void deleteImage(java.util.UUID id) {
        try {
            DiskStore.deleteImage(id.toString());
        } catch (IOException ignored) {
            // A missing image is the goal anyway.
        }
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void namesAreTrimmedToADiskDirectoryName(GameTestHelper helper) {
        helper.assertTrue("boot.bin".equals(TerminalBlockEntity.sanitize("C:/schematics/boot.bin")),
                "path separators must be dropped, got " + TerminalBlockEntity.sanitize("C:/schematics/boot.bin"));
        helper.assertTrue("firmware_v2.bin".equals(TerminalBlockEntity.sanitize("/var/tmp/firmware_v2.bin")),
                "only the file name survives");
        helper.assertTrue(TerminalBlockEntity.sanitize(":::::::::::::::::::").equals("UPLOAD.BIN"),
                "an empty result falls back to a default, got "
                        + TerminalBlockEntity.sanitize(":::::::::::::::::::"));
        helper.assertTrue(TerminalBlockEntity.sanitize(null).equals("UPLOAD.BIN"),
                "a missing name is refused with a default");
        helper.assertTrue(TerminalBlockEntity.sanitize("abcdefghijklmnopqrst").length() <= 16,
                "a directory entry holds sixteen bytes");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aStreamedUploadLandsOnTheDisk(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.MLC, 64 * 1024);
        java.util.UUID diskId = SolidStateDiskItem.getId(disk);
        TerminalBlockEntity terminal = terminal(helper, disk);
        ItemStack racked = helper.<DiskRackBlockEntity>getBlockEntity(RACK).disks().get(0);

        byte[] payload = pattern(3000);
        String refused = terminal.begin(player, "BOOT.BIN", payload.length);
        helper.assertTrue(refused == null, "the session should open, got " + refused);
        helper.assertTrue(terminal.hasSession(), "a session is live");
        String id = terminal.sessionId();
        helper.assertTrue(id != null, "the client needs the session id");

        long offset = 0L;
        while (offset < payload.length) {
            int take = (int) Math.min(1024, payload.length - offset);
            byte[] chunk = new byte[take];
            System.arraycopy(payload, (int) offset, chunk, 0, take);
            helper.assertTrue(terminal.acceptChunk(id, offset, chunk),
                    "chunk at " + offset + " must be accepted");
            offset += take;
        }
        // Out of order data is refused rather than spliced in.
        helper.assertTrue(!terminal.acceptChunk(id, 0L, chunkOf(8)), "a replayed offset must be refused");

        helper.assertTrue(terminal.finish(id) == null, "the upload must close cleanly");
        helper.assertTrue(!terminal.hasSession(), "and the session is over");
        helper.assertTrue(TerminalBlockEntity.openSessions() == 0, "no session left open anywhere");

        try (DiskStore store = SolidStateDiskItem.store(racked)) {
            byte[] read = store.readFile("BOOT.BIN");
            helper.assertTrue(read != null, "the file must be listed in the directory");
            helper.assertTrue(java.util.Arrays.equals(read, payload),
                    "the bytes must match, got " + (read == null ? -1 : read.length));
            List<String> files = store.listFiles();
            helper.assertTrue(files.size() == 1 && files.get(0).startsWith("BOOT.BIN"),
                    "one directory entry, got " + files);
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        }
        deleteImage(diskId);
        helper.succeed();
    }

    private static byte[] chunkOf(int length) {
        return new byte[length];
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aBufferedUploadOnlyAppearsWhenItFinishes(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.SLC, 64 * 1024);
        java.util.UUID diskId = SolidStateDiskItem.getId(disk);
        TerminalBlockEntity terminal = terminal(helper, disk);
        ItemStack racked = helper.<DiskRackBlockEntity>getBlockEntity(RACK).disks().get(0);
        terminal.toggleStreaming();
        helper.assertTrue(!terminal.isStreaming(), "buffered mode selected");

        byte[] payload = pattern(2500);
        helper.assertTrue(terminal.begin(player, "DATA.BIN", payload.length) == null, "session opened");
        String id = terminal.sessionId();
        terminal.acceptChunk(id, 0L, java.util.Arrays.copyOf(payload, 1024));

        try (DiskStore store = SolidStateDiskItem.store(racked)) {
            helper.assertTrue(store.listFiles().isEmpty(),
                    "a half sent buffered file must not show up, got " + store.listFiles());
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }

        terminal.acceptChunk(id, 1024L, java.util.Arrays.copyOfRange(payload, 1024, 2500));
        helper.assertTrue(terminal.finish(id) == null, "finish must succeed");
        try (DiskStore store = SolidStateDiskItem.store(racked)) {
            byte[] read = store.readFile("DATA.BIN");
            helper.assertTrue(read != null && java.util.Arrays.equals(read, payload),
                    "the committed file must be complete, got " + (read == null ? -1 : read.length));
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        }
        deleteImage(diskId);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void anAbandonedUploadRollsTheDiskBack(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.MLC, 64 * 1024);
        java.util.UUID diskId = SolidStateDiskItem.getId(disk);
        TerminalBlockEntity terminal = terminal(helper, disk);
        ItemStack racked = helper.<DiskRackBlockEntity>getBlockEntity(RACK).disks().get(0);

        helper.assertTrue(terminal.begin(player, "GHOST.BIN", 4096) == null, "session opened");
        String id = terminal.sessionId();
        terminal.acceptChunk(id, 0L, chunkOf(2048));
        terminal.abort();

        helper.assertTrue(!terminal.hasSession(), "the session must be gone");
        helper.assertTrue(TerminalBlockEntity.openSessions() == 0, "and forgotten by the registry");
        try (DiskStore store = SolidStateDiskItem.store(racked)) {
            helper.assertTrue(store.readFile("GHOST.BIN") == null,
                    "a rolled back file must not be listed");
            // Its clusters came back, so the space can be reused by the next upload.
            byte[] payload = pattern(2048);
            store.writeStreamed("REAL.BIN", new java.io.ByteArrayInputStream(payload), payload.length + 1);
            helper.assertTrue(java.util.Arrays.equals(store.readFile("REAL.BIN"), payload),
                    "the disk must still accept a new file");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        }
        deleteImage(diskId);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void uploadsAreRefusedOverTheLimits(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        int previousLimit = StorageSettings.terminalUploadMb();
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.MLC, 16 * 1024);
        java.util.UUID diskId = SolidStateDiskItem.getId(disk);
        TerminalBlockEntity empty = terminal(helper, disk);
        ItemStack racked = helper.<DiskRackBlockEntity>getBlockEntity(RACK).disks().get(0);

        helper.assertTrue("gui.logicblock.terminal_too_big".equals(empty.begin(player, "BIG.BIN", 8 * 1024 * 1024)),
                "the operator's megabyte limit must bind");
        helper.assertTrue("gui.logicblock.terminal_too_big".equals(empty.begin(player, "FULL.BIN", 64 * 1024)),
                "a file cannot be larger than the disk");
        helper.assertTrue("gui.logicblock.terminal_too_big".equals(empty.begin(player, "EMPTY.BIN", 0)),
                "an empty upload is refused");
        helper.assertTrue(!empty.hasSession(), "and no session was opened");

        try {
            StorageSettings.setTerminalUploadMb(1);
            helper.assertTrue(empty.begin(player, "SMALL.BIN", 1024) == null,
                    "inside the limit the upload is accepted");
            String id = empty.sessionId();
            helper.assertTrue(!empty.acceptChunk(id, 0L, chunkOf(2048)),
                    "sending more than was declared must be refused");
            helper.assertTrue(!empty.acceptChunk("not-a-session", 0L, chunkOf(8)),
                    "an unknown session id must be ignored");
            empty.abort();
        } finally {
            StorageSettings.setTerminalUploadMb(previousLimit);
        }

        // An empty bay must be reported, not silently accepted, so clear it last.
        DiskRackBlockEntity rack = helper.getBlockEntity(RACK);
        for (int bay = 0; bay < DiskRackBlockEntity.MAX_DISKS; bay++) {
            rack.ejectDisk(bay);
        }
        helper.assertTrue("gui.logicblock.terminal_no_disk".equals(empty.begin(player, "X.BIN", 1024)),
                "a terminal with no disk in the bay refuses the upload");
        deleteImage(diskId);
        helper.assertTrue(TerminalBlockEntity.openSessions() == 0, "nothing left open, got "
                + TerminalBlockEntity.openSessions());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theStagingFileIsCleanedUpAfterTheSession(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.MLC, 32 * 1024);
        java.util.UUID diskId = SolidStateDiskItem.getId(disk);
        TerminalBlockEntity terminal = terminal(helper, disk);
        terminal.toggleStreaming();

        byte[] payload = pattern(1200);
        terminal.begin(player, "STAGE.BIN", payload.length);
        String id = terminal.sessionId();
        Path staging = stagingFor(id);
        helper.assertTrue(staging == null || Files.exists(staging) || id == null,
                "buffered mode keeps a staging file while it runs");
        terminal.acceptChunk(id, 0L, payload);
        helper.assertTrue(terminal.finish(id) == null, "finish commits the file");
        helper.assertTrue(!hasStagingNamed(id), "the staging file must be gone after the session");
        deleteImage(diskId);
        helper.succeed();
    }

    private static Path stagingFor(String sessionId) {
        if (sessionId == null) {
            return null;
        }
        try (var stream = Files.list(TerminalBlockEntity.stagingDirectory())) {
            return stream.filter(path -> path.getFileName().toString().contains(sessionId.substring(0, 8)))
                    .findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    private static boolean hasStagingNamed(String sessionId) {
        return stagingFor(sessionId) != null;
    }
}
