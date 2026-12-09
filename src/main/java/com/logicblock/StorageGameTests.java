package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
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

    /** Chip that drives the word 0b0011: clock high, enabled, read command, address zero. */
    private static void readWordEmitter(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity chip = helper.getBlockEntity(pos);
        CircuitDef def = CircuitDef.blank("ReadWord");
        CircuitDef.Node in = def.addNode("INPUT", "A", 0, 0, 0, 4);
        CircuitDef.Node not2 = def.addNode("NOT", "N2", 120, 60, 5, 1);
        CircuitDef.Node not3 = def.addNode("NOT", "N3", 120, 120, 5, 1);
        CircuitDef.Node out = def.addNode("OUTPUT", "Y", 260, 0, 3, 4);
        def.connect(CircuitDef.End.of(in.id, "y", 0), CircuitDef.End.of(out.id, "a", 0));
        def.connect(CircuitDef.End.of(in.id, "y", 1), CircuitDef.End.of(out.id, "a", 1));
        def.connect(CircuitDef.End.of(in.id, "y", 2), CircuitDef.End.of(not2.id, "a", 0));
        def.connect(CircuitDef.End.of(not2.id, "y", 0), CircuitDef.End.of(out.id, "a", 2));
        def.connect(CircuitDef.End.of(in.id, "y", 3), CircuitDef.End.of(not3.id, "a", 0));
        def.connect(CircuitDef.End.of(not3.id, "y", 0), CircuitDef.End.of(out.id, "a", 3));
        chip.setCircuit(def);
        chip.setFaceColor(Direction.DOWN.ordinal(), 0);
        chip.setFaceColor(Direction.EAST.ordinal(), 3);
        helper.setBlock(pos.below(), Blocks.REDSTONE_BLOCK);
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
    public static void registerAnswersAReadWordFromTheBus(GameTestHelper helper) {
        ShiftRegisterBlockEntity register = register(helper);
        register.writeByte(0, 0x0A);
        readWordEmitter(helper, REGISTER.west());

        helper.startSequence()
                .thenExecuteAfter(8, () -> helper.assertTrue(register.getFaceStrength(Direction.EAST.ordinal()) == 0x0A,
                        "a read word should put the stored byte on the output, got "
                                + register.getFaceStrength(Direction.EAST.ordinal())))
                // Kill the source: the falling edge disables the register and the output drops.
                .thenExecute(() -> helper.setBlock(REGISTER.west().below(), Blocks.AIR))
                .thenExecuteAfter(6, () -> helper.assertTrue(register.getFaceStrength(Direction.EAST.ordinal()) == 0,
                        "without a start signal the output must go quiet, got "
                                + register.getFaceStrength(Direction.EAST.ordinal())))
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void operatorCapacitySettingAppliesToNewRegisters(GameTestHelper helper) {
        int previous = StorageSettings.registerCapacityBits();
        try {
            StorageSettings.setRegisterCapacityBits(4096);
            ShiftRegisterBlockEntity register = register(helper);
            helper.assertTrue(register.capacityBytes() == 512,
                    "a fresh register should adopt the configured capacity, got " + register.capacityBytes());
        } finally {
            StorageSettings.setRegisterCapacityBits(previous);
        }
        helper.succeed();
    }
}
