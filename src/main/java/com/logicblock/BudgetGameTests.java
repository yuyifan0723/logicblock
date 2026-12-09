package com.logicblock;

import java.io.IOException;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The design gives an operator two memory numbers: one keeps hot data resident and pushes the rest out to
 * files, the other is meant to stop memory growing forever. These tests make both statements mean
 * something, because a knob that is stored and reported but read by nothing is decoration rather than
 * configuration.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class BudgetGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void coldPagesAreReadWithoutBeingHeld(GameTestHelper helper) {
        int previousHeap = StorageSettings.maxHeapMemoryMb();
        StorageSettings.setMaxHeapMemoryMb(1);
        MemoryBudget.reset();
        UUID id = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(id, 64 * 1024)) {
            helper.assertTrue(MemoryBudget.claimResident(MemoryBudget.heapBytes()),
                    "the resident budget should be spendable in full");
            for (int page = 0; page < 40; page++) {
                store.readByte(page * MemoryStore.PAGE_SIZE + 4);
            }
            helper.assertTrue(store.pagesSpilled() > 30,
                    "with no room left, reads must spill rather than pile up, spilled "
                            + store.pagesSpilled());
            helper.assertTrue(MemoryBudget.residentBytes() == MemoryBudget.heapBytes(),
                    "and the accounting must sit exactly at the cap, got "
                            + MemoryBudget.residentBytes());
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            MemoryStore.delete(id);
            MemoryBudget.reset();
            StorageSettings.setMaxHeapMemoryMb(previousHeap);
        }
        helper.succeed();
    }

    /** The dangerous case: a page written while the heap is full must never be dropped. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void writesAreNeverDroppedForWantOfRoom(GameTestHelper helper) {
        int previousHeap = StorageSettings.maxHeapMemoryMb();
        StorageSettings.setMaxHeapMemoryMb(1);
        MemoryBudget.reset();
        UUID id = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(id, 64 * 1024)) {
            MemoryBudget.claimResident(MemoryBudget.heapBytes());
            for (int page = 0; page < 32; page++) {
                store.writeByte(page * MemoryStore.PAGE_SIZE, 0x5A);
            }
            store.flush();
            helper.assertTrue(store.pagesResident() <= 64,
                    "the cache still has a ceiling, got " + store.pagesResident());
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }
        try (MemoryStore reopened = MemoryStore.open(id, 64 * 1024)) {
            int missing = 0;
            for (int page = 0; page < 32; page++) {
                if (reopened.readByte(page * MemoryStore.PAGE_SIZE) != 0x5A) {
                    missing++;
                }
            }
            helper.assertTrue(missing == 0, "all thirty two writes must survive, lost " + missing);
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            MemoryStore.delete(id);
            MemoryBudget.reset();
            StorageSettings.setMaxHeapMemoryMb(previousHeap);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theDiskBudgetStopsFurtherMemory(GameTestHelper helper) {
        int previousVirtual = StorageSettings.maxVirtualMemoryMb();
        int previousHeap = StorageSettings.maxHeapMemoryMb();
        StorageSettings.setMaxVirtualMemoryMb(1);
        StorageSettings.setMaxHeapMemoryMb(64);
        MemoryBudget.reset();
        UUID first = UUID.randomUUID();
        helper.assertTrue(MemoryBudget.allowsImage(first, 512 * 1024),
                "an empty server can take an image inside its cap");
        helper.assertTrue(!MemoryBudget.allowsImage(first, 2 * 1024 * 1024),
                "but not one larger than the whole budget");
        MemoryBudget.noteImage(first, 1024 * 1024);
        helper.assertTrue(!MemoryBudget.allowsImage(UUID.randomUUID(), 1),
                "once the disk budget is spent nothing more fits, summary " + MemoryBudget.summary());
        helper.assertTrue(MemoryBudget.summary().contains("1 images"),
                "and the summary counts what is there, got " + MemoryBudget.summary());
        MemoryBudget.forgetImage(first);
        helper.assertTrue(MemoryBudget.images() == 0, "forgetting frees it again");
        StorageSettings.setMaxVirtualMemoryMb(previousVirtual);
        StorageSettings.setMaxHeapMemoryMb(previousHeap);
        helper.succeed();
    }

    /** A bank has to honour the same cap, since installing sticks is where memory actually grows. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aBankCannotOutgrowTheVirtualBudget(GameTestHelper helper) {
        int previousVirtual = StorageSettings.maxVirtualMemoryMb();
        StorageSettings.setMaxVirtualMemoryMb(1);
        MemoryBudget.reset();
        helper.setBlock(HERE, LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(HERE);
        MemoryBudget.noteImage(bank.storeId(), bank.capacityBytes());
        helper.assertTrue(bank.installStick(MemoryStickItem.withSize(16 * 1024))
                        || bank.sticks().size() >= MemoryBankBlockEntity.MAX_STICKS,
                "a small stick still fits, capacity " + bank.capacityBytes());
        MemoryBudget.noteImage(bank.storeId(), 1024 * 1024);
        helper.assertTrue(!bank.installStick(MemoryStickItem.withSize(1024 * 1024)),
                "and a stick that would not fit is refused");
        MemoryBudget.reset();
        StorageSettings.setMaxVirtualMemoryMb(previousVirtual);
        MemoryStore.delete(bank.storeId());
        helper.succeed();
    }
}
