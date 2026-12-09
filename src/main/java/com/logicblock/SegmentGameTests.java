package com.logicblock;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The segment list is the address space the display side is built on, so its arithmetic is checked
 * here rather than through a screen: concatenation order, requests that straddle a boundary, and
 * what happens when a device has gone away.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class SegmentGameTests {

    private static Segment memory(UUID bank, long offset, int length) {
        return new Segment(Segment.KIND_MEMORY, bank.toString(), offset, length);
    }

    private static Segment disk(UUID image, long offset, int length) {
        return new Segment(Segment.KIND_DISK, image.toString(), offset, length);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void segmentsConcatenateInOrder(GameTestHelper helper) {
        UUID bank = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(bank, 4096)) {
            for (int i = 0; i < 64; i++) {
                store.writeByte(i, i);
            }
            for (int i = 0; i < 64; i++) {
                store.writeByte(1000 + i, 200 + i);
            }
            store.flush();

            List<Segment> list = List.of(memory(bank, 0, 16), memory(bank, 1000, 16));
            helper.assertTrue(SegmentStore.totalLength(list) == 32,
                    "two sixteen byte segments make thirty two, got " + SegmentStore.totalLength(list));

            byte[] first = SegmentStore.read(list, 0, 32);
            helper.assertTrue((first[0] & 0xFF) == 0 && (first[15] & 0xFF) == 15,
                    "the first segment reads from its own base");
            helper.assertTrue((first[16] & 0xFF) == 200 && (first[31] & 0xFF) == 215,
                    "the second segment follows immediately, got " + (first[16] & 0xFF));

            // A request that straddles the boundary must take the tail of one and head of the next.
            byte[] across = SegmentStore.read(list, 14, 4);
            helper.assertTrue((across[0] & 0xFF) == 14 && (across[1] & 0xFF) == 15
                            && (across[2] & 0xFF) == 200 && (across[3] & 0xFF) == 201,
                    "a straddling read must be stitched, got " + (across[2] & 0xFF));
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        } finally {
            quietlyDelete(bank);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void writingThroughSegmentsScattersBack(GameTestHelper helper) {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        try (MemoryStore a = MemoryStore.open(first, 4096); MemoryStore b = MemoryStore.open(second, 4096)) {
            List<Segment> list = List.of(memory(first, 0, 8), memory(second, 64, 8));

            byte[] payload = new byte[12];
            for (int i = 0; i < payload.length; i++) {
                payload[i] = (byte) (0x10 + i);
            }
            long written = SegmentStore.write(list, 4, payload);
            helper.assertTrue(written == 12, "all twelve bytes land somewhere, got " + written);

            helper.assertTrue((a.readByte(4) & 0xFF) == 0x10, "the first four go to the first device");
            helper.assertTrue((a.readByte(7) & 0xFF) == 0x13, "and fill it to its end");
            helper.assertTrue((b.readByte(64) & 0xFF) == 0x14, "the rest start at the second base");
            helper.assertTrue((b.readByte(67) & 0xFF) == 0x17, "the tail is written too");

            // Reading it back through the same list must reproduce the payload.
            byte[] roundTrip = SegmentStore.read(list, 4, 12);
            helper.assertTrue(java.util.Arrays.equals(roundTrip, payload),
                    "the stream must read back unchanged");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        } finally {
            quietlyDelete(first);
            quietlyDelete(second);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void diskAndMemorySegmentsMix(GameTestHelper helper) {
        UUID image = UUID.randomUUID();
        UUID bank = UUID.randomUUID();
        try (DiskStore store = DiskStore.open(image, 8 * 1024)) {
            store.format();
            byte[] page = new byte[DiskStore.PAGE_SIZE];
            for (int i = 0; i < 32; i++) {
                page[i] = (byte) (0xA0 + i);
            }
            store.writePage(DiskStore.FIRST_DATA_PAGE, page);

            try (MemoryStore ram = MemoryStore.open(bank, 4096)) {
                ram.writeByte(16, 0x5A);
                ram.flush();
            }

            List<Segment> list = List.of(
                    disk(image, (long) DiskStore.FIRST_DATA_PAGE * DiskStore.PAGE_SIZE, 16),
                    memory(bank, 16, 4));
            byte[] read = SegmentStore.read(list, 0, 20);
            helper.assertTrue((read[0] & 0xFF) == 0xA0, "the disk part comes first");
            helper.assertTrue((read[15] & 0xFF) == 0xAF, "and runs to its length");
            helper.assertTrue((read[16] & 0xFF) == 0x5A, "then the memory part follows, got "
                    + (read[16] & 0xFF));
            DiskStore.deleteImage(image.toString());
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        } finally {
            quietlyDelete(bank);
        }
        helper.succeed();
    }

    private static void quietlyDelete(UUID id) {
        MemoryStore.delete(id);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void missingDevicesReadAsZeroInsteadOfThrowing(GameTestHelper helper) {
        UUID gone = UUID.randomUUID();
        List<Segment> list = List.of(memory(gone, 0, 8), disk(gone, 0, 8));
        byte[] read = SegmentStore.read(list, 0, 16);
        helper.assertTrue(read.length == 16, "the request length is honoured");
        for (byte value : read) {
            helper.assertTrue(value == 0, "a vanished device reads as zero");
        }
        helper.assertTrue(SegmentStore.write(list, 0, new byte[] {1, 2, 3}) >= 0L,
                "writing to nothing reports rather than exploding");

        helper.assertTrue(SegmentStore.normalise(null).isEmpty(), "a null list is empty, not an error");
        helper.assertTrue(SegmentStore.normalise(List.of(new Segment(9, "x", 0, 4))).isEmpty(),
                "an unknown kind is dropped");
        helper.assertTrue(SegmentStore.normalise(List.of(new Segment(Segment.KIND_MEMORY, "u", 0, 0)))
                .isEmpty(), "a zero length segment is dropped");

        List<Segment> many = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            many.add(memory(gone, i, 4));
        }
        helper.assertTrue(SegmentStore.normalise(many).size() == SegmentStore.MAX_SEGMENTS,
                "the list is bounded, got " + SegmentStore.normalise(many).size());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void segmentsRoundTripThroughTheirDescription(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        Segment segment = memory(id, 1234, 512);
        Segment parsed = SegmentStore.parse(segment.toString());
        helper.assertTrue(parsed != null, "a segment must parse back, got " + segment);
        helper.assertTrue(parsed.kind() == segment.kind(), "same kind");
        helper.assertTrue(parsed.id().equals(id.toString()), "same device");
        helper.assertTrue(parsed.offset() == 1234, "same offset, got " + parsed.offset());
        helper.assertTrue(parsed.length() == 512, "same length, got " + parsed.length());
        helper.assertTrue(SegmentStore.parse("nonsense") == null, "junk is refused");
        helper.assertTrue(SegmentStore.parse(null) == null, "and so is nothing");
        helper.succeed();
    }
}
