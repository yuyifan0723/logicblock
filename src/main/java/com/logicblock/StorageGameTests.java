package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class StorageGameTests {
    private static final BlockPos REGISTER = new BlockPos(2, 1, 2);

    private static ShiftRegisterBlockEntity register(GameTestHelper helper) {
        helper.setBlock(REGISTER, LogicBlockMod.SHIFT_REGISTER.get());
        return helper.getBlockEntity(REGISTER);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void registerStoresAndResizes(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register(helper);
        helper.assertTrue(register.capacityBytes() == 256,
                "default capacity should be 2048 bits, got " + register.capacityBytes() * 8);

        register.writeByte(0, 0xAB);
        register.writeByte(255, 0x5A);
        helper.assertTrue(register.readByte(0) == 0xAB, "byte 0 should read back 0xAB");
        helper.assertTrue(register.readByte(255) == 0x5A, "the last byte should read back 0x5A");
        helper.assertTrue(register.readByte(256) == -1, "reading past the end must fail");

        register.resize(1024);
        helper.assertTrue(register.capacityBytes() == 128,
                "resizing to 1024 bits should give 128 bytes, got " + register.capacityBytes());
        helper.assertTrue(register.readByte(0) == 0xAB, "resizing must keep the low bytes");
        helper.assertTrue(register.readByte(127) >= 0, "the last valid byte should still be readable");
        helper.assertTrue(register.readByte(128) == -1, "bytes beyond the new size must be gone");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void theRegisterKeepsItsContentsAcrossASave(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = detached();
        register.beat(ShiftRegisterBlockEntity.frame(
                ShiftRegisterBlockEntity.OP_WRITE, 6, 0, 0), java.math.BigInteger.ZERO);
        register.beat(java.math.BigInteger.valueOf(0x0102030405060708L), java.math.BigInteger.ZERO);
        register.beat(ShiftRegisterBlockEntity.frame(
                ShiftRegisterBlockEntity.OP_LOAD, 7, 0x100, 0), java.math.BigInteger.ZERO);

        CompoundTag saved = new CompoundTag();
        register.saveAdditional(saved, helper.getLevel().registryAccess());

        ShiftRegisterBlockEntity reloaded = detached();
        reloaded.loadAdditional(saved, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.slotValueOf(6) == 0x0102030405060708L,
                "the slot table must survive a save, got " + Long.toHexString(reloaded.slotValueOf(6)));
        helper.assertTrue(reloaded.slotBusy(7) && reloaded.dmaQueueDepth() == 2,
                "an unfinished load must resume, busy " + reloaded.slotBusy(7)
                        + " queued " + reloaded.dmaQueueDepth());
        helper.succeed();
    }

    private static ShiftRegisterBlockEntity detached() {
        return new ShiftRegisterBlockEntity(REGISTER, LogicBlockMod.SHIFT_REGISTER.get().defaultBlockState());
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theClockPacesFramesForDebugging(GameTestHelper helper) {
        StorageClock clock = new StorageClock(1);
        int frames = 0;
        for (int tick = 0; tick < 10; tick++) {
            if (clock.tick()) {
                frames++;
            }
        }
        helper.assertTrue(frames == 10, "one frame per tick at divider 1, got " + frames);

        clock.setDivider(4);
        frames = 0;
        for (int tick = 0; tick < 12; tick++) {
            if (clock.tick()) {
                frames++;
            }
        }
        helper.assertTrue(frames == 3, "a quarter speed clock gives 3 frames in 12 ticks, got " + frames);

        clock.setPaused(true);
        frames = 0;
        for (int tick = 0; tick < 20; tick++) {
            if (clock.tick()) {
                frames++;
            }
        }
        helper.assertTrue(frames == 0, "a paused clock takes no frames, got " + frames);

        clock.requestStep();
        helper.assertTrue(clock.tick(), "one step must advance exactly one frame while paused");
        helper.assertTrue(!clock.tick(), "and then stop again");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void operatorCapacitySettingAppliesToNewRegisters(GameTestHelper helper) {
        int previous = StorageSettings.registerCapacityBits();
        try {
            StorageSettings.setRegisterCapacityBits(1024);
            ShiftRegisterBlockEntity register = register(helper);
            helper.assertTrue(register.capacityBytes() == 128,
                    "a 1024 bit setting should give 16 slots, got " + register.capacityBytes());
            // The slot field is five bits wide, so a bigger request must clamp instead of overflow.
            register.resize(64 * 1024);
            helper.assertTrue(register.capacityBytes() == 256,
                    "the cache clamps at 32 slots, got " + register.capacityBytes());
            helper.assertTrue(register.readByte(255) >= 0, "the whole clamped cache stays addressable");
        } finally {
            StorageSettings.setRegisterCapacityBits(previous);
        }
        helper.succeed();
    }
}
