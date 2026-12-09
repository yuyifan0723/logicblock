package com.logicblock;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** What the microscope reads and warns about, tested without a client. */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class DiagnosticGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    /** The server has no language map, so the translation key is read off the component. */
    private static String key(Component line) {
        if (line instanceof net.minecraft.network.chat.MutableComponent mutable
                && mutable.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents contents) {
            return contents.getKey();
        }
        return line.getString();
    }

    private static boolean has(List<Component> lines, String wanted) {
        for (Component line : lines) {
            if (key(line).equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void reachFollowsLaneStrengthNotCableWidth(GameTestHelper helper) {
        helper.assertTrue(DiagnosticView.reachBlocks(CableType.LOSSY_4, 2) == 30,
                "a four bit bus dies after thirty blocks");
        helper.assertTrue(DiagnosticView.reachBlocks(CableType.LOSSY_32, 2) == 30,
                "a thirty two bit bus dies at the same distance, got "
                        + DiagnosticView.reachBlocks(CableType.LOSSY_32, 2));
        helper.assertTrue(DiagnosticView.reachBlocks(CableType.LOSSLESS_8, 2) == Integer.MAX_VALUE,
                "a lossless cable has no reach limit");
        helper.assertTrue(DiagnosticView.reachBlocks(CableType.LOSSY_8, 4) == 60,
                "slowing the loss doubles the reach");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void narrowSignalsAreNotAWarningButWideOnesAre(GameTestHelper helper) {
        // Eight bits on a thirty two bit cable is perfectly legal.
        List<Component> fine = DiagnosticView.cableWarnings(CableType.LOSSY_32, 8, 1, 2);
        helper.assertTrue(!has(fine, "gui.logicblock.diag.truncated"),
                "a narrower signal on a wider cable must not warn, got " + fine);

        List<Component> clipped = DiagnosticView.cableWarnings(CableType.LOSSY_4, 8, 1, 2);
        helper.assertTrue(has(clipped, "gui.logicblock.diag.truncated"),
                "a wider signal than the cable must warn, got " + clipped);

        List<Component> dead = DiagnosticView.cableWarnings(CableType.LOSSY_8, 8, 30, 2);
        helper.assertTrue(has(dead, "gui.logicblock.diag.dead_run"),
                "a run that has eaten the lane must warn, got " + dead);

        List<Component> fading = DiagnosticView.cableWarnings(CableType.LOSSY_8, 8, 10, 2);
        helper.assertTrue(has(fading, "gui.logicblock.diag.losing_levels")
                        && !has(fading, "gui.logicblock.diag.dead_run"),
                "mid run should report levels lost, not death, got " + fading);

        helper.assertTrue(DiagnosticView.cableWarnings(CableType.LOSSLESS_4, 1, 30, 2).isEmpty(),
                "a lossless run never warns about distance");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aCircuitReadsOutItsIdentityAndFaces(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity chip = helper.getBlockEntity(HERE);
        CircuitDef def = CircuitDef.blank("Counter");
        def.addNode("INPUT", "A", 0, 0, 3, 4);
        chip.setCircuit(def);
        chip.setFaceColor(net.minecraft.core.Direction.UP.ordinal(), 3);

        List<Component> lines = DiagnosticView.inspect(chip);
        helper.assertTrue(!lines.isEmpty(), "a circuit must read out");
        helper.assertTrue(key(lines.get(0)).equals("gui.logicblock.diag.circuit"),
                "the first line is the design summary, got " + key(lines.get(0)));
        helper.assertTrue(has(lines, "gui.logicblock.diag.face"), "painted faces are listed");
        helper.assertTrue(DiagnosticView.isReadable(chip), "a circuit is worth wearing it for");
        helper.assertTrue(DiagnosticView.shortIdentity("0123456789abcdef").equals("01234567"),
                "the identity is shortened for the hud");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aRackReportsItsBadPages(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(HERE);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.QLC, 4 * DiskStore.PAGE_SIZE);
        rack.insertDisk(disk);

        List<Component> clean = DiagnosticView.inspect(rack);
        helper.assertTrue(has(clean, "gui.logicblock.diag.rack"), "the bay count is shown");
        helper.assertTrue(!has(clean, "gui.logicblock.diag.bad_pages"),
                "a healthy disk reports no damage, got " + clean);

        for (int page = 0; page < SolidStateDiskItem.diskPages(rack.disks().get(0)); page++) {
            SolidStateDiskItem.debugSetDamage(rack.disks().get(0), page, DiskWear.MAX_PAGE_DAMAGE);
        }
        List<Component> damaged = DiagnosticView.inspect(rack);
        helper.assertTrue(has(damaged, "gui.logicblock.diag.bad_pages"),
                "worn pages must be surfaced, got " + damaged);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aRegisterReportsItsQueueAndClock(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.SHIFT_REGISTER.get());
        ShiftRegisterBlockEntity register = helper.getBlockEntity(HERE);
        register.beat(ShiftRegisterBlockEntity.frame(
                ShiftRegisterBlockEntity.OP_LOAD, 3, 0x80, 0), java.math.BigInteger.ZERO);
        register.clock().setDivider(8);

        List<Component> lines = DiagnosticView.inspect(register);
        helper.assertTrue(has(lines, "gui.logicblock.diag.register"), "the queue is shown");
        helper.assertTrue(has(lines, "gui.logicblock.diag.dma_busy"),
                "a queued load must be reported as busy, got " + lines);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void unwornMicroscopeShowsNothing(GameTestHelper helper) {
        PlayerProbe probe = new PlayerProbe();
        helper.assertTrue(!probe.wearingNothing(), "the holder check must be exercised");
        ItemStack stack = new ItemStack(LogicBlockMod.MICROSCOPE.get());
        helper.assertTrue(stack.getItem() instanceof MicroscopeItem, "the item registers");
        helper.assertTrue(!DiagnosticView.isReadable(null), "an absent block is not readable");
        helper.setBlock(HERE, net.minecraft.world.level.block.Blocks.STONE);
        helper.assertTrue(!DiagnosticView.isReadable(helper.getLevel().getBlockEntity(HERE)),
                "a plain stone block has nothing to read");
        helper.succeed();
    }

    /**
     * The warnings are only worth having if they come from what is actually driving the cable, so this
     * runs the resolver against a live thirty two bit source and reads the report back.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theCableReportsWhatFeedsIt(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(HERE);
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        // A bank points east by default, and the cable goes east of it, so no face to move.
        bank.cycle(MemoryBankBlockEntity.command(MemoryBankBlockEntity.OPCODE_WRITE, 0x40, true, 0));
        bank.cycle(MemoryBankBlockEntity.dataWord(0xDEADBEEF));
        bank.cycle(MemoryBankBlockEntity.command(MemoryBankBlockEntity.OPCODE_READ, 0x40, true, 0));
        for (int idle = 0; idle < MemoryBankBlockEntity.READ_LATENCY_CYCLES; idle++) {
            bank.cycle(MemoryBankBlockEntity.command(MemoryBankBlockEntity.OPCODE_NOP, 0, true, 0));
        }
        helper.assertTrue(bank.outputWord().intValue() == 0xDEADBEEF,
                "the bank must be holding a wide word, got " + bank.outputWord());

        helper.setBlock(HERE.east(), LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity fourBit = helper.getBlockEntity(HERE.east());
        fourBit.setType(CableType.LOSSY_4);
        var server = (net.minecraft.server.level.ServerLevel) helper.getLevel();
        // The world knows the cable only by its real position; the helper's are relative to the test.
        BlockPos cable = fourBit.getBlockPos();
        helper.assertTrue(CableNetwork.sourceWidthAt(server, cable, net.minecraft.core.Direction.WEST) == 32,
                "the probe must see thirty two bits through a four bit cable, got "
                        + CableNetwork.sourceWidthAt(server, cable, net.minecraft.core.Direction.WEST));
        CableNetwork.resolve(server, fourBit);
        helper.assertTrue(fourBit.sourceBits() == 32, "and the resolver records it, got "
                + fourBit.sourceBits());
        helper.assertTrue(fourBit.hopsFromSource() == 0, "the first cable is zero hops away, got "
                + fourBit.hopsFromSource());
        helper.assertTrue(has(DiagnosticView.inspect(fourBit), "gui.logicblock.diag.truncated"),
                "so the microscope warns about the width");

        // The same source into a cable wide enough for it must stay quiet, or the warning is noise.
        helper.setBlock(HERE.above(), LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity wide = helper.getBlockEntity(HERE.above());
        wide.setType(CableType.LOSSY_32);
        while (bank.getOutputFace() != net.minecraft.core.Direction.UP.ordinal()) {
            bank.cycleOutputFace();
        }
        CableNetwork.resolve(server, wide);
        helper.assertTrue(wide.sourceBits() == 32, "the wide cable sees the same word, got "
                + wide.sourceBits());
        helper.assertTrue(!has(DiagnosticView.inspect(wide), "gui.logicblock.diag.truncated"),
                "and does not complain about it");
        MemoryStore.delete(bank.storeId());
        helper.succeed();
    }

    /**
     * One severity number drives both the HUD line and the particle cue, so the tiers have to be pinned
     * rather than left to the wording of the warnings.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void severityTiersMatchTheWarnings(GameTestHelper helper) {
        helper.assertTrue(DiagnosticView.severity(CableType.LOSSLESS_8, 8, 900, 2)
                        == DiagnosticView.SEVERITY_NONE,
                "a lossless run has nothing to complain about at any distance");
        helper.assertTrue(DiagnosticView.severity(CableType.LOSSY_8, 8, 6, 2)
                        == DiagnosticView.SEVERITY_WARN,
                "three levels lost is a note, not an alarm");
        helper.assertTrue(DiagnosticView.severity(CableType.LOSSY_8, 8, 40, 2)
                        == DiagnosticView.SEVERITY_FATAL,
                "past the lane ceiling it is fatal");
        helper.assertTrue(DiagnosticView.severity(CableType.LOSSY_4, 32, 0, 2)
                        == DiagnosticView.SEVERITY_FATAL,
                "and a word wider than the cable is fatal at zero distance");

        helper.setBlock(HERE, LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity cable = helper.getBlockEntity(HERE);
        cable.setType(CableType.LOSSY_4);
        cable.setDiagnosed(32, 0);
        helper.assertTrue(has(DiagnosticView.inspect(cable), "gui.logicblock.diag.severity.fatal"),
                "the readout carries the same verdict the particles use");
        cable.setDiagnosed(4, 0);
        helper.assertTrue(has(DiagnosticView.inspect(cable), "gui.logicblock.diag.severity.ok"),
                "and the clean case says so too");
        helper.succeed();
    }

    /** The clock family was the one machine the microscope stayed silent about. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void anOscillatorReportsItsPeriodAndPhase(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OSCILLATOR.get());
        OscillatorBlockEntity oscillator = helper.getBlockEntity(HERE);
        oscillator.setPeriod(64);
        helper.assertTrue(DiagnosticView.isReadable(oscillator),
                "the microscope must claim to know an oscillator");
        boolean hasLine = false;
        for (net.minecraft.network.chat.Component line : DiagnosticView.inspect(oscillator)) {
            if (line.toString().contains("diag.oscillator")) {
                hasLine = true;
            }
        }
        helper.assertTrue(hasLine, "and must show its reading, got " + DiagnosticView.inspect(oscillator));
        helper.assertTrue(DiagnosticView.inspect(oscillator).stream()
                        .anyMatch(line -> line.toString().contains("diag.not_kicked")),
                "an oscillator without a start pulse must say so");
        helper.succeed();
    }

    private static final class PlayerProbe {
        boolean wearingNothing() {
            return MicroscopeItem.wornBy(null) || MicroscopeItem.activeFor(null);
        }
    }
}
