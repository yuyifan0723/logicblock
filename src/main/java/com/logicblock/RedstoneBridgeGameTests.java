package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The seam another mod sees. Short Circuit, and vanilla itself, ask for power through
 * {@code level.getSignal}, and until now only the chip block answered: a cable carrying a word showed
 * nothing, so nothing outside this mod could read a bus. These legs pin what a plain redstone reader now
 * sees, that an event driven reader such as a lamp is told when it changes, and the width of that door -
 * vanilla power is four bits a face.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class RedstoneBridgeGameTests {
    private static final BlockPos AT = new BlockPos(2, 1, 2);

    /**
     * The point of the seam: a lamp, which looks again only when a neighbour says something changed, has to
     * follow a bus. A repeater drives the value rather than the test writing it in, because the resolver
     * settles a floating cable back to zero on its next tick and a hand set word would not outlive the lamp.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aDrivenCablePowersALampBesideIt(GameTestHelper helper) {
        CableBlockEntity cable = cable(helper, AT, CableType.HIGH_THROUGHPUT);
        helper.setBlock(AT.above(), Blocks.REDSTONE_LAMP);
        repeater(helper, AT.east(), Direction.WEST);
        helper.setBlock(AT.east(2), Blocks.REDSTONE_BLOCK);

        helper.startSequence()
                .thenExecuteAfter(10, () -> {
                    helper.assertTrue(cable.getValue().intValue() == 15,
                            "the repeater has to drive the bus, got " + cable.getValue());
                    helper.assertTrue(helper.getLevel().getSignal(helper.absolutePos(AT), Direction.UP) == 15,
                            "and the cable has to show it to a plain reader, got "
                                    + helper.getLevel().getSignal(helper.absolutePos(AT), Direction.UP));
                    helper.assertTrue(helper.getBlockState(AT.above()).getValue(RedstoneLampBlock.LIT),
                            "so a lamp above the cable lights up");
                })
                .thenExecute(() -> helper.setBlock(AT.east(2), Blocks.AIR))
                .thenExecuteAfter(10, () -> helper.assertTrue(
                        !helper.getBlockState(AT.above()).getValue(RedstoneLampBlock.LIT),
                        "and goes out when the drive is pulled")).thenSucceed();
    }

    /**
     * The same door through a junction box, which is how a wide bus reaches plain redstone at all: one face
     * set to output publishes its lane slice. A box reads a bus and never a repeater directly, so the
     * repeater fills a cable first.
     *
     * <p>The slice each face shows is asserted on the block state rather than on the level, because a level
     * query adds what a non conductor block receives from its neighbours - vanilla treats a box and a cable
     * like dust, so the box beside a live cable reads as that cable's lane whatever its own faces do.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aDrivenBoxFacePowersALampBesideIt(GameTestHelper helper) {
        BlockPos box = AT.east(3);
        helper.setBlock(box, LogicBlockMod.CABLE_BOX.get());
        CableBoxBlockEntity entity = helper.getBlockEntity(box);
        entity.configure(Direction.WEST.ordinal(), CableBoxBlockEntity.ROLE_IN, 0, 4, 0);
        entity.configure(Direction.UP.ordinal(), CableBoxBlockEntity.ROLE_OUT, 0, 4, 0);
        helper.setBlock(box.above(), Blocks.REDSTONE_LAMP);
        CableBlockEntity feed = cable(helper, box.west(), CableType.LOSSLESS_4);
        repeater(helper, box.west(2), Direction.EAST);
        helper.setBlock(box.west(3), Blocks.REDSTONE_BLOCK);

        helper.startSequence().thenExecuteAfter(12, () -> {
            helper.assertTrue(feed.getValue().intValue() == 15,
                    "the repeater has to fill the feed cable, got " + feed.getValue());
            helper.assertTrue(entity.publishedForFace(Direction.UP.ordinal()).intValue() == 15,
                    "and the box has to re-publish it on the output face, got "
                            + entity.publishedForFace(Direction.UP.ordinal()));
            helper.assertTrue(helper.getBlockState(box.above()).getValue(RedstoneLampBlock.LIT),
                    "so the lamp above the output face lights");
            // Now the two vertical faces show different slices of the same bus, which is the only way to
            // see which side of the box a plain reader was answered from: emission upward is asked as
            // DOWN, since redstone directions are backwards.
            entity.configure(Direction.UP.ordinal(), CableBoxBlockEntity.ROLE_OUT, 0, 4, 4);
            entity.configure(Direction.DOWN.ordinal(), CableBoxBlockEntity.ROLE_OUT, 0, 4, 0);
            var state = helper.getBlockState(box);
            var at = helper.absolutePos(box);
            helper.assertTrue(state.getSignal(helper.getLevel(), at, Direction.DOWN) == 0,
                    "upward comes from the UP face, which now shows the empty high nibble, got "
                            + state.getSignal(helper.getLevel(), at, Direction.DOWN));
            helper.assertTrue(state.getSignal(helper.getLevel(), at, Direction.UP) == 15,
                    "and downward from the DOWN face, got "
                            + state.getSignal(helper.getLevel(), at, Direction.UP));
            helper.succeed();
        });
    }

    /**
     * How much of a word gets through the door: the low nibble. The rest stays on the bus, where only this
     * mod's machines can read it, since a redstone level has no room for more.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aCableShowsOnlyItsLowNibble(GameTestHelper helper) {
        CableBlockEntity cable = cable(helper, AT, CableType.HIGH_THROUGHPUT);
        // 0x15A: a lane value of ten, with bits above it that a level cannot carry.
        cable.setValueInternal(BigInteger.valueOf(0x15AL));
        BlockPos at = helper.absolutePos(AT);

        helper.assertTrue(helper.getLevel().getSignal(at, Direction.DOWN) == 10,
                "the low lane should reach a vanilla reader, got " + helper.getLevel().getSignal(at, Direction.DOWN));
        helper.assertTrue(cable.getEmittedStrength() == 10,
                "and the entity agrees about what it shows, got " + cable.getEmittedStrength());
        helper.assertTrue(cable.getValue().intValue() == 0x15A,
                "while the bus still carries the whole word, got " + cable.getValue());
        helper.succeed();
    }

    /**
     * The call Short Circuit actually makes, from the position one of its circuits would stand in. The seam is
     * ours to hold either way, so the assertion runs in every build; with `./gradlew runGameTestServer
     * -PwithShortCircuit` the mod is really loaded, and its circuit block is placed next to the cable to show
     * both mods sit in one level and the lane is what reaches it.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void whatShortCircuitAsksForIsOurLane(GameTestHelper helper) {
        CableBlockEntity cable = cable(helper, AT, CableType.HIGH_THROUGHPUT);
        cable.setValueInternal(BigInteger.valueOf(15L));
        BlockPos at = helper.absolutePos(AT);
        // A reader standing to the north asks the cable with SOUTH: redstone directions are backwards.
        helper.assertTrue(helper.getLevel().getSignal(at, Direction.SOUTH) == 15,
                "a vanilla reader beside the cable has to see its lane, got "
                        + helper.getLevel().getSignal(at, Direction.SOUTH));
        if (!net.neoforged.fml.ModList.get().isLoaded("short_circuit")) {
            helper.succeed();
            return;
        }
        net.minecraft.world.level.block.Block circuit = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("short_circuit", "circuit"));
        helper.assertTrue(circuit != Blocks.AIR, "Short Circuit's circuit block resolves by that id");
        helper.setBlock(AT.north(), circuit);
        helper.assertTrue(helper.getLevel().getSignal(at, Direction.SOUTH) == 15,
                "and a circuit placed there still reads the lane, got "
                        + helper.getLevel().getSignal(at, Direction.SOUTH));
        // Ten ticks of the circuit's own simulation running next to the cable: a plain reader outside this
        // mod still cannot drive a bus, which is the rule the leg below the bridge keeps.
        helper.startSequence().thenExecuteAfter(10, () -> {
            helper.assertTrue(cable.getValue().intValue() == 0,
                    "the circuit does not drive the cable, it only reads it, got " + cable.getValue());
            helper.succeed();
        });
    }

    /**
     * The crossing itself, as a wide word leaving in slices: a box reads the hundred and twenty eight bit bus
     * in on one face and publishes four bits at a time on the other five, each at its own offset. A cable can
     * only ever show the low nibble of its own lane, so this is the shape a mod speaking plain levels has to
     * be wired into. Asserted on the block state, which is the box's own answer without vanilla's dust-like
     * maximum over the neighbours.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aWideBusLeavesFourBitsAtAFace(GameTestHelper helper) {
        CableBlockEntity cable = cable(helper, AT, CableType.HIGH_THROUGHPUT);
        BlockPos box = AT.east();
        helper.setBlock(box, LogicBlockMod.CABLE_BOX.get());
        CableBoxBlockEntity entity = helper.getBlockEntity(box);
        // The bus has to be there before the faces are switched on: configuring settles the box on the spot,
        // and a cable left alone for a tick is a floating one and drops back to zero.
        cable.setValueInternal(BigInteger.valueOf(0x1F2E_3D4CL));
        entity.configure(Direction.WEST.ordinal(), CableBoxBlockEntity.ROLE_IN, 0, 32, 0);
        int[] expected = {12, 4, 13, 3, 14};
        Direction[] outward = {Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST};
        for (int slice = 0; slice < outward.length; slice++) {
            entity.configure(outward[slice].ordinal(), CableBoxBlockEntity.ROLE_OUT, 0, 4, slice * 4);
        }

        var state = helper.getBlockState(box);
        var at = helper.absolutePos(box);
        for (int slice = 0; slice < outward.length; slice++) {
            // Emission toward a face is asked as its opposite: redstone directions are backwards.
            int seen = state.getSignal(helper.getLevel(), at, outward[slice].getOpposite());
            helper.assertTrue(seen == expected[slice],
                    "the " + outward[slice].getName() + " slice of 0x1F2E3D4C has to read " + expected[slice]
                            + ", got " + seen);
        }
        helper.succeed();
    }

    /** A narrow cable must not invent levels it cannot carry. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aNarrowCableShowsOnlyItsOwnLane(GameTestHelper helper) {
        CableBlockEntity cable = cable(helper, AT, CableType.LOSSLESS_1);
        BlockPos at = helper.absolutePos(AT);

        cable.setValueInternal(BigInteger.ONE);
        helper.assertTrue(helper.getLevel().getSignal(at, Direction.NORTH) == 1,
                "a single bit cable shows one, got " + helper.getLevel().getSignal(at, Direction.NORTH));
        // Bit one is outside a one bit lane: showing it would be a strength the cable never carries.
        cable.setValueInternal(BigInteger.valueOf(2L));
        helper.assertTrue(helper.getLevel().getSignal(at, Direction.NORTH) == 0,
                "a bit above the lane must stay invisible, got "
                        + helper.getLevel().getSignal(at, Direction.NORTH));

        cable.setType(CableType.LOSSLESS_4);
        cable.setValueInternal(BigInteger.valueOf(0xF7L));
        helper.assertTrue(helper.getLevel().getSignal(at, Direction.NORTH) == 7,
                "four bits reach zero through fifteen, got "
                        + helper.getLevel().getSignal(at, Direction.NORTH));
        helper.succeed();
    }

    /**
     * The other half of the safety case: showing power outward must not turn cables into readers of it.
     * A cable that also took its value from a neighbour's level would let two runs drive each other, and
     * the decay maths would stop describing the run at all.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void showingPowerDoesNotMakeCablesReadIt(GameTestHelper helper) {
        helper.setBlock(AT, LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity cable = helper.getBlockEntity(AT);
        cable.setType(CableType.LOSSY_4);
        cable.setValueInternal(BigInteger.ZERO);
        helper.setBlock(AT.above(), Blocks.REDSTONE_BLOCK);
        helper.setBlock(AT.east(), Blocks.REDSTONE_BLOCK);

        helper.startSequence().thenExecuteAfter(4, () -> {
            helper.assertTrue(cable.getValue().intValue() == 0,
                    "a cable sits at zero next to powered blocks, it does not adopt their level, got "
                            + cable.getValue());
            helper.assertTrue(helper.getLevel().getSignal(helper.absolutePos(AT), Direction.UP) == 0,
                    "and still shows nothing to its other neighbours");
            helper.succeed();
        });
    }

    /** A box face that does not drive the bus must stay dark to plain redstone readers. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void anIdleBoxFaceStaysDark(GameTestHelper helper) {
        helper.setBlock(AT, LogicBlockMod.CABLE_BOX.get());
        CableBoxBlockEntity box = helper.getBlockEntity(AT);
        BlockPos at = helper.absolutePos(AT);
        for (Direction face : Direction.values()) {
            helper.assertTrue(box.getRole(face.ordinal()) == CableBoxBlockEntity.ROLE_OFF,
                    "a fresh box drives nothing, " + face.getName() + " is role " + box.getRole(face.ordinal()));
            helper.assertTrue(helper.getLevel().getSignal(at, face) == 0,
                    "so every face of it reads as no power, " + face.getName());
        }
        box.configure(Direction.UP.ordinal(), CableBoxBlockEntity.ROLE_OUT, 0, 4, 0);
        helper.assertTrue(box.getRole(Direction.UP.ordinal()) == CableBoxBlockEntity.ROLE_OUT,
                "the face can be switched to driving");
        helper.assertTrue(helper.getLevel().getSignal(at, Direction.UP) == 0,
                "and with an empty bus it still shows nothing, got "
                        + helper.getLevel().getSignal(at, Direction.UP));
        helper.succeed();
    }

    private static CableBlockEntity cable(GameTestHelper helper, BlockPos pos, CableType type) {
        helper.setBlock(pos, LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity entity = helper.getBlockEntity(pos);
        entity.setType(type);
        return entity;
    }

    private static void repeater(GameTestHelper helper, BlockPos pos, Direction facing) {
        helper.getLevel().setBlock(helper.absolutePos(pos),
                LogicBlockMod.REPEATER.get().defaultBlockState().setValue(RepeaterBlock.FACING, facing), 3);
    }
}
