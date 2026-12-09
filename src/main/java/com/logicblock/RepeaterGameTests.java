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
public class RepeaterGameTests {
    private static final BlockPos CHIP = new BlockPos(0, 1, 2);

    private static CircuitBlockEntity emitter(GameTestHelper helper) {
        helper.setBlock(CHIP, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity chip = helper.getBlockEntity(CHIP);
        CircuitDef def = CircuitDef.blank("Emitter");
        CircuitDef.Node in = def.addNode("INPUT", "A", 0, 0, 0, 4);
        CircuitDef.Node out = def.addNode("OUTPUT", "Y", 120, 0, 3, 4);
        for (int bit = 0; bit < 4; bit++) {
            def.connect(CircuitDef.End.of(in.id, "y", bit), CircuitDef.End.of(out.id, "a", bit));
        }
        chip.setCircuit(def);
        chip.setFaceColor(Direction.DOWN.ordinal(), 0);
        chip.setFaceColor(Direction.EAST.ordinal(), 3);
        helper.setBlock(CHIP.below(), Blocks.REDSTONE_BLOCK);
        return chip;
    }

    private static CableBlockEntity cable(GameTestHelper helper, BlockPos pos, CableType type) {
        helper.setBlock(pos, LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity entity = helper.getBlockEntity(pos);
        entity.setType(type);
        return entity;
    }

    private static RepeaterBlockEntity repeater(GameTestHelper helper, BlockPos pos, Direction facing) {
        helper.getLevel().setBlock(helper.absolutePos(pos),
                LogicBlockMod.REPEATER.get().defaultBlockState().setValue(RepeaterBlock.FACING, facing), 3);
        return helper.getBlockEntity(pos);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void repeaterCalibratesADecayedBus(GameTestHelper helper) {
        emitter(helper);
        for (int step = 1; step <= 4; step++) {
            cable(helper, CHIP.east(step), CableType.LOSSY_4);
        }
        CableBlockEntity decayed = cable(helper, CHIP.east(5), CableType.LOSSY_4);
        RepeaterBlockEntity repeater = repeater(helper, CHIP.east(6), Direction.EAST);
        repeater.cycleTargetBits();
        repeater.cycleTargetBits();

        helper.startSequence()
                .thenExecuteAfter(10, () -> {
                    helper.assertTrue(decayed.getValue().intValue() == 13,
                            "five lossy segments should decay 15 to 13, got " + decayed.getValue());
                    helper.assertTrue(repeater.getTargetBits() == 2,
                            "target width should be two bits, got " + repeater.getTargetBits());
                    helper.assertTrue(repeater.getFaceStrength(Direction.EAST.ordinal()) == 15,
                            "calibration must push the signal back to full strength, got "
                                    + repeater.getFaceStrength(Direction.EAST.ordinal()));
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void repeaterAddsOneTickOfDelay(GameTestHelper helper) {
        emitter(helper);
        cable(helper, CHIP.east(), CableType.LOSSY_4);
        RepeaterBlockEntity repeater = repeater(helper, CHIP.east(2), Direction.EAST);

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(repeater.getFaceStrength(Direction.EAST.ordinal()) == 15,
                        "the repeater should have started repeating 15"))
                .thenExecute(() -> helper.setBlock(CHIP.below(), Blocks.AIR))
                .thenExecuteAfter(1, () -> helper.assertTrue(repeater.getFaceStrength(Direction.EAST.ordinal()) == 15,
                        "one tick after the source died the repeater must still hold its value"))
                .thenExecuteAfter(3, () -> helper.assertTrue(repeater.getFaceStrength(Direction.EAST.ordinal()) == 0,
                        "a few ticks later it must have caught up"))
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void repeaterTurnsAndSplitsCables(GameTestHelper helper) {
        emitter(helper);
        cable(helper, CHIP.east(), CableType.LOSSY_4);
        repeater(helper, CHIP.east(2), Direction.EAST);
        CableBlockEntity north = cable(helper, CHIP.east(2).north(), CableType.LOSSY_8);
        CableBlockEntity south = cable(helper, CHIP.east(2).south(), CableType.LOSSY_8);
        CableBlockEntity east = cable(helper, CHIP.east(3), CableType.LOSSY_8);

        helper.startSequence()
                .thenExecuteAfter(10, () -> {
                    helper.assertTrue(north.getValue().intValue() == 15,
                            "a wide cable may turn north through the repeater, got " + north.getValue());
                    helper.assertTrue(south.getValue().intValue() == 15,
                            "and south at the same time, which is the split case, got " + south.getValue());
                    helper.assertTrue(east.getValue().intValue() == 15,
                            "the forward run continues too, got " + east.getValue());
                })
                .thenSucceed();
    }
}
