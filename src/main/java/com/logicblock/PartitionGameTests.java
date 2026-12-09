package com.logicblock;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The design lists partitions next to the file tree and the lookup table, so a carved disk has to behave
 * like one: extents that fit and do not overlap, allocation that cannot leak into a neighbour, and a
 * partition still holding data that refuses to be removed.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class PartitionGameTests {

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aFormattedDiskReportsOneWholeExtent(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        try (DiskStore store = DiskStore.open(id, 16 * 1024)) {
            helper.assertTrue(!store.isFormatted(), "a fresh image is not formatted yet");
            store.format();
            List<DiskStore.Partition> parts = store.partitions();
            helper.assertTrue(parts.size() == 1 && parts.get(0).name().equals(DiskStore.WHOLE_DISK),
                    "formatting yields the whole disk extent, got " + parts);
            helper.assertTrue(parts.get(0).clusters() == store.clusterCount(),
                    "and it covers every cluster, got " + parts.get(0).clusters() + " of "
                            + store.clusterCount());
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            deleteQuietly(id);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void partitionsMustFitAndMustNotOverlap(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        try (DiskStore store = DiskStore.open(id, 32 * 1024)) {
            store.format();
            int clusters = store.clusterCount();
            helper.assertTrue(store.addPartition("LOGS", 2, 4), "a free range can be carved");
            helper.assertTrue(store.partition("LOGS") != null, "and is listed by name");
            helper.assertTrue(!store.addPartition("LOGS", 10, 2), "names have to be unique");
            helper.assertTrue(!store.addPartition("OVER", 4, 4), "ranges may not overlap, got "
                    + store.partitions());
            helper.assertTrue(!store.addPartition("OUT", clusters - 1, 8),
                    "nor reach past the end of the disk");
            helper.assertTrue(!store.addPartition("", 6, 2), "and an extent needs a name");
            helper.assertTrue(store.addPartition("SPARE", 8, 2), "a free range after the first still fits");
            // An extent nothing has been written into can be given back...
            helper.assertTrue(store.removePartition("LOGS"), "an unused extent can be dropped");
            helper.assertTrue(store.partition("LOGS") == null, "and then it is gone");
            // ...but one that holds a file must not be, because the file would point at nothing.
            helper.assertTrue(store.addPartition("LOGS", 2, 4), "carve it again for the next claim");
            store.writeFile("KEPT.BIN", new byte[DiskStore.PAGE_SIZE], "LOGS");
            helper.assertTrue(!store.removePartition("LOGS"),
                    "a partition holding a file refuses to be removed");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            deleteQuietly(id);
        }
        helper.succeed();
    }

    /** The property that makes partitions worth having at all. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aFileCannotGrowPastItsPartition(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        try (DiskStore store = DiskStore.open(id, 32 * 1024)) {
            store.format();
            helper.assertTrue(store.addPartition("SMALL", 2, 2), "carve a two cluster extent");
            byte[] payload = new byte[DiskStore.PAGE_SIZE * 3];
            for (int index = 0; index < payload.length; index++) {
                payload[index] = (byte) index;
            }
            boolean refused = false;
            try {
                store.writeFile("BIG.BIN", payload, "SMALL");
            } catch (IOException e) {
                refused = e.getMessage() != null && e.getMessage().contains("SMALL");
            }
            helper.assertTrue(refused, "writing three clusters into two must be refused by name");

            byte[] inside = new byte[DiskStore.PAGE_SIZE * 2];
            inside[0] = 0x7E;
            store.writeFile("TIGHT.BIN", inside, "SMALL");
            DiskStore.Partition scope = store.partition("SMALL");
            int first = store.firstClusterOf("TIGHT.BIN");
            helper.assertTrue(first >= scope.firstCluster()
                            && first + 1 < scope.firstCluster() + scope.clusters(),
                    "the file must live wholly inside its extent, started at " + first);
            helper.assertTrue(store.readFile("TIGHT.BIN")[0] == 0x7E, "and its bytes must read back");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            deleteQuietly(id);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theRackListsTheTable(GameTestHelper helper) {
        net.minecraft.core.BlockPos here = new net.minecraft.core.BlockPos(1, 1, 1);
        helper.setBlock(here, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(here);
        rack.insertDisk(SolidStateDiskItem.create(FlashGrade.MLC, 32 * 1024));
        helper.assertTrue(!rack.partitions().isEmpty(),
                "the panel must show the table, got " + rack.partitions());
        helper.assertTrue(rack.partitions().get(0).startsWith(DiskStore.WHOLE_DISK + "@"),
                "as name plus range, got " + rack.partitions());
        helper.succeed();
    }

    private static void deleteQuietly(UUID id) {
        try {
            DiskStore.deleteImage(id.toString());
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("cleanup failed for {}", id, e);
        }
    }
}
