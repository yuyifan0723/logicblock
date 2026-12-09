package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class MemoryGameTests {
    private static final int ENABLE = 1 << 30;
    private static final int WRITE = 1 << 31;
    private static final int DATA = 1 << 29;
    private static final int MEM_CLOCK = 1 << 1;

    private static MemoryBankBlockEntity bank(GameTestHelper helper) {
        helper.setBlock(new BlockPos(2, 1, 2), LogicBlockMod.MEMORY_BANK.get());
        return helper.getBlockEntity(new BlockPos(2, 1, 2));
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void bankWritesAndReadsAControlledBit(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        int before = bank.operationsPerformed();

        bank.operate(BigInteger.valueOf((long) (ENABLE | WRITE | DATA | MEM_CLOCK) & 0xFFFFFFFFL));
        bank.operate(BigInteger.valueOf((long) (ENABLE | MEM_CLOCK) & 0xFFFFFFFFL));

        helper.assertTrue(bank.lastAddress() == 0, "the zero word should address byte 0, got " + bank.lastAddress());
        helper.assertTrue(bank.outputWord().intValue() == 1,
                "bit 0 should have been set, output word " + bank.outputWord());
        helper.assertTrue(bank.operationsPerformed() == before + 2,
                "both operations must be counted, got " + bank.operationsPerformed());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void bankCapacityFollowsInstalledSticks(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        helper.assertTrue(bank.capacityBytes() == 32 * 1024,
                "two default sticks should give 32 KB, got " + bank.capacityBytes());

        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        helper.assertTrue(bank.capacityBytes() == 64 * 1024,
                "four sticks should give 64 KB, got " + bank.capacityBytes());

        ItemStack extra = MemoryStickItem.withSize(16 * 1024);
        helper.assertTrue(!bank.installStick(extra), "a fifth stick must be refused");

        ItemStack ejected = bank.ejectStick();
        helper.assertTrue(!ejected.isEmpty(), "ejecting should return a stick");
        helper.assertTrue(bank.capacityBytes() == 48 * 1024,
                "after ejecting one stick the bank should hold 48 KB, got " + bank.capacityBytes());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void bankContentsLiveInASparseFile(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        try {
            bank.debugWrite(4096, 0x11223344);
            helper.assertTrue(bank.debugReadInt(4096) == 0x11223344, "the file store should read the word back");
            java.nio.file.Path file = MemoryStore.directory().resolve(bank.storeId() + ".bin");
            helper.assertTrue(java.nio.file.Files.exists(file), "expected a memory file at " + file);
            long size = java.nio.file.Files.size(file);
            helper.assertTrue(size < bank.capacityBytes(),
                    "unused pages must not occupy space, file is " + size
                            + " bytes for a " + bank.capacityBytes() + " byte bank");
            helper.assertTrue(size >= 4096, "the written page must be present, file is " + size + " bytes");
        } catch (java.io.IOException e) {
            helper.fail("io problem: " + e);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void bankThrottlesToFiveOperationsPerSecond(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        int before = bank.operationsPerformed();
        BigInteger word = BigInteger.valueOf((long) (ENABLE | MEM_CLOCK) & 0xFFFFFFFFL);
        for (int i = 0; i < 6; i++) {
            bank.tryOperate(word);
        }
        helper.assertTrue(bank.operationsPerformed() == before + 1,
                "six immediate requests must collapse into one, got " + (bank.operationsPerformed() - before));
        helper.succeed();
    }
}
