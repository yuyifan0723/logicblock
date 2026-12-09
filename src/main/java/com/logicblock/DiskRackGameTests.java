package com.logicblock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class DiskRackGameTests {
    private static final BlockPos POS = new BlockPos(2, 1, 2);

    private static DiskRackBlockEntity rack(GameTestHelper helper) {
        helper.setBlock(POS, LogicBlockMod.DISK_RACK.get());
        return helper.getBlockEntity(POS);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theRackTakesDisksAndRefusesEverythingElse(GameTestHelper helper) {
        DiskRackBlockEntity rack = rack(helper);
        Player player = helper.makeMockPlayer(GameType.CREATIVE);

        ItemStack stick = new ItemStack(Items.STICK);
        helper.assertTrue(!rack.insertDisk(stick), "a stick is not a disk");
        helper.assertTrue(rack.disks().get(0).isEmpty(), "the first bay stays empty");

        for (int i = 0; i < DiskRackBlockEntity.MAX_DISKS; i++) {
            ItemStack disk = SolidStateDiskItem.create(FlashGrade.MLC, 8 * 1024);
            helper.assertTrue(rack.insertDisk(disk), "bay " + i + " should accept a disk");
            helper.assertTrue(disk.isEmpty(), "inserting must consume the held disk");
        }
        ItemStack ninth = SolidStateDiskItem.create(FlashGrade.MLC, 8 * 1024);
        helper.assertTrue(!rack.insertDisk(ninth), "a ninth disk must be refused");
        helper.assertTrue(!ninth.isEmpty(), "and stays in the hand");

        helper.assertTrue(rack.selected() == DiskRackBlockEntity.MAX_DISKS - 1,
                "the last insert becomes the selected bay, got " + rack.selected());
        ItemStack ejected = rack.ejectDisk();
        StringBuilder bays = new StringBuilder();
        for (ItemStack bay : rack.disks()) {
            bays.append(bay.isEmpty() ? '-' : 'X');
        }
        helper.assertTrue(ejected != null && !ejected.isEmpty(),
                "eject should hand the disk back, bays " + bays);
        helper.assertTrue(bays.toString().endsWith("-"), "and clear that bay");
        helper.assertTrue(SolidStateDiskItem.getId(ejected) != null,
                "the ejected disk keeps its identity");
        helper.assertTrue(rack.disks().get(DiskRackBlockEntity.MAX_DISKS - 1).isEmpty(),
                "and empty that bay");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theWindowShowsWhatIsOnTheDisk(GameTestHelper helper) {
        DiskRackBlockEntity rack = rack(helper);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.SLC, 64 * 1024);
        rack.insertDisk(disk);
        // The rack keeps its own copy, so the bay is where the disk lives from here on.
        disk = rack.disks().get(rack.selected());

        byte[] text = "hello rack".getBytes(StandardCharsets.UTF_8);
        try (DiskStore store = SolidStateDiskItem.store(disk)) {
            byte[] page = new byte[DiskStore.PAGE_SIZE];
            System.arraycopy(text, 0, page, 0, text.length);
            store.writePage(DiskStore.FIRST_DATA_PAGE, page);
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }

        rack.showPage(DiskStore.FIRST_DATA_PAGE * DiskStore.PAGE_SIZE);
        helper.assertTrue(rack.viewOffset() == DiskStore.FIRST_DATA_PAGE * DiskStore.PAGE_SIZE,
                "the window should sit on the data page, got " + rack.viewOffset());
        StringBuilder seen = new StringBuilder();
        for (int i = 0; i < text.length; i++) {
            seen.append((char) (rack.viewBytes()[i] & 0xFF));
        }
        helper.assertTrue("hello rack".contentEquals(seen),
                "the hex window must show the stored text, got " + seen);

        rack.showPage(1 << 20);
        int lastPage = (64 * 1024 / DiskStore.PAGE_SIZE) - 1;
        helper.assertTrue(rack.viewOffset() == Math.min(lastPage,
                        (64 * 1024 - DiskRackBlockEntity.WINDOW_BYTES) / DiskStore.PAGE_SIZE) * DiskStore.PAGE_SIZE,
                "paging past the disk clamps, got " + rack.viewOffset());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void editingAByteCostsTheDiskAnErase(GameTestHelper helper) {
        DiskRackBlockEntity rack = rack(helper);
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.TLC, 8 * 1024);
        rack.insertDisk(disk);
        // The rack keeps its own copy, so the bay is where the disk lives from here on.
        disk = rack.disks().get(rack.selected());
        long before = SolidStateDiskItem.getWrites(disk);

        helper.assertTrue(rack.writeByte(player, 0x20, 0xA5), "the edit should land");
        helper.assertTrue((rack.viewBytes()[0x20] & 0xFF) == 0xA5,
                "the window must show the new byte, got " + (rack.viewBytes()[0x20] & 0xFF));
        helper.assertTrue(SolidStateDiskItem.getWrites(disk) == before + 1,
                "and the disk must be charged one write, got " + SolidStateDiskItem.getWrites(disk));

        helper.assertTrue(!rack.writeByte(player, DiskRackBlockEntity.WINDOW_BYTES, 0xFF),
                "an address outside the window must be refused");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aDiskWithEveryPageGoneIsDeclaredDead(GameTestHelper helper) {
        DiskRackBlockEntity rack = rack(helper);
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.QLC, 2 * DiskStore.PAGE_SIZE);
        rack.insertDisk(disk);
        // The rack keeps its own copy, so the bay is where the disk lives from here on.
        disk = rack.disks().get(rack.selected());

        SolidStateDiskItem.debugSetDamage(disk, 0, DiskWear.MAX_PAGE_DAMAGE);
        helper.assertTrue(!SolidStateDiskItem.isFullyDamaged(disk), "one good page left");
        helper.assertTrue(!SolidStateDiskItem.isDead(disk), "and no death mark yet");

        for (int page = 0; page < SolidStateDiskItem.diskPages(disk); page++) {
            SolidStateDiskItem.debugSetDamage(disk, page, DiskWear.MAX_PAGE_DAMAGE);
        }
        helper.assertTrue(SolidStateDiskItem.isFullyDamaged(disk), "every page worn out");
        SolidStateDiskItem.notifyDiskState(helper.getLevel(), player, disk);
        helper.assertTrue(SolidStateDiskItem.isDead(disk), "the disk must remember it is dead");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void formattingGivesTheDirectoryToListing(GameTestHelper helper) {
        DiskRackBlockEntity rack = rack(helper);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.MLC, 8 * 1024);
        rack.insertDisk(disk);
        // The rack keeps its own copy, so the bay is where the disk lives from here on.
        disk = rack.disks().get(rack.selected());

        rack.showPage(0);
        helper.assertTrue(rack.files().isEmpty(), "an unformatted disk lists nothing");

        try {
            SolidStateDiskItem.format(disk);
            try (DiskStore store = SolidStateDiskItem.store(disk)) {
                store.writeFile("BOOT.LOG", "first boot".getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }

        rack.showPage(0);
        helper.assertTrue(!rack.files().isEmpty(), "a formatted disk lists its files");
        helper.assertTrue(rack.files().get(0).startsWith("BOOT.LOG"),
                "the listing should name the file, got " + rack.files());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theStorageTrophiesLoadAndCarryTheirEvent(GameTestHelper helper) {
        var advancements = helper.getLevel().getServer().getAdvancements();
        var dead = advancements.get(net.minecraft.resources.ResourceLocation
                .fromNamespaceAndPath(LogicBlockMod.MODID, "dead_disk"));
        helper.assertTrue(dead != null, "the dead disk trophy must load from its json file");
        helper.assertTrue(dead.value().criteria().containsKey("break"),
                "and must expose its criterion, found " + dead.value().criteria().keySet());

        var cheap = advancements.get(net.minecraft.resources.ResourceLocation
                .fromNamespaceAndPath(LogicBlockMod.MODID, "cheap_disk"));
        helper.assertTrue(cheap != null && cheap.value().parent().isPresent(),
                "the cheap disk trophy must hang off a parent");
        helper.assertTrue(cheap != null && cheap.value().display().isPresent(),
                "and must carry the text players see");

        // The event string is what separates the two trophies, so read it back out of the codec.
        Object deadEvent = dead.value().criteria().get("break").triggerInstance();
        helper.assertTrue(deadEvent instanceof StorageEventTrigger.Instance
                        && StorageEventTrigger.BREAK_DISK.equals(((StorageEventTrigger.Instance) deadEvent).event()),
                "the dead disk criterion must decode to the break event, got " + deadEvent);
        Object cheapEvent = cheap.value().criteria().get("craft").triggerInstance();
        helper.assertTrue(cheapEvent instanceof StorageEventTrigger.Instance
                        && StorageEventTrigger.CRAFT_CHEAP_DISK
                                .equals(((StorageEventTrigger.Instance) cheapEvent).event()),
                "the cheap disk criterion must decode to the craft event, got " + cheapEvent);

        helper.assertTrue(LogicBlockMod.STORAGE_EVENT.get().id().equals(net.minecraft.resources.ResourceLocation
                        .fromNamespaceAndPath(LogicBlockMod.MODID, "storage_event")),
                "the trigger must register under the id the json names");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void diskCommandsAreRegisteredAndSeeTheImages(GameTestHelper helper) {
        java.util.UUID id = java.util.UUID.randomUUID();
        try (DiskStore store = DiskStore.open(id, 4 * 1024)) {
            store.format();
            store.writePage(3, new byte[DiskStore.PAGE_SIZE]);
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }

        try {
            helper.assertTrue(DiskStore.installedIds().contains(id.toString()),
                    "the operator listing must find the image");
            helper.assertTrue(DiskStore.sizeOf(id.toString()) == 4L * DiskStore.PAGE_SIZE,
                    "a formatted disk with one data page costs four pages, got "
                            + DiskStore.sizeOf(id.toString()));
            helper.assertTrue(DiskStore.deleteImage(id.toString()), "delete must report the image");
            helper.assertTrue(!DiskStore.installedIds().contains(id.toString()),
                    "and the listing must stop showing it");
            helper.assertTrue(!DiskStore.deleteImage(id.toString()),
                    "deleting an absent image must report nothing to do");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }

        var root = helper.getLevel().getServer().getCommands().getDispatcher().getRoot().getChild("logicblock");
        var disk = root == null ? null : root.getChild("disk");
        helper.assertTrue(disk != null, "the disk subtree must be registered");
        helper.assertTrue(disk.getChild("list") != null && disk.getChild("info") != null
                        && disk.getChild("delete") != null,
                "list, info and delete must all exist");
        var uuidArg = disk.getChild("info").getChild("uuid");
        helper.assertTrue(uuidArg != null, "info must take a disk identifier");
        helper.assertTrue(disk.getChild("delete").getChild("uuid") != null,
                "delete must name the image it removes");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theRackSavesEvenWithEmptyBays(GameTestHelper helper) {
        // Chunk saving used to throw here: an empty ItemStack cannot be encoded in this version.
        DiskRackBlockEntity empty = rack(helper);
        CompoundTag emptyTag = new CompoundTag();
        empty.saveAdditional(emptyTag, helper.getLevel().registryAccess());
        helper.assertTrue(emptyTag.getList("Disks", net.minecraft.nbt.Tag.TAG_COMPOUND).isEmpty(),
                "an empty rack writes no stacks");

        empty.insertDisk(SolidStateDiskItem.create(FlashGrade.MLC, 8 * 1024));
        empty.selectDisk(0);
        CompoundTag tag = new CompoundTag();
        empty.saveAdditional(tag, helper.getLevel().registryAccess());
        helper.assertTrue(tag.getList("Disks", net.minecraft.nbt.Tag.TAG_COMPOUND).size() == 1,
                "one disk stored");

        DiskRackBlockEntity reloaded = new DiskRackBlockEntity(helper.absolutePos(POS),
                LogicBlockMod.DISK_RACK.get().defaultBlockState());
        reloaded.loadAdditional(tag, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.disks().size() == DiskRackBlockEntity.MAX_DISKS,
                "all bays come back, got " + reloaded.disks().size());
        helper.assertTrue(!reloaded.disks().get(0).isEmpty(), "and the filled bay is still filled");
        helper.assertTrue(reloaded.disks().get(3).isEmpty(), "the untouched bays stay empty");
        helper.assertTrue(java.util.Objects.equals(SolidStateDiskItem.getId(reloaded.disks().get(0)),
                        SolidStateDiskItem.getId(empty.disks().get(0))),
                "the disk keeps its identity through the save");
        helper.succeed();
    }

    /** The trophies added for the storage and display arc must load and decode their events. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theLaterTrophiesLoadAndCarryTheirEvents(GameTestHelper helper) {
        var advancements = helper.getLevel().getServer().getAdvancements();
        String[][] cases = {
            {"program_plc", StorageEventTrigger.PROGRAM_MACHINE, "logicblock:disk_rack"},
            {"screen_wall", StorageEventTrigger.SCREEN_WALL, "logicblock:controllers"},
            {"first_upload", StorageEventTrigger.UPLOAD_FILE, "logicblock:controllers"},
        };
        for (String[] one : cases) {
            var holder = advancements.get(net.minecraft.resources.ResourceLocation
                    .fromNamespaceAndPath(LogicBlockMod.MODID, one[0]));
            helper.assertTrue(holder != null, one[0] + " must load from its json file");
            if (holder == null) {
                continue;
            }
            var criterion = holder.value().criteria().get("do");
            helper.assertTrue(criterion != null, one[0] + " must expose its criterion, found "
                    + holder.value().criteria().keySet());
            Object instance = criterion == null ? null : criterion.triggerInstance();
            helper.assertTrue(instance instanceof StorageEventTrigger.Instance
                            && one[1].equals(((StorageEventTrigger.Instance) instance).event()),
                    one[0] + " must decode to " + one[1] + ", got " + instance);
            helper.assertTrue(holder.value().parent().isPresent()
                            && one[2].equals(holder.value().parent().get().toString()),
                    one[0] + " must hang off " + one[2] + ", got " + holder.value().parent());
            helper.assertTrue(holder.value().display().isPresent(),
                    one[0] + " must carry the text players see");
        }
        helper.succeed();
    }
}
