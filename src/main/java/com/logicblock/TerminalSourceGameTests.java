package com.logicblock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The design says an upload exists during the transfer and while another device is using it, and that the
 * output manager may read from a terminal as well as from a rack. Both halves needed the terminal to keep
 * what it received instead of deleting it the moment the transfer closed.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class TerminalSourceGameTests {
    private static final byte[] PAYLOAD = "STATUS: ONLINE 42".getBytes(StandardCharsets.UTF_8);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aKeptUploadBecomesASource(GameTestHelper helper) {
        BlockPos rackPos = new BlockPos(2, 1, 2);
        helper.setBlock(rackPos, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(rackPos);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.MLC, 16 * 1024);
        rack.insertDisk(disk);

        BlockPos terminalPos = rackPos.east();
        helper.setBlock(terminalPos, LogicBlockMod.TERMINAL.get());
        TerminalBlockEntity terminal = helper.getBlockEntity(terminalPos);
        terminal.bind(helper.absolutePos(rackPos));
        terminal.toggleDeleteAfter();
        helper.assertTrue(!terminal.isDeleteAfter(), "the operator asked to keep the file");
        helper.assertTrue(terminal.isStreaming(), "and this leg covers the default stream mode");

        BlockPos controllerPos = terminalPos.north();
        helper.setBlock(controllerPos, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(controllerPos);
        BlockPos panelPos = controllerPos.north(2);
        helper.setBlock(panelPos, LogicBlockMod.SCREEN.get());
        ScreenBlockEntity panel = helper.getBlockEntity(panelPos);
        StorageBus.invalidate();

        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        String refused = terminal.begin(player, "STATUS.TXT", PAYLOAD.length);
        helper.assertTrue(refused == null, "the session must open, got " + refused);
        String id = terminal.sessionId();
        helper.assertTrue(terminal.acceptChunk(id, 0L, PAYLOAD), "the bytes must arrive");
        helper.assertTrue(terminal.finish(id) == null, "and must land");

        helper.assertTrue(terminal.uploadId() != null && terminal.uploadBytes() == PAYLOAD.length,
                "a kept upload stays addressable, got " + terminal.uploadBytes());
        helper.assertTrue(diagnosis(terminal).contains("STATUS.TXT"),
                "the microscope has to show what is being held, got " + diagnosis(terminal));
        helper.assertTrue(new String(terminal.readUpload(0, PAYLOAD.length), StandardCharsets.UTF_8)
                .equals("STATUS: ONLINE 42"), "and reads back exactly");
        helper.assertTrue(!terminal.hasSession(), "the session itself is closed");

        net.minecraft.nbt.CompoundTag saved = terminal.saveWithoutMetadata(helper.getLevel().registryAccess());
        BlockPos reloadPos = terminalPos.above();
        helper.setBlock(reloadPos, LogicBlockMod.TERMINAL.get());
        TerminalBlockEntity reloaded = helper.getBlockEntity(reloadPos);
        reloaded.loadAdditional(saved, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.uploadId() != null && "STATUS.TXT".equals(reloaded.uploadName())
                        && PAYLOAD.length == reloaded.uploadBytes()
                        && reloaded.readUpload(0, PAYLOAD.length) != null,
                "the kept file survives a reload, got " + reloaded.uploadBytes());

        helper.assertTrue(controller.scanResources(helper.getLevel()) >= 1,
                "the controller must see the terminal next door");
        ResourceSource source = null;
        for (ResourceSource candidate : controller.availableSources()) {
            if (candidate.isUpload()) {
                source = candidate;
            }
        }
        helper.assertTrue(source != null, "the upload must be listed, got " + controller.availableSources());
        helper.assertTrue(controller.bindResource(source), "and binds as a display source");
        helper.assertTrue(controller.mediaKind() == MediaFormat.Kind.TEXT,
                "the text is recognised, got " + controller.mediaKind());
        helper.assertTrue(controller.attachScreens() >= 1, "the panel joins");
        controller.pushFrames(helper.getLevel());
        helper.assertTrue(panel.isLit(), "and shows the uploaded text");

        terminal.clearUpload();
        helper.assertTrue(terminal.uploadId() == null && terminal.uploadBytes() == 0L,
                "letting go of the upload removes it");
        helper.assertTrue(!diagnosis(terminal).contains("STATUS.TXT"),
                "and the microscope stops mentioning it");
        long before = controller.framesPushed();
        controller.pushFrames(helper.getLevel());
        helper.assertTrue(controller.framesPushed() == before + 1L,
                "a vanished upload must not stop the wall, got " + controller.framesPushed());
        helper.succeed();
    }

    /** The default really is delete after use, which is what the earlier terminal tests relied on. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aDeletedUploadLeavesNothingBehind(GameTestHelper helper) throws IOException {
        BlockPos rackPos = new BlockPos(2, 1, 2);
        helper.setBlock(rackPos, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(rackPos);
        rack.insertDisk(SolidStateDiskItem.create(FlashGrade.TLC, 16 * 1024));
        BlockPos terminalPos = rackPos.east();
        helper.setBlock(terminalPos, LogicBlockMod.TERMINAL.get());
        TerminalBlockEntity terminal = helper.getBlockEntity(terminalPos);
        terminal.bind(helper.absolutePos(rackPos));
        helper.assertTrue(terminal.isDeleteAfter(), "deletion is the default");

        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        helper.assertTrue(terminal.begin(player, "GONE.TXT", PAYLOAD.length) == null, "session opens");
        String id = terminal.sessionId();
        helper.assertTrue(terminal.acceptChunk(id, 0L, PAYLOAD), "bytes arrive");
        helper.assertTrue(terminal.finish(id) == null, "upload lands");
        helper.assertTrue(terminal.uploadId() == null, "and nothing is kept for other devices");
        helper.assertTrue(terminal.readUpload(0, PAYLOAD.length) == null, "so it cannot be read back");
        helper.succeed();
    }

    /**
     * Stream mode sends the bytes straight into the disk without a local copy, so the retained upload has to be
     * recovered from the file just written. Buffer mode keeps the staging file itself. Both must be readable.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aBufferedUploadIsRetainedToo(GameTestHelper helper) {
        BlockPos rackPos = new BlockPos(2, 1, 2);
        helper.setBlock(rackPos, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(rackPos);
        rack.insertDisk(SolidStateDiskItem.create(FlashGrade.SLC, 16 * 1024));
        BlockPos terminalPos = rackPos.east();
        helper.setBlock(terminalPos, LogicBlockMod.TERMINAL.get());
        TerminalBlockEntity terminal = helper.getBlockEntity(terminalPos);
        terminal.bind(helper.absolutePos(rackPos));
        terminal.toggleDeleteAfter();
        terminal.toggleStreaming();
        helper.assertTrue(!terminal.isStreaming(), "this leg covers the buffered path");

        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        helper.assertTrue(terminal.begin(player, "BUFFER.TXT", PAYLOAD.length) == null, "session opens");
        String id = terminal.sessionId();
        helper.assertTrue(terminal.acceptChunk(id, 0L, PAYLOAD), "bytes arrive");
        helper.assertTrue(terminal.finish(id) == null, "upload lands");
        helper.assertTrue(terminal.uploadBytes() == PAYLOAD.length
                        && new String(terminal.readUpload(0, PAYLOAD.length), StandardCharsets.UTF_8)
                                .equals("STATUS: ONLINE 42"),
                "the buffered staging file stays readable, got " + terminal.uploadBytes());
        terminal.clearUpload();
        helper.assertTrue(terminal.readUpload(0, PAYLOAD.length) == null, "and letting go removes it");
        helper.succeed();
    }

    /**
     * A kept file is the one thing in this mod that outlives its transfer, so it is bounded by the operator's
     * disk budget rather than by nothing. This is deliberately one synchronous body: the budget is global and
     * the claim has to still be there when the upload finishes.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aFullBudgetRefusesToKeepUploads(GameTestHelper helper) {
        BlockPos rackPos = new BlockPos(2, 1, 2);
        helper.setBlock(rackPos, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(rackPos);
        rack.insertDisk(SolidStateDiskItem.create(FlashGrade.MLC, 16 * 1024));
        BlockPos terminalPos = rackPos.east();
        helper.setBlock(terminalPos, LogicBlockMod.TERMINAL.get());
        TerminalBlockEntity terminal = helper.getBlockEntity(terminalPos);
        terminal.bind(helper.absolutePos(rackPos));
        terminal.toggleDeleteAfter();
        MemoryBudget.reset();
        MemoryBudget.noteImage(
                java.util.UUID.nameUUIDFromBytes("spent".getBytes(StandardCharsets.UTF_8)),
                (long) StorageSettings.maxVirtualMemoryMb() * 1024L * 1024L);
        try {
            Player player = helper.makeMockPlayer(GameType.CREATIVE);
            helper.assertTrue(terminal.begin(player, "OVER.TXT", PAYLOAD.length) == null, "session opens");
            String id = terminal.sessionId();
            helper.assertTrue(terminal.acceptChunk(id, 0L, PAYLOAD) && terminal.finish(id) == null,
                    "the upload still lands on the disk");
            helper.assertTrue(terminal.uploadId() == null && terminal.failureCount() >= 1,
                    "but the terminal may not keep it, got " + terminal.retainedLabel());
            helper.assertTrue(terminal.readUpload(0, PAYLOAD.length) == null, "and no file is left behind");
        } finally {
            MemoryBudget.reset();
        }
        helper.succeed();
    }

    /** The microscope's own argument list, which is the only place a kept file is visible to a player. */
    private static String diagnosis(TerminalBlockEntity terminal) {
        StringBuilder text = new StringBuilder();
        for (net.minecraft.network.chat.Component line : DiagnosticView.inspect(terminal)) {
            if (line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents contents) {
                for (Object argument : contents.getArgs()) {
                    text.append(argument).append('|');
                }
            }
        }
        return text.toString();
    }
}
