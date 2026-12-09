package com.logicblock;

import java.io.IOException;
import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class MemoryGameTests {
    private static final BlockPos POS = new BlockPos(2, 1, 2);

    private static MemoryBankBlockEntity bank(GameTestHelper helper) {
        helper.setBlock(POS, LogicBlockMod.MEMORY_BANK.get());
        return helper.getBlockEntity(POS);
    }

    /** An idle bus still toggles its strobe, otherwise the bank would never see a cycle. */
    private static BigInteger idle(int strobe) {
        return MemoryBankBlockEntity.command(MemoryBankBlockEntity.OPCODE_NOP, 0, true, strobe);
    }

    /**
     * The design's memory word has no room for both a full address and a bit select, so the bit level
     * write is a third cycle instead: value, then mask. Only the masked bits may move.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void maskedWriteChangesOnlyTheSelectedBits(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        int address = 0x140;
        bank.cycle(MemoryBankBlockEntity.command(
                MemoryBankBlockEntity.OPCODE_WRITE, address, true, 0));
        bank.cycle(MemoryBankBlockEntity.dataWord(0xFFFFFFFF));
        try {
            helper.assertTrue(bank.debugReadInt(address) == 0xFFFFFFFF, "the seed write must land");

            BigInteger maskCommand = MemoryBankBlockEntity.maskedWriteCommand(address, true);
            helper.assertTrue(maskCommand.testBit(26), "the command must ask for a mask phase, got "
                    + maskCommand.toString(16));
            bank.cycle(maskCommand);
            helper.assertTrue(bank.awaitingWriteData(), "a masked write also waits for its payload");
            bank.cycle(MemoryBankBlockEntity.dataWord(0x00000000));
            helper.assertTrue(bank.debugReadInt(address) == 0xFFFFFFFF,
                    "the value cycle alone must not commit anything, got "
                            + Integer.toHexString(bank.debugReadInt(address)));
            bank.cycle(MemoryBankBlockEntity.dataWord(0x0000F0F0));
            helper.assertTrue(bank.debugReadInt(address) == 0xFFFF0F0F,
                    "only the masked nibbles should clear, got "
                            + Integer.toHexString(bank.debugReadInt(address)));
            helper.assertTrue(!bank.awaitingWriteData(), "and the transaction must close");

            // The plain path has to be untouched by the new phase.
            bank.cycle(MemoryBankBlockEntity.command(
                    MemoryBankBlockEntity.OPCODE_WRITE, address, true, 0));
            bank.cycle(MemoryBankBlockEntity.dataWord(0x12345678));
            helper.assertTrue(bank.debugReadInt(address) == 0x12345678,
                    "a plain write still replaces the whole word");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void writeTransactionCommitsOnTheNextCycle(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        int address = 0x100;

        bank.cycle(MemoryBankBlockEntity.command(
                MemoryBankBlockEntity.OPCODE_WRITE, address, true, 0));
        helper.assertTrue(bank.awaitingWriteData(), "a write command must pause for its data cycle");

        bank.cycle(MemoryBankBlockEntity.dataWord(0xDEADBEEF));
        helper.assertTrue(!bank.awaitingWriteData(), "the data cycle must complete the transaction");
        try {
            helper.assertTrue(bank.debugReadInt(address) == 0xDEADBEEF,
                    "the word should be stored, got " + Integer.toHexString(bank.debugReadInt(address)));
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void dataPhaseKeepsAllThirtyTwoBits(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        // 0x80000000 would decode as a read command if the data cycle were parsed as control.
        bank.cycle(MemoryBankBlockEntity.command(MemoryBankBlockEntity.OPCODE_WRITE, 0, true, 0));
        bank.cycle(MemoryBankBlockEntity.dataWord(0x80000000));
        try {
            helper.assertTrue(bank.debugReadInt(0) == 0x80000000,
                    "the payload must not be read as a command, got "
                            + Integer.toHexString(bank.debugReadInt(0)));
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void readTransactionReturnsOnTheFourthCycle(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        int address = 0x40;
        try {
            bank.debugWrite(address, 0x00C0FFEE);
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }

        bank.cycle(MemoryBankBlockEntity.command(
                MemoryBankBlockEntity.OPCODE_READ, address, true, 0));
        helper.assertTrue(bank.outputWord().intValue() != 0x00C0FFEE,
                "the read must not answer on the issuing cycle");

        bank.cycle(idle(1));
        bank.cycle(idle(0));
        helper.assertTrue(bank.outputWord().intValue() != 0x00C0FFEE,
                "three cycles of latency are required, data arrived too early");

        bank.cycle(idle(1));
        helper.assertTrue(bank.outputWord().intValue() == 0x00C0FFEE,
                "the fourth cycle must carry the read word, got "
                        + Integer.toHexString(bank.outputWord().intValue()));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void nopAndRefreshHonourTheEnableBit(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        int before = bank.operationsPerformed();

        for (int strobe = 0; strobe < 3; strobe++) {
            bank.cycle(idle(strobe));
        }
        helper.assertTrue(bank.operationsPerformed() == before, "an idle bus must not perform operations");
        helper.assertTrue(bank.outputWord().equals(BigInteger.ZERO), "a NOP leaves the output at zero");

        bank.cycle(MemoryBankBlockEntity.command(
                MemoryBankBlockEntity.OPCODE_REFRESH, 0, true, 1));
        helper.assertTrue(bank.refreshCount() == 1, "refresh should be counted");

        bank.cycle(MemoryBankBlockEntity.command(
                MemoryBankBlockEntity.OPCODE_READ, 0, false, 0));
        helper.assertTrue(bank.outputWord().equals(BigInteger.ZERO),
                "a disabled bank releases its output");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void sectorsSelectSticks(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        bank.installStick(MemoryStickItem.withSize(16 * 1024));

        bank.cycle(MemoryBankBlockEntity.command(
                MemoryBankBlockEntity.OPCODE_WRITE, (1 << 22) | 0x40, true, 0));
        bank.cycle(MemoryBankBlockEntity.dataWord(0xCAFEF00D));
        try {
            int stickZero = MemoryStickItem.getSizeBytes(bank.sticks().get(0));
            helper.assertTrue(bank.debugReadInt(stickZero + 0x40) == 0xCAFEF00D,
                    "the top two address bits should select stick one");
            helper.assertTrue(bank.debugReadInt(0x40) == 0, "stick zero must stay untouched");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void oversizedSticksAndDeadAddressesAreRefused(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        helper.assertTrue(bank.capacityBytes() == 32 * 1024,
                "two default sticks should give 32 KB, got " + bank.capacityBytes());
        helper.assertTrue(!bank.installStick(MemoryStickItem.withSize(8 * 1024 * 1024)),
                "a stick above four megabytes must be refused");

        // Stick 2 is not installed yet, so its addresses must be ignored without throwing.
        bank.cycle(MemoryBankBlockEntity.command(
                MemoryBankBlockEntity.OPCODE_WRITE, 2 << 22, true, 0));
        bank.cycle(MemoryBankBlockEntity.dataWord(0x12345678));
        helper.assertTrue(bank.operationsPerformed() == 0,
                "writes to a missing stick must not count as operations");

        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        helper.assertTrue(bank.capacityBytes() == 64 * 1024, "four sticks should give 64 KB");
        helper.assertTrue(!bank.installStick(MemoryStickItem.withSize(16 * 1024)),
                "a fifth stick must be refused");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void memoryFilesStaySmallUntilUsed(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        try {
            bank.debugWrite(0, 1);
            java.nio.file.Path file = MemoryStore.directory().resolve(bank.storeId() + ".bin");
            helper.assertTrue(java.nio.file.Files.exists(file), "expected " + file);
            long size = java.nio.file.Files.size(file);
            helper.assertTrue(size <= MemoryStore.PAGE_SIZE,
                    "only the touched page should occupy space, file is " + size + " bytes");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theHexWindowShowsStoredBytesAndPages(GameTestHelper helper) {
        MemoryBankBlockEntity bank = bank(helper);
        try {
            bank.debugWrite(0x10, 0x41424344);
            bank.debugWrite(0x110, 0x78563412);
        } catch (IOException e) {
            helper.fail("io problem: " + e);
            return;
        }

        bank.showPage(0);
        helper.assertTrue(bank.viewOffset() == 0, "the first page starts at zero");
        helper.assertTrue((bank.viewBytes()[0x10] & 0xFF) == 0x44,
                "the window carries the stored byte, got " + (bank.viewBytes()[0x10] & 0xFF));
        helper.assertTrue((bank.viewBytes()[0xFF] & 0xFF) == 0, "and stays inside the page");

        bank.showPage(256);
        helper.assertTrue(bank.viewOffset() == 256, "paging moves the base");
        helper.assertTrue((bank.viewBytes()[0x10] & 0xFF) == 0x12,
                "0x110 is sixteen bytes into page two, got " + (bank.viewBytes()[0x10] & 0xFF));

        bank.showPage(1 << 20);
        helper.assertTrue(bank.viewOffset() == bank.capacityBytes() - 256,
                "paging past the image clamps, got " + bank.viewOffset());
        helper.assertTrue(bank.stickAt(0) == 0 && bank.stickAt(bank.capacityBytes()) == -1,
                "the panel must report which stick a byte lives in");
        helper.succeed();
    }
}
