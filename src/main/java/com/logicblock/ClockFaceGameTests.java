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
