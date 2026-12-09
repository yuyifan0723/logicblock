package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class CableBoxGameTests {

    /** Chip that reads a redstone block below and forwards 15 toward {@code face}. */
    private static void emitterChip(GameTestHelper helper, BlockPos pos, Direction face, int color) {
        helper.setBlock(pos, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity chip = helper.getBlockEntity(pos);
        CircuitDef def = CircuitDef.blank("Emitter");
        CircuitDef.Node in = def.addNode("INPUT", "A", 0, 0, 0, 4);
        CircuitDef.Node out = def.addNode("OUTPUT", "Y", 120, 0, color, 4);
        for (int bit = 0; bit < 4; bit++) {
            def.connect(CircuitDef.End.of(in.id, "y", bit), CircuitDef.End.of(out.id, "a", bit));
        }
        chip.setCircuit(def);
        chip.setFaceColor(Direction.DOWN.ordinal(), 0);
        chip.setFaceColor(face.ordinal(), color);
        helper.setBlock(pos.below(), Blocks.REDSTONE_BLOCK);
    }

    private static CableBlockEntity cable(GameTestHelper helper, BlockPos pos, CableType type) {
        helper.setBlock(pos, LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity entity = helper.getBlockEntity(pos);
        entity.setType(type);
        return entity;
    }

    private static CableBoxBlockEntity box(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, LogicBlockMod.CABLE_BOX.get());
        return helper.getBlockEntity(pos);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void boxLetsWideCableTurnCorner(GameTestHelper helper) {
        BlockPos chipPos = new BlockPos(0, 1, 2);
        BlockPos boxPos = new BlockPos(2, 1, 2);
        emitterChip(helper, chipPos, Direction.EAST, 3);
        cable(helper, chipPos.east(), CableType.LOSSY_8);

        CableBoxBlockEntity junction = box(helper, boxPos);
        junction.configure(Direction.WEST.ordinal(), CableBoxBlockEntity.ROLE_IN, 3, 8, 0);
        junction.configure(Direction.NORTH.ordinal(), CableBoxBlockEntity.ROLE_OUT, 3, 8, 0);

        CableBlockEntity turned = cable(helper, boxPos.north(), CableType.LOSSY_8);

        helper.startSequence()
                .thenExecuteAfter(8, () -> helper.assertTrue(turned.getValue().equals(BigInteger.valueOf(15)),
                        "value should pass the corner unchanged, got " + turned.getValue()))
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void boxMergesTwoFourBitBuses(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(2, 1, 2);
        emitterChip(helper, boxPos.west(), Direction.EAST, 3);
        emitterChip(helper, boxPos.east(), Direction.WEST, 4);

        CableBoxBlockEntity junction = box(helper, boxPos);
        junction.configure(Direction.WEST.ordinal(), CableBoxBlockEntity.ROLE_IN, 3, 4, 0);
        junction.configure(Direction.EAST.ordinal(), CableBoxBlockEntity.ROLE_IN, 4, 4, 4);
        junction.configure(Direction.NORTH.ordinal(), CableBoxBlockEntity.ROLE_OUT, 3, 8, 0);

        CableBlockEntity merged = cable(helper, boxPos.north(), CableType.LOSSLESS_8);

        helper.startSequence()
                .thenExecuteAfter(8, () -> helper.assertTrue(merged.getValue().equals(BigInteger.valueOf(255)),
                        "two 4-bit buses should merge into 0xFF, got " + merged.getValue()))
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void boxSplitsOneBusIntoTwoLanes(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(2, 1, 2);
        emitterChip(helper, boxPos.west(), Direction.EAST, 3);

        CableBoxBlockEntity junction = box(helper, boxPos);
        junction.configure(Direction.WEST.ordinal(), CableBoxBlockEntity.ROLE_IN, 3, 4, 0);
        junction.configure(Direction.NORTH.ordinal(), CableBoxBlockEntity.ROLE_OUT, 3, 2, 0);
        junction.configure(Direction.SOUTH.ordinal(), CableBoxBlockEntity.ROLE_OUT, 4, 2, 2);

        CableBlockEntity low = cable(helper, boxPos.north(), CableType.LOSSLESS_2);
        CableBlockEntity high = cable(helper, boxPos.south(), CableType.LOSSLESS_2);

        helper.startSequence()
                .thenExecuteAfter(8, () -> {
                    // 15 = 1111 -> lanes [0,1] = 11 = 3, lanes [2,3] = 11 = 3
                    helper.assertTrue(low.getValue().equals(BigInteger.valueOf(3)),
                            "low lane should carry 3, got " + low.getValue());
                    helper.assertTrue(high.getValue().equals(BigInteger.valueOf(3)),
                            "high lane should carry 3, got " + high.getValue());
                })
                .thenSucceed();
    }
}
