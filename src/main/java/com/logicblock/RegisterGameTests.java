package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Protocol tests for the 64-bit duplex register bus. The register is built without a level so a
 * frame is exactly one tick: the fixed latencies the processor model relies on can then be
 * counted instead of guessed at.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class RegisterGameTests {
    private static final BigInteger NONE = BigInteger.ZERO;
    private static final long SLOT_VALUE = 0x1122334455667788L;
    private static final long PATTERN = 0x5A5A5A5A5A5A5A5AL;

    /** A register with no level: nothing ticks it except the frames handed to it here. */
    private static ShiftRegisterBlockEntity register() {
        return new ShiftRegisterBlockEntity(new BlockPos(2, 1, 2),
                LogicBlockMod.SHIFT_REGISTER.get().defaultBlockState());
    }

    private static long status(BigInteger word) {
        return word.longValue() >>> 60;
    }

    private static long data(BigInteger word) {
        return word.longValue() & 0xFFFFFFFFFFFFL;
    }

    /** Advances the register with NOP frames up to and including {@code tick}. */
    private static void runTo(ShiftRegisterBlockEntity register, int tick) {
        while (register.currentTick() < tick) {
            register.beat(ShiftRegisterBlockEntity.frame(
                    ShiftRegisterBlockEntity.OP_NOP, 0, 0, 0), NONE);
        }
    }

    private static void frame(ShiftRegisterBlockEntity register, int tick, int op, int slot,
            int address, int flags) {
        runTo(register, tick - 1);
        register.beat(ShiftRegisterBlockEntity.frame(op, slot, address, flags), NONE);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void writeFrameCommitsOnTheFollowingTick(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register();

        frame(register, 1, ShiftRegisterBlockEntity.OP_WRITE, 3, 0, 0);
        helper.assertTrue(status(register.outputWord()) == 0, "a write command is not answered at once");

        runTo(register, 1);
        register.beat(BigInteger.valueOf(SLOT_VALUE), NONE);
        helper.assertTrue(register.slotValueOf(3) == SLOT_VALUE,
                "the data frame should land in the slot, got " + Long.toHexString(register.slotValueOf(3)));
        helper.assertTrue(register.slotDirty(3), "a written slot stays dirty until the DMA stores it");

        runTo(register, 3);
        helper.assertTrue(status(register.outputWord()) == ShiftRegisterBlockEntity.ST_OK,
                "the acknowledge should follow the data frame by one tick, got status "
                        + status(register.outputWord()));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void readFrameAnswersExactlyTwoTicksLater(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register();
        frame(register, 1, ShiftRegisterBlockEntity.OP_WRITE, 5, 0, 0);
        runTo(register, 1);
        register.beat(BigInteger.valueOf(SLOT_VALUE), NONE);
        runTo(register, 4);

        frame(register, 5, ShiftRegisterBlockEntity.OP_READ, 5, 0, ShiftRegisterBlockEntity.FLAG_WIDE);
        runTo(register, 6);
        helper.assertTrue(register.outputWord().equals(BigInteger.ZERO),
                "the read must not answer one tick early, got " + Long.toHexString(register.outputWord().longValue()));

        runTo(register, 7);
        helper.assertTrue(register.outputWord().longValue() == SLOT_VALUE,
                "two ticks after the command the line must carry the word, got "
                        + Long.toHexString(register.outputWord().longValue()));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void twoCommandsPipelineOnOneTickWidth(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register();
        frame(register, 1, ShiftRegisterBlockEntity.OP_WRITE, 1, 0, 0);
        runTo(register, 1);
        register.beat(BigInteger.valueOf(PATTERN), NONE);
        runTo(register, 6);

        // Full duplex: the second read is issued on the tick the first read is still travelling.
        frame(register, 7, ShiftRegisterBlockEntity.OP_READ, 1, 0, ShiftRegisterBlockEntity.FLAG_WIDE);
        frame(register, 8, ShiftRegisterBlockEntity.OP_READ, 1, 0, 0);
        runTo(register, 9);
        helper.assertTrue(register.outputWord().longValue() == PATTERN,
                "the wide read should land on its tick, got "
                        + Long.toHexString(register.outputWord().longValue()));

        runTo(register, 10);
        helper.assertTrue(status(register.outputWord()) == ShiftRegisterBlockEntity.ST_OK,
                "the structured response of the second read should follow, got status "
                        + status(register.outputWord()));
        helper.assertTrue(data(register.outputWord()) == (PATTERN & 0xFFFFFFFFFFFFL),
                "a narrow frame carries the low 48 bits, got " + Long.toHexString(data(register.outputWord())));
        helper.succeed();
    }

    /**
     * The design asks the register for 128 bits up and 128 bits down, and says one clock cycle carries a
     * frame on each edge. This is what that looks like on the wire: two sixty four bit frames per cycle of
     * the two tick clock, a command frame and the bare data frame going in, two wide answers coming out.
     * Without this leg the claim is only a pair of constants.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void oneClockCycleCarriesOneHundredTwentyEightBits(GameTestHelper helper) {
        helper.assertTrue(2 * ShiftRegisterBlockEntity.BUS_BITS == 128,
                "a cycle has to be wide enough for the documented hundred twenty eight bits, got "
                        + ShiftRegisterBlockEntity.BUS_BITS);
        ShiftRegisterBlockEntity register = register();
        long low = 0x0123456789ABCDEFL;
        long high = 0xFEDCBA9876543210L;

        register.beat(ShiftRegisterBlockEntity.frame(ShiftRegisterBlockEntity.OP_WRITE, 3, 0, 0), NONE);
        register.beat(BigInteger.valueOf(low), NONE);
        register.beat(ShiftRegisterBlockEntity.frame(ShiftRegisterBlockEntity.OP_WRITE, 4, 0, 0), NONE);
        register.beat(BigInteger.valueOf(high), NONE);
        helper.assertTrue(register.currentTick() == 4,
                "four edges is two cycles of a two tick clock, got " + register.currentTick());
        helper.assertTrue(register.slotValueOf(3) == low && register.slotValueOf(4) == high,
                "the uplink moved 128 bits, got " + Long.toHexString(register.slotValueOf(3)) + " and "
                        + Long.toHexString(register.slotValueOf(4)));

        register.beat(ShiftRegisterBlockEntity.frame(ShiftRegisterBlockEntity.OP_READ, 3, 0,
                ShiftRegisterBlockEntity.FLAG_WIDE), NONE);
        runTo(register, register.currentTick() + ShiftRegisterBlockEntity.READ_TICKS);
        long first = register.outputWord().longValue();
        register.beat(ShiftRegisterBlockEntity.frame(ShiftRegisterBlockEntity.OP_READ, 4, 0,
                ShiftRegisterBlockEntity.FLAG_WIDE), NONE);
        runTo(register, register.currentTick() + ShiftRegisterBlockEntity.READ_TICKS);
        long second = register.outputWord().longValue();
        helper.assertTrue(first == low && second == high,
                "the downlink answers with the same 128 bits, got " + Long.toHexString(first) + " and "
                        + Long.toHexString(second));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void shiftRunsInsideTheRegister(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register();
        frame(register, 1, ShiftRegisterBlockEntity.OP_WRITE, 2, 0, 0);
        runTo(register, 1);
        register.beat(BigInteger.valueOf(0xF00DL), NONE);
        runTo(register, 4);

        frame(register, 5, ShiftRegisterBlockEntity.OP_SHIFT, 2, 4, ShiftRegisterBlockEntity.FLAG_WIDE);
        helper.assertTrue(register.slotValueOf(2) == 0xF00DL << 4,
                "a logical left shift by four, got " + Long.toHexString(register.slotValueOf(2)));

        int rotateRight = ShiftRegisterBlockEntity.FLAG_RIGHT | (2 << 2);
        frame(register, 6, ShiftRegisterBlockEntity.OP_SHIFT, 2, 64, rotateRight);
        helper.assertTrue(register.slotValueOf(2) == (0xF00DL << 4),
                "rotating by the full width returns the word, got " + Long.toHexString(register.slotValueOf(2)));

        frame(register, 7, ShiftRegisterBlockEntity.OP_SHIFT, 2, 8, ShiftRegisterBlockEntity.FLAG_RIGHT);
        helper.assertTrue(register.slotValueOf(2) == ((0xF00DL << 4) >>> 8),
                "the logical right shift drops the low bits, got " + Long.toHexString(register.slotValueOf(2)));

        // Arithmetic right of a negative word keeps the sign.
        frame(register, 8, ShiftRegisterBlockEntity.OP_WRITE, 6, 0, 0);
        runTo(register, 8);
        register.beat(BigInteger.valueOf(-1L << 12), NONE);
        int arithmetic = ShiftRegisterBlockEntity.FLAG_RIGHT | (1 << 2);
        frame(register, 10, ShiftRegisterBlockEntity.OP_SHIFT, 6, 4, arithmetic);
        helper.assertTrue(register.slotValueOf(6) == ((-1L << 12) >> 4),
                "an arithmetic shift must keep the sign, got " + Long.toHexString(register.slotValueOf(6)));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void serialModeShiftsOneBitPerTick(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register();
        frame(register, 1, ShiftRegisterBlockEntity.OP_WRITE, 7, 0, 0);
        runTo(register, 1);
        register.beat(BigInteger.valueOf(0b10L), NONE);
        runTo(register, 4);

        int serial = ShiftRegisterBlockEntity.FLAG_SERIAL | ShiftRegisterBlockEntity.FLAG_RIGHT;
        frame(register, 5, ShiftRegisterBlockEntity.OP_SHIFT, 7, 1, serial);
        helper.assertTrue((register.slotValueOf(7) & 0xFFL) == 0b1L,
                "starting serial mode should already move one bit, got " + Long.toHexString(register.slotValueOf(7)));

        runTo(register, 6);
        helper.assertTrue((register.slotValueOf(7) & 0xFFL) == 0b0L, "one more bit per tick");

        runTo(register, 8);
        helper.assertTrue(register.outputWord().longValue() == register.slotValueOf(7),
                "an idle serial stream drives the slot onto the downlink");

        frame(register, 9, ShiftRegisterBlockEntity.OP_SHIFT, 7, 0, serial);
        long stopped = register.slotValueOf(7);
        runTo(register, 12);
        helper.assertTrue(register.slotValueOf(7) == stopped, "an immediate stop must end the stream");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void loadPipelinesTwoWordsPerSlot(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register();

        // The main memory holds two words for this slot: low at 0x40, high at 0x44.
        register.beat(ShiftRegisterBlockEntity.frame(
                ShiftRegisterBlockEntity.OP_LOAD, 9, 0x40, 0), NONE);
        helper.assertTrue(register.dmaQueueDepth() == 2,
                "a sixty four bit slot costs two transactions, got " + register.dmaQueueDepth());
        helper.assertTrue(register.slotBusy(9), "a load marks its slot busy");

        runTo(register, 4);
        BigInteger first = register.busCommand();
        helper.assertTrue(first != null
                        && (first.shiftRight(30).intValue() & 3) == MemoryBankBlockEntity.OPCODE_READ
                        && first.and(BigInteger.valueOf(0xFFFFFFL)).intValue() == 0x40,
                "the line must carry the low half request, got " + first);
        helper.assertTrue(register.dmaInFlightDepth() == 1, "one transaction is in flight");

        // Play the bank: answer whatever the line is currently asking for, and keep answering until the
        // slot clears. The register runs its own beat grid, so pinning the schedule here would only test
        // a guess; the pairing property that matters is that a second request never leaves while the first
        // is unanswered.
        BigInteger presenting = BigInteger.ZERO;
        boolean sawSecondRequest = false;
        for (int step = 0; step < 400 && register.slotBusy(9); step++) {
            BigInteger command = register.busCommand();
            int asked = command == null ? -1 : command.and(BigInteger.valueOf(0xFFFFFFL)).intValue();
            if (asked == 0x40) {
                presenting = BigInteger.valueOf(0x11223344L);
            } else if (asked == 0x44) {
                sawSecondRequest = true;
                presenting = BigInteger.valueOf(0x55667788L);
            }
            register.beat(ShiftRegisterBlockEntity.frame(
                    ShiftRegisterBlockEntity.OP_NOP, 0, 0, 0), presenting);
        }

        helper.assertTrue(sawSecondRequest, "the high half must have been requested in turn");
        helper.assertTrue(!register.slotBusy(9), "and the slot clears once both words land");
        helper.assertTrue(register.slotValid(9), "assembled as valid");
        helper.assertTrue(register.slotValueOf(9) == 0x5566778811223344L,
                "the words assemble little endian, got " + Long.toHexString(register.slotValueOf(9)));
        helper.assertTrue(register.dmaQueueDepth() == 0 && register.dmaInFlightDepth() == 0,
                "the queue drains");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void storeAlternatesCommandAndDataWords(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register();
        long value = 0xDEADBEEFCAFEBABEL;
        frame(register, 1, ShiftRegisterBlockEntity.OP_WRITE, 4, 0, 0);
        runTo(register, 1);
        register.beat(BigInteger.valueOf(value), NONE);
        runTo(register, 6);

        frame(register, 7, ShiftRegisterBlockEntity.OP_STORE, 4, 0x80, 0);
        helper.assertTrue(register.slotDirty(4), "a store marks the slot for writeback");

        runTo(register, 7);
        register.beat(ShiftRegisterBlockEntity.frame(
                ShiftRegisterBlockEntity.OP_NOP, 0, 0, 0), NONE);
        BigInteger command = register.busCommand();
        helper.assertTrue(command != null && (command.shiftRight(30).intValue() & 3) == MemoryBankBlockEntity.OPCODE_WRITE,
                "the DMA opens a write with a command word, got " + command);
        helper.assertTrue(command != null && command.and(BigInteger.valueOf(0xFFFFFFL)).intValue() == 0x80,
                "the command carries the byte address, got " + command);

        runTo(register, 11);
        register.beat(ShiftRegisterBlockEntity.frame(
                ShiftRegisterBlockEntity.OP_NOP, 0, 0, 0), NONE);
        BigInteger dataWord = register.busCommand();
        helper.assertTrue(dataWord != null && dataWord.longValue() == (value & 0xFFFFFFFFL),
                "the next beat must be the bare data word, got " + Long.toHexString(
                        dataWord == null ? -1 : dataWord.longValue()));
        helper.assertTrue(!register.slotDirty(4), "the slot is clean once its words are on the bus");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void badSlotsAndUnknownOpcodesAreRefused(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register();
        register.resize(64 * 8);
        helper.assertTrue(register.capacityBytes() == 64, "eight slots of eight bytes, got " + register.capacityBytes());

        frame(register, 1, ShiftRegisterBlockEntity.OP_READ, 20, 0, 0);
        runTo(register, 2);
        helper.assertTrue(status(register.outputWord()) == ShiftRegisterBlockEntity.ST_BAD,
                "slot 20 is past the resized cache, got status " + status(register.outputWord()));

        frame(register, 3, 9, 0, 0, 0);
        runTo(register, 4);
        helper.assertTrue(status(register.outputWord()) == ShiftRegisterBlockEntity.ST_BAD,
                "an undefined opcode must answer BAD, got status " + status(register.outputWord()));

        frame(register, 5, ShiftRegisterBlockEntity.OP_STATUS, 0, 0, 0);
        runTo(register, 6);
        helper.assertTrue(status(register.outputWord()) == ShiftRegisterBlockEntity.ST_OK,
                "the status frame should always answer, got status " + status(register.outputWord()));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theDownlinkCarriesSixtyFourBits(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register();
        frame(register, 1, ShiftRegisterBlockEntity.OP_WRITE, 0, 0, 0);
        runTo(register, 1);
        register.beat(BigInteger.valueOf(PATTERN), NONE);
        runTo(register, 4);
        frame(register, 5, ShiftRegisterBlockEntity.OP_READ, 0, 0, ShiftRegisterBlockEntity.FLAG_WIDE);
        runTo(register, 7);

        BigInteger wide = register.emittedValueForFace(
                Direction.EAST.ordinal(), ShiftRegisterBlockEntity.BUS_BITS);
        helper.assertTrue(wide != null && wide.longValue() == PATTERN,
                "a cable on the downlink must see the whole slot, got " + wide);
        BigInteger narrow = register.emittedValueForFace(Direction.EAST.ordinal(), 32);
        helper.assertTrue(narrow != null && narrow.longValue() == (PATTERN & 0xFFFFFFFFL),
                "a 32-bit cable sees the low half, got " + narrow);
        helper.assertTrue(register.emittedValueForFace(Direction.WEST.ordinal(), 64) == null,
                "only the downlink and the bus out face emit");
        helper.succeed();
    }

    /**
     * Everything above drives the register with a made up answer, which proves the protocol but not the
     * wiring. This one puts a real memory bank on the other end of the thirty two line bus and lets the
     * world do the talking: store must reach the bank's file, and load must come back from it.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 600)
    public static void aRealBankFeedsARealRegister(GameTestHelper helper) {
        BlockPos bankPos = new BlockPos(2, 1, 3);
        helper.setBlock(bankPos, LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(bankPos);
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        BlockPos here = bankPos.north();
        helper.setBlock(here, LogicBlockMod.SHIFT_REGISTER.get());
        ShiftRegisterBlockEntity register = helper.getBlockEntity(here);

        // One shared pair of thirty two lines: the register speaks south, the bank listens and answers
        // north, so neither machine needs a cable between them.
        while (register.busOutFace() != Direction.SOUTH) {
            register.cycleBusOutFace();
        }
        while (register.busInFace() != Direction.SOUTH) {
            register.cycleBusInFace();
        }
        while (Direction.values()[bank.getInputFace()] != Direction.NORTH) {
            bank.cycleInputFace();
        }
        while (Direction.values()[bank.getOutputFace()] != Direction.NORTH) {
            bank.cycleOutputFace();
        }

        long stored = 0xFACEFEEDL;
        int storeAddress = 0x300;
        register.beat(ShiftRegisterBlockEntity.frame(
                ShiftRegisterBlockEntity.OP_WRITE, 5, 0, 0), NONE);
        register.beat(BigInteger.valueOf(stored), NONE);
        register.beat(ShiftRegisterBlockEntity.frame(
                ShiftRegisterBlockEntity.OP_STORE, 5, storeAddress, 0), NONE);

        helper.startSequence()
                .thenExecuteAfter(40, () -> {
                    try {
                        // The bus word is unsigned, so read it back as one: a bare int comparison would
                        // sign extend anything above two gigabytes and call a correct write wrong.
                        long written = bank.debugReadInt(storeAddress) & 0xFFFFFFFFL;
                        helper.assertTrue(written == stored,
                                "the DMA must have written through to the bank's file, got "
                                        + Long.toHexString(written));
                    } catch (java.io.IOException e) {
                        helper.fail("io problem: " + e);
                    }
                })
                .thenExecute(() -> {
                    register.beat(ShiftRegisterBlockEntity.frame(
                            ShiftRegisterBlockEntity.OP_WRITE, 6, 0, 0), NONE);
                    register.beat(BigInteger.ZERO, NONE);
                    register.beat(ShiftRegisterBlockEntity.frame(
                            ShiftRegisterBlockEntity.OP_LOAD, 6, storeAddress, 0), NONE);
                })
                .thenExecuteAfter(60, () -> {
                    helper.assertTrue(register.dmaQueueDepth() + register.dmaInFlightDepth() == 0,
                            "the queue must drain against a live bank, still "
                                    + register.dmaQueueDepth() + "+" + register.dmaInFlightDepth());
                    helper.assertTrue(register.slotValueOf(6) == stored,
                            "and the value must come back up the bus into the low half, got "
                                    + Long.toHexString(register.slotValueOf(6)));
                    MemoryStore.delete(bank.storeId());
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void configuredFacesTalkWithoutACable(GameTestHelper helper) {
        BlockPos here = new BlockPos(2, 1, 2);
        helper.setBlock(here, LogicBlockMod.SHIFT_REGISTER.get());
        ShiftRegisterBlockEntity register = helper.getBlockEntity(here);
        helper.setBlock(here.east(), LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(here.east());

        // The bank listens on its west face, the register answers on its east face: no cable.
        register.beat(ShiftRegisterBlockEntity.frame(
                ShiftRegisterBlockEntity.OP_WRITE, 0, 0, 0), NONE);
        register.beat(BigInteger.valueOf(0x0000000013579BDFL), NONE);
        runTo(register, 3);

        // The level itself wants absolute coordinates, unlike the helper's relative ones.
        BlockPos bankPos = helper.absolutePos(here.east());
        BigInteger seen = CableNetwork.machineValueAt(helper.getLevel(), bankPos, Direction.WEST, 32);
        helper.assertTrue(seen != null, "the register must drive the face it was given");
        helper.assertTrue(bank.getFaceStrength(Direction.EAST.ordinal()) == 0,
                "a bank with nothing to say keeps its output quiet");

        BigInteger full = register.emittedValueForFace(Direction.EAST.ordinal(), 64);
        helper.assertTrue(full != null && full.longValue() != 0L,
                "the acknowledgement should be visible on the face, got " + full);
        helper.succeed();
    }
}
