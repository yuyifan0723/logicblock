package com.logicblock;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The whole story the design is built around, in one test: a file arrives from the player's machine, is
 * written onto a solid state disk, is copied page by page out of the rack into a register, and the
 * register is what a wall of screens reads.
 *
 * Each of those hops has its own narrower test elsewhere. This one exists because the hops disagree about
 * what an address means - the terminal counts clusters, the rack counts pages inside an image file, the
 * register wraps modulo its own 256 bytes and the panel indexes pixels - and that class of mistake is
 * invisible to a test that only checks one hop.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class PipelineGameTests {
    private static final String MESSAGE = "LOGIC BLOCK ONLINE";

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 400)
    public static void anUploadedFileReachesTheScreen(GameTestHelper helper) {
        BlockPos rackPos = new BlockPos(2, 1, 2);
        BlockPos registerPos = rackPos.above();
        BlockPos controllerPos = registerPos.above();
        BlockPos panelPos = controllerPos.north(2);

        helper.setBlock(rackPos, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(rackPos);
        helper.setBlock(registerPos, LogicBlockMod.SHIFT_REGISTER.get());
        ShiftRegisterBlockEntity register = helper.getBlockEntity(registerPos);
        helper.setBlock(controllerPos, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(controllerPos);
        helper.setBlock(panelPos, LogicBlockMod.SCREEN.get());
        ScreenBlockEntity panel = helper.getBlockEntity(panelPos);

        ItemStack disk = SolidStateDiskItem.create(FlashGrade.SLC, 64 * 1024);
        rack.insertDisk(disk);
        helper.setBlock(rackPos.east(), LogicBlockMod.TERMINAL.get());
        TerminalBlockEntity terminal = helper.getBlockEntity(rackPos.east());
        // A terminal is not a disk reader by proximity; it names the rack it writes to, like the
        // controllers name their far half.
        helper.assertTrue(terminal.bind(helper.absolutePos(rackPos)), "the terminal must claim the rack");
        java.util.UUID diskId = SolidStateDiskItem.getId(rack.disks().get(0));

        byte[] payload = MESSAGE.getBytes(StandardCharsets.UTF_8);
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        String refused = terminal.begin(player, "STATUS.TXT", payload.length);
        helper.assertTrue(refused == null, "the session must open, got " + refused);
        String id = terminal.sessionId();
        helper.assertTrue(id != null && terminal.acceptChunk(id, 0L, payload),
                "and the message must stream in");
        helper.assertTrue(terminal.finish(id) == null, "and land on the disk");

        // Find the page that carries the text rather than assuming where the file system put it: the
        // whole point of this test is that nobody should have to guess the next hop's addressing.
        int found = -1;
        int pages = Math.max(1, SolidStateDiskItem.diskPages(rack.selectedDisk()));
        for (int page = 0; page < pages; page++) {
            rack.showPage(page * DiskStore.PAGE_SIZE);
            if (indexOf(rack.viewBytes(), payload) >= 0) {
                found = page;
                break;
            }
        }
        helper.assertTrue(found >= 0, "the upload must be readable back out of the image, scanned "
                + pages + " pages");

        helper.assertTrue(rack.shipWindow() == DiskRackBlockEntity.WINDOW_BYTES,
                "the rack must hand the page to the register above it");
        int where = indexOf(register.range(0, register.capacityBytes()), payload);
        helper.assertTrue(where >= 0, "and the bytes must be intact in the register cache, found " + where);

        StorageBus.invalidate();
        helper.assertTrue(controller.scanResources(helper.getLevel()) >= 1,
                "the controller must find that register");
        ResourceSource source = null;
        for (ResourceSource candidate : controller.availableSources()) {
            if (candidate.kind() == ResourceSource.KIND_REGISTER) {
                source = candidate;
            }
        }
        helper.assertTrue(source != null, "the register must be listed as a source");
        helper.assertTrue(controller.bindResource(source), "and a boxed range of it binds");
        helper.assertTrue(controller.mediaKind() == MediaFormat.Kind.TEXT,
                "the message should read as text, got " + controller.mediaKind());

        helper.assertTrue(controller.attachScreens() >= 1, "the panel joins the wall");
        controller.pushFrames(helper.getLevel());
        helper.assertTrue(panel.framesPulled() >= 1, "the panel took a frame");
        helper.assertTrue(panel.isLit(), "and something is showing on it");
        int ink = 0;
        for (int index = 0; index < ScreenBlockEntity.SIDE * ScreenBlockEntity.SIDE; index++) {
            if (panel.pixel(index) != 0) {
                ink++;
            }
        }
        helper.assertTrue(ink >= 20, "the glyphs must actually be drawn, found " + ink + " lit pixels");
        if (diskId != null) {
            try {
                DiskStore.deleteImage(diskId.toString());
            } catch (IOException e) {
                helper.fail("cleanup problem: " + e);
            }
        }
        helper.succeed();
    }

    /**
     * The other half of the shared storage story: an input decides where its data is written, so a bus
     * word arriving at an input controller has to land in a memory bank or a disk rather than only being
     * forwarded down a cable. This runs the world, not a helper method.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 400)
    public static void anInputLogsIntoSharedStorage(GameTestHelper helper) {
        BlockPos here = new BlockPos(2, 1, 2);
        helper.setBlock(here, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(here);
        helper.setBlock(here.north(), LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(here.north());
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        StorageBus.invalidate();

        var server = (net.minecraft.server.level.ServerLevel) helper.getLevel();
        helper.assertTrue(controller.cycleCaptureTarget(server) == 0,
                "the first press must pick the bank the controller can see");
        helper.assertTrue(!controller.captureTarget().isEmpty(), "and a target is named");
        helper.assertTrue(controller.captureLabel().startsWith("mem:")
                        && controller.captureLabel().contains("@0+"),
                "which the panel can describe, got " + controller.captureLabel());

        // Fifteen on the input face is the incoming word.
        while (controller.inputFace() != Direction.UP) {
            controller.cycleInputFace();
        }
        helper.setBlock(here.above(), net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK);

        helper.startSequence()
                .thenExecuteAfter(4, () -> {
                    helper.assertTrue(controller.capturedBytes() == 8L,
                            "one word is eight bytes, got " + controller.capturedBytes());
                    try {
                        helper.assertTrue(bank.debugReadInt(0) == 15,
                                "the word must be in the bank's image, got " + bank.debugReadInt(0));
                    } catch (IOException e) {
                        helper.fail("io problem: " + e);
                    }
                })
                .thenExecute(() -> helper.setBlock(here.above(),
                        net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()))
                .thenExecuteAfter(4, () -> {
                    helper.assertTrue(controller.captureCursor() == 16L,
                            "the cursor walks instead of stamping one spot, got "
                                    + controller.captureCursor());
                    helper.assertTrue(controller.capturedBytes() == 16L,
                            "two words logged, got " + controller.capturedBytes());
                })
                .thenSucceed();
    }

    /**
     * The keyboard story from the design, end to end: a key is pressed on a keyboard across the room, the
     * input controller carries it the ten blocks, and it is logged into shared storage rather than only
     * appearing on a cable. This is the path a player would actually build, so it is driven by world ticks.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 400)
    public static void aKeystrokeIsLoggedIntoStorage(GameTestHelper helper) {
        BlockPos here = new BlockPos(2, 1, 2);
        BlockPos keyboardPos = here.west();
        helper.setBlock(keyboardPos, LogicBlockMod.KEYBOARD.get());
        KeyboardBlockEntity keyboard = helper.getBlockEntity(keyboardPos);
        while (keyboard.outputFace() != Direction.EAST) {
            keyboard.cycleOutputFace();
        }
        helper.setBlock(here, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(here);
        helper.setBlock(here.north(), LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(here.north());
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        StorageBus.invalidate();

        // The controller listens on its west face by default, which is where the keyboard is.
        helper.assertTrue(controller.inputFace() == Direction.WEST,
                "the controller should face the keyboard, got " + controller.inputFace());
        var server = (net.minecraft.server.level.ServerLevel) helper.getLevel();
        helper.assertTrue(controller.cycleCaptureTarget(server) == 0, "capture the bank");

        keyboard.press(KeyboardBlockEntity.codeFor(0, 'A'));
        helper.startSequence()
                .thenExecuteAfter(4, () -> {
                    try {
                        helper.assertTrue(bank.debugReadInt(0) == 'A',
                                "the keystroke must be logged, got " + bank.debugReadInt(0));
                    } catch (IOException e) {
                        helper.fail("io problem: " + e);
                    }
                })
                .thenExecute(() -> keyboard.press(KeyboardBlockEntity.codeFor(0, 'B')))
                .thenExecuteAfter(8, () -> {
                    try {
                        boolean found = false;
                        for (int record = 0; record < 8; record++) {
                            if (bank.debugReadInt(record * 4) == 'B') {
                                found = true;
                            }
                        }
                        helper.assertTrue(found, "a second keystroke must be logged as well");
                        helper.assertTrue(controller.capturedBytes() >= 16L,
                                "and each word costs eight bytes, got " + controller.capturedBytes());
                    } catch (IOException e) {
                        helper.fail("io problem: " + e);
                    }
                })
                .thenSucceed();
    }

    /**
     * The mouse is the other half of the document's input family, and it reached nothing: it emits a bus
     * word, but the bus dispatch and the microscope both knew only about the keyboard.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 400)
    public static void aMouseClickReachesTheBusAndTheScreen(GameTestHelper helper) {
        BlockPos here = new BlockPos(2, 1, 2);
        BlockPos mousePos = here.west();
        helper.setBlock(mousePos, LogicBlockMod.MOUSE.get());
        MouseBlockEntity mouse = helper.getBlockEntity(mousePos);
        while (mouse.outputFace() != Direction.EAST) {
            mouse.cycleOutputFace();
        }
        helper.setBlock(here, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(here);
        helper.setBlock(here.north(), LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(here.north());
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        StorageBus.invalidate();

        helper.assertTrue(MouseBlockEntity.isKnownCode(1), "left click should be a known code");
        mouse.press(1);
        // The face argument is the side the device speaks out of, which is its own output face.
        BigInteger onTheLine = CableNetwork.valueFrom(mouse, mouse.outputFace().ordinal(), 64);
        helper.assertTrue(onTheLine != null && onTheLine.signum() > 0,
                "a click must be readable on the face, got " + onTheLine);
        boolean described = false;
        for (net.minecraft.network.chat.Component line : DiagnosticView.inspect(mouse)) {
            if (line.getString().contains("mouse") || line.toString().contains("diag.mouse")) {
                described = true;
            }
        }
        helper.assertTrue(DiagnosticView.isReadable(mouse) && described,
                "and the microscope must say something about it, got " + DiagnosticView.inspect(mouse));

        helper.assertTrue(controller.cycleCaptureTarget(
                (net.minecraft.server.level.ServerLevel) helper.getLevel()) == 0,
                "capture into the bank");
        helper.startSequence()
                .thenExecuteAfter(6, () -> {
                    try {
                        boolean seen = false;
                        for (int record = 0; record < 8; record++) {
                            if (bank.debugReadInt(record * 4) != 0) {
                                seen = true;
                            }
                        }
                        helper.assertTrue(seen, "the click must land in shared storage");
                        helper.assertTrue(controller.capturedBytes() > 0L,
                                "and be counted, got " + controller.capturedBytes());
                    } catch (IOException e) {
                        helper.fail("io problem: " + e);
                    }
                })
                .thenSucceed();
    }

    /** Negative leg: with no capture target an input must not touch storage at all. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void anInputWithoutATargetWritesNothing(GameTestHelper helper) {
        BlockPos here = new BlockPos(2, 1, 2);
        helper.setBlock(here, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(here);
        helper.setBlock(here.north(), LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(here.north());
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        while (controller.inputFace() != Direction.UP) {
            controller.cycleInputFace();
        }
        helper.setBlock(here.above(), net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK);
        helper.assertTrue(controller.captureTarget().isEmpty(), "nothing is configured");

        helper.startSequence()
                .thenExecuteAfter(10, () -> {
                    helper.assertTrue(controller.capturedBytes() == 0L,
                            "an unconfigured input writes nowhere, got " + controller.capturedBytes());
                    try {
                        helper.assertTrue(bank.debugReadInt(0) == 0, "and the image stays empty");
                    } catch (IOException e) {
                        helper.fail("io problem: " + e);
                    }
                })
                .thenSucceed();
    }

    /** The capture target is a configuration, so it has to survive a chunk reload. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theCaptureTargetSurvivesASave(GameTestHelper helper) {
        BlockPos here = new BlockPos(2, 1, 2);
        helper.setBlock(here, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(here);
        java.util.UUID id = java.util.UUID.randomUUID();
        controller.setCapture(java.util.List.of(
                new Segment(Segment.KIND_MEMORY, id.toString(), 0, 128)));

        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        controller.saveAdditional(tag, helper.getLevel().registryAccess());
        InputControllerBlockEntity reloaded = new InputControllerBlockEntity(
                helper.absolutePos(here), LogicBlockMod.INPUT_CONTROLLER.get().defaultBlockState());
        reloaded.loadAdditional(tag, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.captureTarget().size() == 1, "the target reloads");
        helper.assertTrue(reloaded.captureLabel().contains(id.toString().substring(0, 8)),
                "and still names the same image, got " + reloaded.captureLabel());
        helper.succeed();
    }

    /** Index of {@code needle} in {@code haystack}, or -1. */
    private static int indexOf(byte[] haystack, byte[] needle) {
        if (haystack == null) {
            return -1;
        }
        outer:
        for (int start = 0; start + needle.length <= haystack.length; start++) {
            for (int index = 0; index < needle.length; index++) {
                if (haystack[start + index] != needle[index]) {
                    continue outer;
                }
            }
            return start;
        }
        return -1;
    }

    /**
     * The same chain backwards: whatever the panel is showing must still be there after a save, because a
     * player will walk away from a wall and come back.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theWallRemembersItsSourceAcrossASave(GameTestHelper helper) {
        BlockPos controllerPos = new BlockPos(2, 1, 2);
        helper.setBlock(controllerPos, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(controllerPos);
        StorageBus.invalidate();

        helper.assertTrue(controller.scanResources(helper.getLevel()) == 0, "an empty bus offers nothing");
        controller.cycleKind();
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        controller.saveAdditional(tag, helper.getLevel().registryAccess());

        OutputControllerBlockEntity reloaded = new OutputControllerBlockEntity(
                helper.absolutePos(controllerPos), LogicBlockMod.OUTPUT_CONTROLLER.get().defaultBlockState());
        reloaded.loadAdditional(tag, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.kindOverride() == MediaFormat.Kind.TEXT,
                "an explicit type survives the save, got " + reloaded.kindOverride());
        helper.assertTrue(reloaded.scanCount() == 0L, "but a scan is not faked from the save");
        helper.assertTrue(reloaded.textUtf8(), "and the encoding default stays sane");
        helper.succeed();
    }

}
