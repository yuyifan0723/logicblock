package com.logicblock;

import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The wide bus is what makes a storage device visible to a terminal, so this checks discovery, the
 * caching, and that a narrow cable does not suddenly turn into an address space.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class StorageBusGameTests {
    private static final BlockPos HERE = new BlockPos(1, 1, 1);

    private static ServerLevel server(GameTestHelper helper) {
        return (ServerLevel) helper.getLevel();
    }

    private static CableBlockEntity cable(GameTestHelper helper, BlockPos pos, CableType type) {
        helper.setBlock(pos, LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity entity = helper.getBlockEntity(pos);
        entity.setType(type);
        return entity;
    }

    private static BlockPos rackAt(GameTestHelper helper, BlockPos pos, ItemStack... disks) {
        helper.setBlock(pos, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(pos);
        for (ItemStack disk : disks) {
            rack.insertDisk(disk);
        }
        return pos;
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aWideCableRevealsTheRackBehindIt(GameTestHelper helper) {
        cable(helper, HERE, CableType.HIGH_THROUGHPUT);
        cable(helper, HERE.north(), CableType.HIGH_THROUGHPUT);
        rackAt(helper, HERE.north().north(),
                SolidStateDiskItem.create(FlashGrade.MLC, 4 * 1024 * 1024));
        StorageBus.invalidate();

        List<StorageBus.DeviceRef> devices = StorageBus.devices(server(helper), helper.absolutePos(HERE));
        helper.assertTrue(devices.size() == 1, "one disk on the run, got " + devices.size());
        helper.assertTrue(devices.get(0).kind() == Segment.KIND_DISK, "it is a disk");
        helper.assertTrue(devices.get(0).label().contains("MLC"), "named by grade, got "
                + devices.get(0).label());
        helper.assertTrue(devices.get(0).sizeBytes() == 4L * 1024 * 1024,
                "with its real size, got " + devices.get(0).sizeBytes());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void memoryBanksAreOfferedToo(GameTestHelper helper) {
        cable(helper, HERE, CableType.HIGH_THROUGHPUT);
        helper.setBlock(HERE.north(), LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(HERE.north());
        StorageBus.invalidate();

        List<StorageBus.DeviceRef> devices = StorageBus.devices(server(helper), helper.absolutePos(HERE));
        helper.assertTrue(devices.size() == 1, "the bank shows up, got " + devices.size());
        helper.assertTrue(devices.get(0).kind() == Segment.KIND_MEMORY, "as a memory region");
        helper.assertTrue(devices.get(0).id().equals(bank.storeId()), "keyed by the bank image");
        helper.assertTrue(devices.get(0).sizeBytes() == bank.capacityBytes(),
                "advertising the installed size, got " + devices.get(0).sizeBytes());

        Segment segment = StorageBus.segmentFor(devices.get(0));
        helper.assertTrue(segment.length() > 0 && segment.offset() == 0L, "usable as a segment");
        helper.assertTrue(SegmentStore.totalLength(List.of(segment)) == segment.length(),
                "and it reports the same total");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aNarrowCableIsNotAnAddressSpace(GameTestHelper helper) {
        cable(helper, HERE, CableType.LOSSY_4);
        cable(helper, HERE.north(), CableType.LOSSY_4);
        rackAt(helper, HERE.north().north(), SolidStateDiskItem.create(FlashGrade.TLC, 1024 * 1024));
        StorageBus.invalidate();

        List<StorageBus.DeviceRef> devices = StorageBus.devices(server(helper), helper.absolutePos(HERE));
        // The rack touches a 4-bit cable, so it is not on the wide bus the terminal reads from.
        helper.assertTrue(devices.isEmpty(),
                "a lossy four bit run must reveal nothing, got " + devices.size());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void discoveryIsCachedUntilTheCableChanges(GameTestHelper helper) {
        cable(helper, HERE, CableType.HIGH_THROUGHPUT);
        rackAt(helper, HERE.north(), SolidStateDiskItem.create(FlashGrade.SLC, 1024 * 1024));
        StorageBus.invalidate();

        List<StorageBus.DeviceRef> first = StorageBus.devices(server(helper), helper.absolutePos(HERE));
        helper.assertTrue(first.size() == 1, "found once");
        helper.assertTrue(StorageBus.cachedEntries() >= 1, "the answer is cached");

        // Pulling the disk changes the world without touching the cable epoch, so the cache is
        // refreshed by the bump the rack itself reports.
        DiskRackBlockEntity rack = helper.getBlockEntity(HERE.north());
        rack.ejectDisk(0);
        List<StorageBus.DeviceRef> after = StorageBus.devices(server(helper), helper.absolutePos(HERE));
        helper.assertTrue(after.isEmpty(), "the emptied rack disappears, got " + after.size());

        rack.insertDisk(SolidStateDiskItem.create(FlashGrade.QLC, 1024 * 1024));
        List<StorageBus.DeviceRef> again = StorageBus.devices(server(helper), helper.absolutePos(HERE));
        helper.assertTrue(again.size() == 1 && again.get(0).label().contains("QLC"),
                "and a new disk is seen, got " + again);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aDeviceBesideTheMachineCountsDirectly(GameTestHelper helper) {
        // No cable at all: pointing a terminal straight at a bank is the zero wiring case.
        helper.setBlock(HERE.north(), LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(HERE.north());
        UUID id = bank.storeId();
        StorageBus.invalidate();

        List<StorageBus.DeviceRef> devices = StorageBus.devices(server(helper), helper.absolutePos(HERE));
        helper.assertTrue(devices.size() == 1, "the neighbour is found, got " + devices.size());
        helper.assertTrue(devices.get(0).id().equals(id), "and it is the right bank");
        helper.succeed();
    }
}
