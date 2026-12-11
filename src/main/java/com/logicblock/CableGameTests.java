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
public class CableGameTests {
    private static final BlockPos CHIP = new BlockPos(0, 1, 2);

    /** A chip that reads a redstone block and forwards the value onto the east face. */
    private static CircuitBlockEntity sourceChip(GameTestHelper helper, int outputColor) {
        helper.setBlock(CHIP, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity chip = helper.getBlockEntity(CHIP);
        CircuitDef def = CircuitDef.blank("Source");
        CircuitDef.Node in = def.addNode("INPUT", "A", 0, 0, 0, 4);
        CircuitDef.Node out = def.addNode("OUTPUT", "Y", 120, 0, outputColor, 4);
        for (int bit = 0; bit < 4; bit++) {
            def.connect(CircuitDef.End.of(in.id, "y", bit), CircuitDef.End.of(out.id, "a", bit));
        }
        chip.setCircuit(def);
        chip.setFaceColor(Direction.DOWN.ordinal(), 0);
        chip.setFaceColor(Direction.EAST.ordinal(), outputColor);
        helper.setBlock(CHIP.below(), Blocks.REDSTONE_BLOCK);
        return chip;
    }

    private static CableBlockEntity cable(GameTestHelper helper, BlockPos pos, CableType type) {
        helper.setBlock(pos, LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity entity = helper.getBlockEntity(pos);
        entity.setType(type);
        return entity;
    }

    /**
     * The command that changes attenuation has to change the decay the solver applies, not only the
     * number the panel quotes. The setting is global static, so it is restored in the same step that
     * asserts against it: leaving it set until after the sequence would leak into whichever test runs
     * next in the same server.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void raisingTheKnobExtendsTheRealRun(GameTestHelper helper) {
        int previous = CableSettings.blocksPerLossPoint();
        sourceChip(helper, 5);
        for (int step = 1; step <= 5; step++) {
            cable(helper, CHIP.east(step), CableType.LOSSY_4);
        }
        helper.startSequence()
                .thenExecuteAfter(4, () -> {
                    try {
                        CableSettings.setBlocksPerLossPoint(4);
                        var server = (net.minecraft.server.level.ServerLevel) helper.getLevel();
                        CableBlockEntity third = helper.getBlockEntity(CHIP.east(3));
                        CableBlockEntity fifth = helper.getBlockEntity(CHIP.east(5));
                        CableNetwork.bump(helper.getLevel());
                        CableNetwork.resolve(server, third);
                        CableNetwork.resolve(server, fifth);
                        // Two cables from the chip is two hops, four blocks per point is still no loss.
                        helper.assertTrue(third.getValue().equals(BigInteger.valueOf(15)),
                                "at two hops the slower rule keeps full strength, got "
                                        + third.getValue());
                        // Four hops is exactly one point gone.
                        helper.assertTrue(fifth.getValue().equals(BigInteger.valueOf(14)),
                                "at four hops one point is lost, got " + fifth.getValue());
                    } finally {
                        CableSettings.setBlocksPerLossPoint(previous);
                        CableNetwork.bump(helper.getLevel());
                    }
                })
                .thenSucceed();
    }

    /**
     * The design says work stops in ground that is not really loaded. That rule lives behind a guard in
     * the resolver, so this checks both halves: the predicate itself, and that resolving a cable out
     * there leaves it untouched rather than loading chunks to settle a wire.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void cablesInUnloadedGroundDoNoWork(GameTestHelper helper) {
        var server = (net.minecraft.server.level.ServerLevel) helper.getLevel();
        CableBlockEntity here = cable(helper, new BlockPos(2, 1, 2), CableType.LOSSY_8);
        helper.assertTrue(CableNetwork.settlesAt(server, here.getBlockPos()),
                "the test ground counts as loaded");

        BlockPos far = here.getBlockPos().offset(0, 0, 100_000);
        helper.assertTrue(!server.isLoaded(far), "that far out nothing is loaded");
        helper.assertTrue(!CableNetwork.settlesAt(server, far), "so a cable there must not work");

        CableBlockEntity ghost = new CableBlockEntity(far,
                LogicBlockMod.CABLE_BLOCK.get().defaultBlockState());
        ghost.setType(CableType.LOSSY_8);
        CableNetwork.resolve(server, ghost);
        helper.assertTrue(ghost.getNetworkEpoch() == -1L,
                "resolving must bail out before stamping it, epoch " + ghost.getNetworkEpoch());
        helper.assertTrue(ghost.getValue().signum() == 0, "and compute nothing, got " + ghost.getValue());
        helper.succeed();
    }

    /** Control leg: the same call in loaded ground does settle, so the guard above is not always true. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void cablesInLoadedGroundDoSettle(GameTestHelper helper) {
        CircuitBlockEntity chip = sourceChip(helper, 3);
        CableBlockEntity run = cable(helper, CHIP.east(), CableType.LOSSY_8);
        var server = (net.minecraft.server.level.ServerLevel) helper.getLevel();
        helper.assertTrue(CableNetwork.settlesAt(server, run.getBlockPos()), "loaded ground settles");
        // The chip has to evaluate once before it has anything to say on that face.
        helper.startSequence()
                .thenExecuteAfter(3, () -> {
                    CableNetwork.resolve(server, run);
                    helper.assertTrue(run.getNetworkEpoch() >= 0L,
                            "the resolver stamps its epoch, got " + run.getNetworkEpoch());
                    helper.assertTrue(run.getValue().signum() > 0,
                            "and takes the value from the chip beside it, got " + run.getValue());
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void lossyCableLosesOnePointEveryTwoBlocks(GameTestHelper helper) {
        sourceChip(helper, 3);
        CableBlockEntity first = cable(helper, CHIP.east(), CableType.LOSSY_4);
        CableBlockEntity second = cable(helper, CHIP.east(2), CableType.LOSSY_4);
        CableBlockEntity third = cable(helper, CHIP.east(3), CableType.LOSSY_4);
        CableBlockEntity fourth = cable(helper, CHIP.east(4), CableType.LOSSY_4);

        helper.startSequence()
                .thenExecuteAfter(4, () -> {
                    helper.assertTrue(first.getValue().equals(BigInteger.valueOf(15)),
                            "distance 0 should be 15, got " + first.getValue());
                    helper.assertTrue(second.getValue().equals(BigInteger.valueOf(15)),
                            "distance 1 should still be 15, got " + second.getValue());
                    helper.assertTrue(third.getValue().equals(BigInteger.valueOf(14)),
                            "distance 2 should decay to 14, got " + third.getValue());
                    helper.assertTrue(fourth.getValue().equals(BigInteger.valueOf(14)),
                            "distance 3 should still be 14, got " + fourth.getValue());
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void losslessCableDoesNotDecay(GameTestHelper helper) {
        sourceChip(helper, 3);
        CableBlockEntity near = cable(helper, CHIP.east(), CableType.LOSSLESS_8);
        CableBlockEntity far = cable(helper, CHIP.east(6), CableType.LOSSLESS_8);
        for (int step = 2; step <= 5; step++) {
            cable(helper, CHIP.east(step), CableType.LOSSLESS_8);
        }

        helper.startSequence()
                .thenExecuteAfter(4, () -> {
                    helper.assertTrue(near.getValue().equals(BigInteger.valueOf(15)), "near lossless should be 15");
                    helper.assertTrue(far.getValue().equals(BigInteger.valueOf(15)),
                            "lossless must not decay, got " + far.getValue());
                })
                .thenSucceed();
    }

    /**
     * A wide cable may stand beside anything: what it refuses is carrying the word around a corner. The old
     * rule blocked the placement itself, which made dense wiring impossible and read as a broken item, so this
     * pins the two halves separately - the block goes down, the signal does not follow it, and the 4-bit lossy
     * width that is allowed to bend still does.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void wideCableCannotBendButFourBitLossyCan(GameTestHelper helper) {
        sourceChip(helper, 3);
        CableBlockEntity straight = cable(helper, CHIP.east(), CableType.LOSSY_8);
        CableBlockEntity corner = cable(helper, CHIP.east().above(), CableType.LOSSY_8);

        CableItem wide = LogicBlockMod.CABLE_ITEMS.get(CableType.LOSSY_8).get();
        helper.assertTrue(wide.canPlaceAt(helper.getLevel(), helper.absolutePos(CHIP.east().above())),
                "a wide cable has to be placeable beside another one, got "
                        + wide.describePlacement(helper.getLevel(), helper.absolutePos(CHIP.east().above())));
        // The corner is at the cable that has one link west into the chip and one link up into the stub.
        helper.assertTrue(wide.bendsAt(helper.getLevel(), helper.absolutePos(CHIP.east())),
                "and the diagnostics still have to see that this position forms a corner, got "
                        + wide.describePlacement(helper.getLevel(), helper.absolutePos(CHIP.east())));

        // The chip drives east, so the 8-bit run above it is a corner and the westward 4-bit run is fed
        // through its own face; only the bendable width carries around the turn.
        helper.startSequence().thenExecuteAfter(10, () -> {
            helper.assertTrue(straight.getValue().signum() > 0,
                    "the straight eight bit run carries, got " + straight.getValue());
            helper.assertTrue(corner.getValue().signum() == 0,
                    "and nothing turns the corner on an eight bit run, got " + corner.getValue());
            helper.succeed();
        });
    }

    /** The width that is allowed to bend does bend: the same corner carries a 4-bit lossy run. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void fourBitLossyCableCarriesAroundACorner(GameTestHelper helper) {
        sourceChip(helper, 3);
        CableBlockEntity first = cable(helper, CHIP.east(), CableType.LOSSY_4);
        CableBlockEntity turned = cable(helper, CHIP.east().above(), CableType.LOSSY_4);
        helper.startSequence().thenExecuteAfter(10, () -> {
            helper.assertTrue(first.getValue().signum() > 0,
                    "the four bit run is fed, got " + first.getValue());
            helper.assertTrue(turned.getValue().signum() > 0,
                    "and a four bit lossy run carries the word around the corner, got " + turned.getValue());
            helper.succeed();
        });
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void chipReadsValueFromCable(GameTestHelper helper) {
        sourceChip(helper, 3);
        cable(helper, CHIP.east(), CableType.LOSSY_4);

        BlockPos readerPos = CHIP.east(2);
        helper.setBlock(readerPos, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity reader = helper.getBlockEntity(readerPos);
        CircuitDef def = CircuitDef.blank("Reader");
        CircuitDef.Node in = def.addNode("INPUT", "A", 0, 0, 3, 4);
        CircuitDef.Node out = def.addNode("OUTPUT", "Y", 120, 0, 2, 4);
        for (int bit = 0; bit < 4; bit++) {
            def.connect(CircuitDef.End.of(in.id, "y", bit), CircuitDef.End.of(out.id, "a", bit));
        }
        reader.setCircuit(def);
        reader.setFaceColor(Direction.WEST.ordinal(), 3);
        reader.setFaceColor(Direction.EAST.ordinal(), 2);

        helper.startSequence()
                .thenExecuteAfter(5, () -> {
                    helper.assertTrue(reader.getOutput(Direction.EAST) == 15,
                            "reader should emit 15 from the cable value, got " + reader.getOutput(Direction.EAST));
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void lossEatsEveryLaneSoReachFollowsStrength(GameTestHelper helper) {
        // Four bits: one level every two blocks, full strength gone after thirty.
        helper.assertTrue(CableNetwork.applyLoss(BigInteger.valueOf(15), 4, 2, 0).intValue() == 15,
                "distance zero keeps the level");
        helper.assertTrue(CableNetwork.applyLoss(BigInteger.valueOf(15), 4, 2, 2).intValue() == 14,
                "two blocks cost one level");
        helper.assertTrue(CableNetwork.applyLoss(BigInteger.valueOf(15), 4, 2, 28).intValue() == 1,
                "twenty eight blocks leave a single level");
        helper.assertTrue(CableNetwork.applyLoss(BigInteger.valueOf(15), 4, 2, 30).signum() == 0,
                "thirty blocks distort the bus completely");

        // Eight bits fades both nibbles together, so the reach stays thirty rather than five ten.
        helper.assertTrue(CableNetwork.applyLoss(BigInteger.valueOf(0xFF), 8, 2, 2).intValue() == 0xEE,
                "each nibble loses one level, got "
                        + Integer.toHexString(CableNetwork.applyLoss(BigInteger.valueOf(0xFF), 8, 2, 2).intValue()));
        helper.assertTrue(CableNetwork.applyLoss(BigInteger.valueOf(0xFF), 8, 2, 30).signum() == 0,
                "an eight bit payload must die at thirty blocks");

        // Width decides what fits, not how far it goes.
        helper.assertTrue(CableNetwork.applyLoss(BigInteger.valueOf(0xFF), 32, 2, 28).intValue() == 0x11,
                "the same payload on a 32-bit cable must fade identically");
        helper.assertTrue(CableNetwork.applyLoss(BigInteger.valueOf(0xFF), 32, 2, 30).signum() == 0,
                "and die at the same distance");

        // A dead nibble must not borrow from its neighbour.
        helper.assertTrue(CableNetwork.applyLoss(BigInteger.valueOf(0xF0), 8, 2, 2).intValue() == 0xE0,
                "the empty low nibble stays empty, got "
                        + Integer.toHexString(CableNetwork.applyLoss(BigInteger.valueOf(0xF0), 8, 2, 2).intValue()));
        helper.succeed();
    }
}
