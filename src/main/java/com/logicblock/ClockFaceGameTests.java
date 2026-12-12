package com.logicblock;

import java.util.function.Supplier;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The clock face is the one setting that turns a machine from counting its own ticks into following a line, so
 * it has to survive a save and it has to be able to be "unset" - a machine with no clock line keeps working the
 * way every existing save expects.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class ClockFaceGameTests {

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void everyClockedMachineKeepsItsClockFace(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        BlockPos at = new BlockPos(0, 0, 0);
        check(helper, registries, at, () -> new MemoryBankBlockEntity(at,
                LogicBlockMod.MEMORY_BANK.get().defaultBlockState()));
        check(helper, registries, at, () -> new ShiftRegisterBlockEntity(at,
                LogicBlockMod.SHIFT_REGISTER.get().defaultBlockState()));
        check(helper, registries, at, () -> new DiskRackBlockEntity(at,
                LogicBlockMod.DISK_RACK.get().defaultBlockState()));
        check(helper, registries, at, () -> new OutputControllerBlockEntity(at,
                LogicBlockMod.OUTPUT_CONTROLLER.get().defaultBlockState()));
        helper.succeed();
    }

    /**
     * The line steps on both edges, never twice within two ticks, and treats anything that is not a signal
     * source as silence - a lamp on the clock face must not beat the machine.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void theClockLineStepsOnBothEdges(GameTestHelper helper) {
        BlockPos relative = new BlockPos(2, 1, 2);
        BlockPos machine = helper.absolutePos(relative);
        helper.setBlock(relative, LogicBlockMod.MEMORY_BANK.get());
        var world = helper.getLevel();
        ClockLine line = new ClockLine();

        helper.assertTrue(!line.step(world, machine, null), "no face means no beat");
        helper.assertTrue(!line.step(world, machine, Direction.UP), "the first look only settles the baseline");

        helper.setBlock(relative.above(), net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK);
        helper.assertTrue(line.step(world, machine, Direction.UP), "the rising edge has to step it");
        helper.setBlock(relative.above(), net.minecraft.world.level.block.Blocks.AIR);
        helper.assertTrue(!line.step(world, machine, Direction.UP),
                "a change inside two ticks is dropped rather than queued");
        helper.assertTrue(!line.step(world, machine, Direction.UP), "and the quiet tick after it is no edge either");

        helper.setBlock(relative.above(), net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK);
        helper.assertTrue(line.step(world, machine, Direction.UP), "a fresh edge after the gap steps again");

        // A lamp on the face is a device, not a source: a fresh line must see silence from it.
        helper.setBlock(relative.above(), net.minecraft.world.level.block.Blocks.REDSTONE_LAMP);
        ClockLine lampLine = new ClockLine();
        helper.assertTrue(!lampLine.step(world, machine, Direction.UP), "a lamp is not a clock");
        helper.succeed();
    }

    /** A bank with a clock face does nothing until that line moves, however loudly its input word changes. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 400)
    public static void aClockedBankOnlyStepsOnItsClock(GameTestHelper helper) {
        BlockPos chipPos = new BlockPos(1, 1, 2);
        emitter(helper, chipPos);
        BlockPos bankPos = new BlockPos(3, 1, 2);
        helper.setBlock(bankPos, LogicBlockMod.MEMORY_BANK.get());
        cableHelper(helper, chipPos.east());
        MemoryBankBlockEntity bank = helper.getBlockEntity(bankPos);
        bank.setClockFace(Direction.UP);

        helper.startSequence().thenExecuteAfter(8, () -> {
            helper.assertTrue(beats(bank, helper) == 0,
                    "the word changed but the clock has not, so no beat may run, got " + beats(bank, helper));
            helper.setBlock(bankPos.above(), net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK);
        }).thenExecuteAfter(4, () -> {
            helper.assertTrue(beats(bank, helper) == 1,
                    "the rising edge has to run exactly one beat, got " + beats(bank, helper));
            helper.setBlock(bankPos.above(), net.minecraft.world.level.block.Blocks.AIR);
        }).thenExecuteAfter(4, () -> {
            helper.assertTrue(beats(bank, helper) == 2,
                    "and the falling edge runs another, got " + beats(bank, helper));
            helper.succeed();
        });
    }

    private static int beats(MemoryBankBlockEntity bank, GameTestHelper helper) {
        return bank.saveWithoutMetadata(helper.getLevel().registryAccess()).getInt("Beats");
    }

    private static void cableHelper(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, LogicBlockMod.CABLE_BLOCK.get());
    }

    /** A chip wired input to output, so the cable beside it carries a word the bank can notice. */
    private static void emitter(GameTestHelper helper, BlockPos chipPos) {
        helper.setBlock(chipPos, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity chip = helper.getBlockEntity(chipPos);
        CircuitDef def = CircuitDef.blank("Clock Emitter");
        CircuitDef.Node in = def.addNode("INPUT", "A", 0, 0, 0, 4);
        CircuitDef.Node out = def.addNode("OUTPUT", "Y", 120, 0, 3, 4);
        for (int bit = 0; bit < 4; bit++) {
            def.connect(CircuitDef.End.of(in.id, "y", bit), CircuitDef.End.of(out.id, "a", bit));
        }
        chip.setCircuit(def);
        chip.setFaceColor(Direction.DOWN.ordinal(), 0);
        chip.setFaceColor(Direction.EAST.ordinal(), 3);
        helper.setBlock(chipPos.below(), net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK);
    }

    private static void check(GameTestHelper helper, HolderLookup.Provider registries, BlockPos at,
            Supplier<BlockEntity> fresh) {
        BlockEntity machine = fresh.get();
        String name = machine.getClass().getSimpleName();
        if (!(machine instanceof Clocked clocked)) {
            helper.fail(name + " has no clock face at all");
            return;
        }
        helper.assertTrue(clocked.clockFace() == null, name + " starts with no clock line, got "
                + clocked.clockFace());

        clocked.setClockFace(Direction.EAST);
        helper.assertTrue(clocked.isClockFace(Direction.EAST), name + " remembers the face it was given");
        CompoundTag saved = machine.saveWithoutMetadata(registries);
        helper.assertTrue(saved.contains(ClockFaceTag.KEY), name + " has to write the face, got " + saved);

        BlockEntity reloaded = fresh.get();
        reloaded.loadWithComponents(saved, registries);
        helper.assertTrue(reloaded instanceof Clocked copy && Direction.EAST == copy.clockFace(),
                name + " has to read the face back, got "
                        + (reloaded instanceof Clocked c ? c.clockFace() : null));

        clocked.setClockFace(null);
        CompoundTag cleared = machine.saveWithoutMetadata(registries);
        helper.assertTrue(cleared.getInt(ClockFaceTag.KEY) == ClockFaceTag.NONE,
                name + " has to record that the line was pulled out, got " + cleared);
    }
}
