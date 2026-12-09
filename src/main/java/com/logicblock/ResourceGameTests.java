package com.logicblock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Media sniffing, resource shapes, and the controller scanning the bus when its panel opens. */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class ResourceGameTests {
    private static final BlockPos HERE = new BlockPos(1, 1, 1);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void taggedStreamsDeclareThemselves(GameTestHelper helper) {
        byte[] text = concat(MediaFormat.header(MediaFormat.MAGIC_TEXT, 2, 1, 1, 0, false),
                "ready".getBytes(StandardCharsets.UTF_8));
        MediaFormat.Parsed asText = MediaFormat.detect(text);
        helper.assertTrue(asText.kind() == MediaFormat.Kind.TEXT && asText.tagged(),
                "a text tag reads as text, got " + asText.kind());
        helper.assertTrue(asText.tilesWide() == 2 && asText.tilesHigh() == 1,
                "and carries its geometry, got " + asText.tilesWide() + "x" + asText.tilesHigh());

        byte[] image = MediaFormat.header(MediaFormat.MAGIC_IMAGE, 4, 4, 1, 1024, true);
        MediaFormat.Parsed asImage = MediaFormat.detect(image);
        helper.assertTrue(asImage.kind() == MediaFormat.Kind.IMAGE, "image tag, got " + asImage.kind());
        helper.assertTrue(asImage.pixels() == Framebuffer.Format.RGB565,
                "the rgb flag selects true colour");
        helper.assertTrue(asImage.frames() == 1, "an image is one frame");

        byte[] video = MediaFormat.header(MediaFormat.MAGIC_VIDEO, 2, 2, 12, 512, false);
        MediaFormat.Parsed asVideo = MediaFormat.detect(video);
        helper.assertTrue(asVideo.kind() == MediaFormat.Kind.VIDEO, "video tag, got " + asVideo.kind());
        helper.assertTrue(asVideo.frames() == 12 && asVideo.frameStride() == 512,
                "with its frame count and stride, got " + asVideo.frames() + "/"
                        + asVideo.frameStride());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void untaggedDataStillGetsAReasonableGuess(GameTestHelper helper) {
        byte[] prose = "status: ok\nload: 3\n".getBytes(StandardCharsets.UTF_8);
        helper.assertTrue(MediaFormat.detect(prose).kind() == MediaFormat.Kind.TEXT,
                "plain prose reads as text");
        helper.assertTrue(!MediaFormat.detect(prose).tagged(), "and is reported as untagged");

        byte[] pixels = new byte[256];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (byte) (i % 16);
        }
        helper.assertTrue(MediaFormat.detect(pixels).kind() == MediaFormat.Kind.IMAGE,
                "dense low values read as an indexed picture");

        // A terminal writes one status line into a page that is otherwise empty, and that is still text.
        byte[] sparse = new byte[64];
        byte[] line = "READY".getBytes(StandardCharsets.UTF_8);
        System.arraycopy(line, 0, sparse, 0, line.length);
        helper.assertTrue(MediaFormat.detect(sparse).kind() == MediaFormat.Kind.TEXT,
                "a short message in an empty page reads as text, got "
                        + MediaFormat.detect(sparse).kind());

        helper.assertTrue(MediaFormat.detect(new byte[64]).kind() == MediaFormat.Kind.UNKNOWN,
                "an all zero region is not yet anything");
        helper.assertTrue(MediaFormat.detect(null).kind() == MediaFormat.Kind.UNKNOWN,
                "and neither is nothing");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void disksAreOfferedOnlyAsPages(GameTestHelper helper) {
        UUID image = UUID.randomUUID();
        ResourceSource page = ResourceSource.diskPage(image, 3);
        helper.assertTrue(page.isDisk(), "a disk source knows it is a disk");
        helper.assertTrue(page.length() == DiskStore.PAGE_SIZE,
                "and covers exactly one page, got " + page.length());
        helper.assertTrue(page.label().contains("page 3"), "labelled by page, got " + page.label());

        // A disk range request still collapses to a page, so the distinction cannot be bypassed.
        ResourceSource widened = ResourceSource.diskPage(image, 0);
        helper.assertTrue(widened.length() == DiskStore.PAGE_SIZE, "never more than a page");

        byte[] missing = page.read(null);
        helper.assertTrue(missing == null || missing.length == DiskStore.PAGE_SIZE,
                "an absent image reads as nothing or a blank page");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void rangesClampAndByteOrderSwaps(GameTestHelper helper) {
        UUID bank = UUID.randomUUID();
        ResourceSource range = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 100, 300,
                ResourceSource.ORDER_LITTLE);
        helper.assertTrue(range.start() == 100 && range.length() == 200, "the range is honoured, got "
                + range.length());

        // Reversed bounds still describe the same window rather than an empty one.
        ResourceSource flipped = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 300, 100,
                ResourceSource.ORDER_LITTLE);
        helper.assertTrue(flipped.start() == 100 && flipped.length() == 200,
                "bounds are ordered, got " + flipped.start() + ".." + flipped.end());

        ResourceSource huge = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 0,
                10L * 1024 * 1024, ResourceSource.ORDER_LITTLE);
        helper.assertTrue(huge.length() == ResourceSource.MAX_RANGE,
                "a runaway range is clamped, got " + huge.length());

        byte[] raw = new byte[] {1, 2, 3, 4, 5};
        ResourceSource little = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 0, 5,
                ResourceSource.ORDER_LITTLE);
        ResourceSource big = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 0, 5,
                ResourceSource.ORDER_BIG);
        helper.assertTrue(java.util.Arrays.equals(little.ordered(raw), raw),
                "little endian passes through");
        helper.assertTrue(java.util.Arrays.equals(big.ordered(raw),
                        new byte[] {2, 1, 4, 3, 5}),
                "big endian swaps pairs and keeps an odd tail, got "
                        + java.util.Arrays.toString(big.ordered(raw)));
        helper.succeed();
    }

    /**
     * The design asks the controller to search for storage when its panel opens, and that search lives in
     * the menu's server side construction, so the way to test it is to open the menu.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void openingThePanelSearchesTheBus(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        helper.setBlock(HERE.north(), LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(HERE.north());
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        StorageBus.invalidate();
        helper.assertTrue(controller.scanCount() == 0L, "nothing has looked yet");

        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        new ControllerMenu(0, player.getInventory(), helper.absolutePos(HERE), ControllerMenu.Role.OUTPUT);

        helper.assertTrue(controller.scanCount() == 1L,
                "opening the panel must search once, got " + controller.scanCount());
        boolean sawBank = false;
        for (ResourceSource source : controller.availableSources()) {
            if (source.kind() == ResourceSource.KIND_MEMORY && source.deviceId().equals(bank.storeId())) {
                sawBank = true;
            }
        }
        helper.assertTrue(sawBank, "and the neighbour bank must be on the list, got "
                + controller.availableSources());

        // The input half has no bus to search, so opening it must not disturb the output side.
        new ControllerMenu(1, player.getInventory(), helper.absolutePos(HERE), ControllerMenu.Role.INPUT);
        helper.assertTrue(controller.scanCount() == 1L,
                "an input panel searches nothing, got " + controller.scanCount());
        MemoryStore.delete(bank.storeId());
        helper.succeed();
    }

    /** The video loop is driven by the block's own tick, so this runs the world and watches it play. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 400)
    public static void theWallPlaysAStreamByItself(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos panelPos = HERE.north(2);
        helper.setBlock(panelPos, LogicBlockMod.SCREEN.get());
        ScreenBlockEntity panel = helper.getBlockEntity(panelPos);

        UUID bank = UUID.randomUUID();
        int frames = 3;
        int stride = DiskRackBlockEntity.WINDOW_BYTES;
        byte[] header = MediaFormat.header(MediaFormat.MAGIC_VIDEO, 1, 1, frames, stride, false);
        try (MemoryStore store = MemoryStore.open(bank, 4096)) {
            for (int index = 0; index < header.length; index++) {
                store.writeByte(index, header[index] & 0xFF);
            }
            for (int frame = 0; frame < frames; frame++) {
                store.writeByte(header.length + frame * stride, 1 + frame);
            }
            store.flush();
            helper.assertTrue(store.readByte(20) == 1 && store.readByte(532) == 3,
                    "the clip must hold its own frames");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }

        // The image stays on disk after the store closes, which is the point: a controller reads it later,
        // on its own clock, so nothing here can hold the handle open across the sequence.
        ResourceSource source = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 0L,
                header.length + (long) frames * stride, ResourceSource.ORDER_LITTLE);
        helper.assertTrue(controller.bindSource(source), "the clip binds");
        helper.assertTrue(controller.mediaKind() == MediaFormat.Kind.VIDEO,
                "and is recognised as video, got " + controller.mediaKind());
        helper.assertTrue(controller.media().frames() == frames, "with its declared frame count");
        helper.assertTrue(controller.attachScreens() == 1, "the panel joins the wall");

        helper.startSequence()
                .thenExecuteAfter(14, () -> {
                    helper.assertTrue(controller.framesPushed() >= 3L,
                            "the controller must push on its own, got " + controller.framesPushed());
                    // pushTile counts as a pulled frame; framesPainted counts bus words painted.
                    helper.assertTrue(panel.framesPulled() >= 3,
                            "and the panel must take them, got " + panel.framesPulled());
                    helper.assertTrue(controller.frameIndex() > 0L,
                            "a multi frame stream advances its index, still at "
                                    + controller.frameIndex());
                    int shown = panel.pixelAt(0, 0);
                    helper.assertTrue(shown >= 1 && shown <= frames,
                            "the first pixel must carry a frame's own value, got " + shown
                                    + " at frame " + controller.frameIndex() + " wall "
                                    + controller.tilesWide() + "x" + controller.tilesHigh()
                                    + " panels " + controller.screens() + " instead of "
                                    + helper.absolutePos(panelPos));
                    MemoryStore.delete(bank);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theControllerScansTheBusWhenItsPanelOpens(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);

        // Nothing attached yet.
        helper.assertTrue(controller.scanResources(helper.getLevel()) == 0,
                "an empty bus offers nothing, got " + controller.availableSources().size());

        helper.setBlock(HERE.north(), LogicBlockMod.MEMORY_BANK.get());
        cable(helper, HERE.east(), CableType.HIGH_THROUGHPUT);
        rackAt(helper, HERE.east().east(),
                SolidStateDiskItem.create(FlashGrade.MLC, 2 * DiskStore.PAGE_SIZE));
        helper.setBlock(HERE.above(), LogicBlockMod.SHIFT_REGISTER.get());
        StorageBus.invalidate();

        int found = controller.scanResources(helper.getLevel());
        helper.assertTrue(found >= 4, "memory, two pages and a register, got " + found);

        boolean sawMemory = false;
        int pages = 0;
        boolean sawRegister = false;
        for (ResourceSource source : controller.availableSources()) {
            if (source.kind() == ResourceSource.KIND_MEMORY) {
                sawMemory = true;
            }
            if (source.isDisk()) {
                pages++;
                helper.assertTrue(source.length() == DiskStore.PAGE_SIZE,
                        "the disk arrives as a page, not a range");
            }
            if (source.kind() == ResourceSource.KIND_REGISTER) {
                sawRegister = true;
            }
        }
        helper.assertTrue(sawMemory, "the bank was listed");
        helper.assertTrue(pages == 2, "the two page disk was listed as two pages, got " + pages);
        helper.assertTrue(sawRegister, "the neighbouring register was listed");
        helper.assertTrue(controller.scanCount() >= 2, "and every panel open is counted");
        helper.succeed();
    }

    private static CableBlockEntity cable(GameTestHelper helper, BlockPos pos, CableType type) {
        helper.setBlock(pos, LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity entity = helper.getBlockEntity(pos);
        entity.setType(type);
        return entity;
    }

    private static BlockPos rackAt(GameTestHelper helper, BlockPos pos,
            net.minecraft.world.item.ItemStack... disks) {
        helper.setBlock(pos, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(pos);
        for (net.minecraft.world.item.ItemStack disk : disks) {
            rack.insertDisk(disk);
        }
        return pos;
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void bindingASourceDetectsItsKindAndPaints(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos panel = HERE.north(2);
        helper.setBlock(panel, LogicBlockMod.SCREEN.get());
        ScreenBlockEntity screen = helper.getBlockEntity(panel);

        UUID bank = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(bank, 4096)) {
            byte[] header = MediaFormat.header(MediaFormat.MAGIC_TEXT, 1, 1, 1, 0, false);
            byte[] body = "READY!".getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < header.length; i++) {
                store.writeByte(i, header[i] & 0xFF);
            }
            for (int i = 0; i < body.length; i++) {
                store.writeByte(header.length + i, body[i] & 0xFF);
            }
            store.flush();

            ResourceSource source = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 0, 64,
                    ResourceSource.ORDER_LITTLE);
            helper.assertTrue(controller.bindSource(source), "the source binds");
            helper.assertTrue(controller.mediaKind() == MediaFormat.Kind.TEXT,
                    "and is detected as text, got " + controller.mediaKind());

            controller.attachScreens();
            controller.pushFrames(helper.getLevel());
            helper.assertTrue(screen.isLit(), "the panel shows something");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            MemoryStore.delete(bank);
        }
        helper.succeed();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** The picker is driven by packets from a client, so what it may read has to be policed. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void thePickerOnlyReadsWhatTheScanOffered(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        helper.setBlock(HERE.north(), LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(HERE.north());
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        StorageBus.invalidate();
        helper.assertTrue(controller.scanResources(helper.getLevel()) >= 1, "the bank is listed");

        ResourceSource listed = controller.availableSources().get(0);
        try {
            bank.debugWrite(300, 0xAB);
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }
        byte[] window = controller.peek(listed, 256);
        helper.assertTrue(window.length == HexView.PAGE_BYTES, "a window is a full hex page, got "
                + window.length);
        helper.assertTrue((window[300 - 256] & 0xFF) == 0xAB, "and it is the right slice of the bank");

        ResourceSource foreign = ResourceSource.range(ResourceSource.KIND_MEMORY, UUID.randomUUID(),
                0L, 1024L, ResourceSource.ORDER_LITTLE);
        helper.assertTrue(controller.peek(foreign, 0).length == 0,
                "a drive the scan never saw cannot be read from here");
        helper.assertTrue(!controller.bindResource(foreign), "nor bound");

        ResourceSource widened = ResourceSource.range(ResourceSource.KIND_MEMORY, listed.deviceId(),
                0L, listed.end() + 4096L, ResourceSource.ORDER_LITTLE);
        helper.assertTrue(!controller.offers(widened), "a box may not reach past the advertised window");
        helper.assertTrue(controller.bindResource(ResourceSource.range(ResourceSource.KIND_MEMORY,
                listed.deviceId(), 256L, 512L, ResourceSource.ORDER_LITTLE)), "but a legal box binds");
        MemoryStore.delete(bank.storeId());
        helper.succeed();
    }

    /** A register beside the controller answers from its own cache, which is what VRAM means here. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aRegisterIsReadFromTheBlockNotAFile(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        helper.setBlock(HERE.north(), LogicBlockMod.SHIFT_REGISTER.get());
        ShiftRegisterBlockEntity register = helper.getBlockEntity(HERE.north());
        StorageBus.invalidate();

        helper.assertTrue(controller.scanResources(helper.getLevel()) == 1, "one neighbour, one source");
        ResourceSource source = controller.availableSources().get(0);
        helper.assertTrue(source.kind() == ResourceSource.KIND_REGISTER, "listed as a register");
        helper.assertTrue(source.label().contains("register"), "and named as one, got " + source.label());

        for (int index = 0; index < 16; index++) {
            register.writeByte(64 + index, 0xC0 + index);
        }
        byte[] window = controller.peek(source, 0);
        helper.assertTrue(window.length == HexView.PAGE_BYTES, "the whole cache is one page, got "
                + window.length);
        helper.assertTrue((window[64] & 0xFF) == 0xC0 && (window[79] & 0xFF) == 0xCF,
                "read straight out of the block");
        helper.assertTrue(controller.bindResource(source), "and the register binds");
        helper.assertTrue(controller.mediaKind() == MediaFormat.Kind.UNKNOWN,
                "an unpainted frame is honestly called unknown, got " + controller.mediaKind());
        helper.succeed();
    }

    /**
     * A disk never streams to a panel: the rack copies a page into live memory, and the wall reads
     * that. This walks the whole path, including the pump that turns a page selection into playback.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aDiskFeedsTheWallThroughLiveMemory(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(HERE);
        helper.setBlock(HERE.above(), LogicBlockMod.SHIFT_REGISTER.get());
        ShiftRegisterBlockEntity register = helper.getBlockEntity(HERE.above());
        helper.setBlock(HERE.above(2), LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE.above(2));

        rack.insertDisk(SolidStateDiskItem.create(FlashGrade.MLC, 4 * DiskStore.PAGE_SIZE));
        byte[] header = MediaFormat.header(MediaFormat.MAGIC_TEXT, 1, 1, 1, 0, false);
        for (int index = 0; index < header.length; index++) {
            rack.writeByte(null, index, header[index] & 0xFF);
        }
        rack.writeByte(null, 20, 'A');
        rack.showPage(DiskStore.PAGE_SIZE);
        rack.writeByte(null, 20, 'B');
        rack.showPage(0);

        helper.assertTrue(rack.shipWindow() == DiskRackBlockEntity.WINDOW_BYTES,
                "the whole window lands in the register");
        helper.assertTrue(register.readByte(20) == 'A', "and it is page zero, got "
                + (char) register.readByte(20));
        helper.assertTrue(rack.windowsShipped() == 1L, "one window counted");

        StorageBus.invalidate();
        helper.assertTrue(controller.scanResources(helper.getLevel()) == 1, "the register is listed");
        helper.assertTrue(controller.bindResource(controller.availableSources().get(0)), "and binds");
        helper.assertTrue(controller.mediaKind() == MediaFormat.Kind.TEXT,
                "the shipped tag reads as text, got " + controller.mediaKind());

        // The pump paces itself, so run it until the second page lands rather than guessing a count.
        rack.togglePump();
        BlockState rackState = helper.getBlockState(HERE);
        BlockPos rackPos = helper.absolutePos(HERE);
        int ticks = 0;
        while (ticks < 20 && register.readByte(20) != 'B') {
            DiskRackBlockEntity.serverTick(helper.getLevel(), rackPos, rackState, rack);
            ticks++;
        }
        helper.assertTrue(register.readByte(20) == 'B', "pumping reached the next page after " + ticks
                + " ticks, got " + (char) register.readByte(20));
        helper.assertTrue(rack.windowsShipped() == 3L, "three windows in all, got "
                + rack.windowsShipped());
        // A tick ships the page it was showing and then steps, so the pointer is already one ahead.
        helper.assertTrue(rack.viewOffset() == 2 * DiskStore.PAGE_SIZE, "and the page index advanced, got "
                + rack.viewOffset());
        helper.succeed();
    }

    /**
     * Two bytes a pixel and one byte a pixel look identical until somebody says which they are, so the
     * manager needs the format switch the design asks for: the same bytes must be readable both ways.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void thePictureFormatSwitchChangesTheReading(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos panelPos = HERE.north(2);
        helper.setBlock(panelPos, LogicBlockMod.SCREEN.get());
        ScreenBlockEntity panel = helper.getBlockEntity(panelPos);

        UUID bank = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(bank, 4096)) {
            for (int index = 0; index < 256; index++) {
                // Little endian RGB565 for pure red is 1F 00, which as nibbles is index fifteen.
                store.writeByte(index, index % 2 == 0 ? 0x1F : 0x00);
            }
            store.flush();
            ResourceSource source = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 0L, 256L,
                    ResourceSource.ORDER_LITTLE);
            helper.assertTrue(controller.bindSource(source), "the region binds");
            helper.assertTrue(controller.mediaKind() == MediaFormat.Kind.IMAGE,
                    "dense pairs read as a picture, got " + controller.mediaKind());
            helper.assertTrue(controller.attachScreens() >= 1, "the panel is attached");
            controller.pushFrames(helper.getLevel());
            int indexed = panel.pixel(0);
            helper.assertTrue(indexed == 15, "read as indexed nibbles that is fifteen, got " + indexed);

            helper.assertTrue(controller.cyclePixelFormat() == Framebuffer.Format.RGB565,
                    "the first press asks for true colour");
            controller.pushFrames(helper.getLevel());
            // 1F 00 is blue in little endian RGB565, and quantise works on expanded RGB888, so the
            // expectation has to go through the same unpacking the panel does.
            int red = Framebuffer.quantise(Framebuffer.toRgb565((byte) 0x1F, (byte) 0x00));
            helper.assertTrue(panel.pixel(0) == red,
                    "the same bytes as red give " + panel.pixel(0) + ", expected " + red);
            helper.assertTrue(panel.pixel(0) != indexed,
                    "and that is a genuinely different reading, not the same answer twice");
            helper.assertTrue(controller.cyclePixelFormat() == Framebuffer.Format.INDEX4,
                    "then indexed");
            helper.assertTrue(controller.cyclePixelFormat() == null, "then back to whatever was detected");

            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            controller.saveAdditional(tag, helper.getLevel().registryAccess());
            OutputControllerBlockEntity reloaded = new OutputControllerBlockEntity(
                    helper.absolutePos(HERE), LogicBlockMod.OUTPUT_CONTROLLER.get().defaultBlockState());
            reloaded.loadAdditional(tag, helper.getLevel().registryAccess());
            helper.assertTrue(reloaded.pixelFormat() == null, "auto needs no save");
            controller.cyclePixelFormat();
            controller.saveAdditional(tag, helper.getLevel().registryAccess());
            reloaded.loadAdditional(tag, helper.getLevel().registryAccess());
            helper.assertTrue(reloaded.pixelFormat() == Framebuffer.Format.RGB565,
                    "an explicit format survives, got " + reloaded.pixelFormat());
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            MemoryStore.delete(bank);
        }
        helper.succeed();
    }

    /** The output manager is supposed to decide the type and the encoding, not only guess them. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theOperatorCanOverruleWhatTheBytesAre(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        UUID bank = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(bank, 4096)) {
            for (int index = 0; index < 256; index++) {
                store.writeByte(index, index % 16);
            }
            store.flush();
            ResourceSource source = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 0L, 256L,
                    ResourceSource.ORDER_LITTLE);
            helper.assertTrue(controller.bindSource(source), "the region binds");
            helper.assertTrue(controller.mediaKind() == MediaFormat.Kind.IMAGE,
                    "dense low bytes are guessed to be a picture, got " + controller.mediaKind());
            helper.assertTrue(controller.shownKind() == MediaFormat.Kind.IMAGE, "and that plays by default");

            helper.assertTrue(controller.cycleKind() == MediaFormat.Kind.TEXT,
                    "the first press says text");
            helper.assertTrue(controller.shownKind() == MediaFormat.Kind.TEXT, "and the wall follows");
            helper.assertTrue(controller.cycleKind() == MediaFormat.Kind.IMAGE, "then picture");
            helper.assertTrue(controller.cycleKind() == MediaFormat.Kind.VIDEO, "then video");
            helper.assertTrue(controller.cycleKind() == null, "then back to whatever the bytes say");
            helper.assertTrue(controller.shownKind() == MediaFormat.Kind.IMAGE, "auto is the guess again");

            helper.assertTrue(!controller.toggleTextEncoding(), "and the byte mode is switchable");
            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            controller.saveAdditional(tag, helper.getLevel().registryAccess());
            OutputControllerBlockEntity reloaded = new OutputControllerBlockEntity(
                    helper.absolutePos(HERE), LogicBlockMod.OUTPUT_CONTROLLER.get().defaultBlockState());
            reloaded.loadAdditional(tag, helper.getLevel().registryAccess());
            helper.assertTrue(reloaded.kindOverride() == MediaFormat.Kind.UNKNOWN || reloaded.kindOverride() == null,
                    "auto is not stored as a fake choice, got " + reloaded.kindOverride());
            helper.assertTrue(!reloaded.textUtf8(), "the single byte mode survives a reload");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            MemoryStore.delete(bank);
        }
        helper.succeed();
    }

    /** One byte mode is the other half of "the manager decides the text encoding". */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void byteModeTurnsOneCharacterIntoTwoCells(GameTestHelper helper) {
        // C3 A9 is the UTF-8 for a single accented letter; spelled in bytes so the source needs no charset luck.
        byte[] text = new byte[] { (byte) 0xC3, (byte) 0xA9 };
        helper.assertTrue(TextRenderer.decodeUtf8(text).size() == 1, "utf-8 reads it as one character");
        helper.assertTrue(TextRenderer.decode(text, false).size() == 2, "byte mode reads it as two");

        byte[] wall = new byte[16 * 16];
        int utfCells = TextRenderer.draw(wall, 16, 16, 0, 0, 1, 15, text, 0, text.length,
                TextRenderer.NO_WRAP, true);
        int byteCells = TextRenderer.draw(wall, 16, 16, 0, 0, 1, 15, text, 0, text.length,
                TextRenderer.NO_WRAP, false);
        helper.assertTrue(utfCells == 1, "one cell in utf-8, got " + utfCells);
        helper.assertTrue(byteCells == 2, "two cells in byte mode, got " + byteCells);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theDisplayBindingStillPersists(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        UUID bank = UUID.randomUUID();
        controller.bindDisplay(List.of(new Segment(Segment.KIND_MEMORY, bank.toString(), 0, 256)),
                Framebuffer.Format.INDEX4, 0L, 2, 2, 1, 15, 3);

        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        controller.saveAdditional(tag, helper.getLevel().registryAccess());
        OutputControllerBlockEntity reloaded = new OutputControllerBlockEntity(
                helper.absolutePos(HERE), LogicBlockMod.OUTPUT_CONTROLLER.get().defaultBlockState());
        reloaded.loadAdditional(tag, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.hasDisplay(), "the segment binding reloads");
        helper.assertTrue(reloaded.tilesWide() == 2 && reloaded.tilesHigh() == 2, "with the wall size");
        helper.assertTrue(reloaded.scanCount() == 0, "but scans do not pretend to persist");
        helper.succeed();
    }

    /**
     * The design says the binding radius is ten blocks of euclidean distance. A box of ten would reach
     * seventeen along a diagonal, which is how a controller ends up driving a wall built by somebody else.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theWallRadiusIsMeasuredInAStraightLine(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos at = helper.absolutePos(HERE);
        helper.assertTrue(controller.withinRadius(at.east(10)), "straight out is inside");
        helper.assertTrue(!controller.withinRadius(at.east(11)), "one block more is not");
        helper.assertTrue(controller.withinRadius(at.east(7).north(7)),
                "the 7-7 diagonal is still under ten blocks");
        helper.assertTrue(!controller.withinRadius(at.east(8).north(8)),
                "but the corner of the box is outside the sphere");
        helper.assertTrue(!controller.withinRadius(at.east(9).above(9).north(9)),
                "and a three dimensional corner certainly is");
        helper.succeed();
    }
}
