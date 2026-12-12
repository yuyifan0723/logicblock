package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The seam another mod sees. Short Circuit, and vanilla itself, ask for power through
 * {@code level.getSignal}, and until now only the chip block answered: a cable carrying a word showed
 * nothing, so nothing outside this mod could read a bus. These legs pin the shape of that answer - a redstone
 * cable speaks at the open end of its run only, a lossless run at full strength and a lossy one at its
 * strongest surviving lane, while the data bus says nothing at all - and that an event driven reader such as a
 * lamp is told when it changes.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class RedstoneBridgeGameTests {
    private static final BlockPos AT = new BlockPos(4, 1, 2);

    /**
     * The point of the seam: a lamp, which looks again only when a neighbour says something changed, has to
     * follow a bus at the end of its run. A repeater drives the value rather than the test writing it in,
     * because the resolver settles a floating cable back to zero on its next tick and a hand set word would
     * not outlive the lamp.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aDrivenCablePowersLampAtItsOpenEnd(GameTestHelper helper) {
        CableBlockEntity cable = cable(helper, AT, CableType.LOSSY_4);
        helper.setBlock(AT.west(), Blocks.REDSTONE_LAMP);
        repeater(helper, AT.east(), Direction.WEST);
        helper.setBlock(AT.east(2), Blocks.REDSTONE_BLOCK);

        helper.startSequence()
                .thenExecuteAfter(10, () -> {
                    helper.assertTrue(cable.getValue().intValue() == 15,
                            "the repeater has to drive the bus, got " + cable.getValue());
                    // Emission toward the open west face is asked of the cable as EAST: redstone is backwards.
                    helper.assertTrue(helper.getLevel().getSignal(helper.absolutePos(AT), Direction.EAST) == 15,
                            "and the open end has to show it, got "
                                    + helper.getLevel().getSignal(helper.absolutePos(AT), Direction.EAST));
                    helper.assertTrue(helper.getBlockState(AT.west()).getValue(RedstoneLampBlock.LIT),
                            "so a lamp standing at the open end lights up");
                })
                .thenExecute(() -> helper.setBlock(AT.east(2), Blocks.AIR))
                .thenExecuteAfter(10, () -> helper.assertTrue(
                        !helper.getBlockState(AT.west()).getValue(RedstoneLampBlock.LIT),
                        "and goes out when the drive is pulled"))
                .thenSucceed();
    }

    /**
     * The face rule, which is what keeps a bus from powering everything beside it: a cable speaks only at the
     * free end of its straight segment. A cable joined at both ends sits in the middle of a run, so it answers
     * nothing anywhere, and the last cable in the run is the one that shows.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void onlyTheOpenEndOfARunShowsRedstone(GameTestHelper helper) {
        CableBlockEntity middle = cable(helper, AT, CableType.LOSSLESS_4);
        CableBlockEntity tail = cable(helper, AT.west(), CableType.LOSSLESS_4);
        repeater(helper, AT.east(), Direction.WEST);
        helper.setBlock(AT.east(2), Blocks.REDSTONE_BLOCK);

        helper.startSequence().thenExecuteAfter(10, () -> {
            var world = helper.getLevel();
            BlockPos mid = helper.absolutePos(AT);
            BlockPos end = helper.absolutePos(AT.west());
            helper.assertTrue(middle.getValue().intValue() == 15 && tail.getValue().intValue() == 15,
                    "the whole run has to be alive, got " + middle.getValue() + " and " + tail.getValue());
            helper.assertTrue(world.getSignal(mid, Direction.EAST) == 0
                            && world.getSignal(mid, Direction.WEST) == 0,
                    "a cable joined at both ends shows nothing, got "
                            + world.getSignal(mid, Direction.EAST) + " and "
                            + world.getSignal(mid, Direction.WEST));
            helper.assertTrue(world.getSignal(mid, Direction.SOUTH) == 0
                            && world.getSignal(mid, Direction.UP) == 0,
                    "nor ever out of a side, got " + world.getSignal(mid, Direction.SOUTH) + " and "
                            + world.getSignal(mid, Direction.UP));
            helper.assertTrue(world.getSignal(end, Direction.EAST) == 15,
                    "while the last cable in the run shows at its open end, got "
                            + world.getSignal(end, Direction.EAST));
            helper.succeed();
        });
    }

    /**
     * The same door through a junction box, which is how a wide bus reaches plain redstone at all: one face
     * set to output publishes its lane slice. A box reads a bus and never a repeater directly, so the
     * repeater fills a cable first.
     *
     * <p>The slice each face shows is asserted on the block state rather than on the level, because a level
     * query adds what a non conductor block receives from its neighbours, the way vanilla treats dust, so the
     * state is the only place the box's own answer can be seen.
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
     * What level an open end shows. A wide lossy cable carries several four bit lanes at once, and the design
     * hands a plain reader the strongest surviving one rather than a lane picked by position. Asserted in the
     * same tick the word is set, since nothing drives these cables and an idle run settles back to zero.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aLossyCableShowsItsStrongestLane(GameTestHelper helper) {
        CableBlockEntity cable = cable(helper, AT, CableType.LOSSY_8);
        repeater(helper, AT.east(), Direction.WEST);
        BlockPos at = helper.absolutePos(AT);

        // 0x5A: lanes of ten and five, so the end shows ten.
        cable.setValueInternal(BigInteger.valueOf(0x5AL));
        helper.assertTrue(cable.emittedStrengthTowards(Direction.WEST) == 10,
                "the stronger lane is what shows, got " + cable.emittedStrengthTowards(Direction.WEST));
        // 0xF1: one full lane is enough; a weak lane beside it does not drag the level down.
        cable.setValueInternal(BigInteger.valueOf(0xF1L));
        helper.assertTrue(cable.emittedStrengthTowards(Direction.WEST) == 15,
                "a full lane shows fifteen whatever the other carries, got "
                        + cable.emittedStrengthTowards(Direction.WEST));
        helper.assertTrue(helper.getLevel().getSignal(at, Direction.EAST) == 15,
                "and a reader asking the block is answered the same way, got "
                        + helper.getLevel().getSignal(at, Direction.EAST));
        cable.setValueInternal(BigInteger.valueOf(0x3L));
        helper.assertTrue(cable.emittedStrengthTowards(Direction.WEST) == 3,
                "a single lane of three reads three, got " + cable.emittedStrengthTowards(Direction.WEST));
        cable.setValueInternal(BigInteger.ZERO);
        helper.assertTrue(cable.emittedStrengthTowards(Direction.WEST) == 0,
                "and a cable carrying nothing shows nothing");
        helper.succeed();
    }

    /** A lossless cable never decays, so whatever it carries - one bit or thirty two - reads as full power. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aLosslessCableShowsFullStrength(GameTestHelper helper) {
        CableBlockEntity cable = cable(helper, AT, CableType.LOSSLESS_1);
        repeater(helper, AT.east(), Direction.WEST);

        cable.setValueInternal(BigInteger.ONE);
        helper.assertTrue(cable.emittedStrengthTowards(Direction.WEST) == 15,
                "one bit on a lossless run reads as full power, got "
                        + cable.emittedStrengthTowards(Direction.WEST));

        cable.setType(CableType.LOSSLESS_32);
        cable.setValueInternal(BigInteger.valueOf(0x1234L));
        helper.assertTrue(cable.emittedStrengthTowards(Direction.WEST) == 15,
                "and so does a wide word, got " + cable.emittedStrengthTowards(Direction.WEST));
        cable.setValueInternal(BigInteger.ZERO);
        helper.assertTrue(cable.emittedStrengthTowards(Direction.WEST) == 0,
                "while an idle lossless run stays dark");
        helper.succeed();
    }

    /** The high throughput cable is not wiring in the redstone sense: it carries a word and powers nothing. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theDataBusCarriesNoRedstone(GameTestHelper helper) {
        CableBlockEntity cable = cable(helper, AT, CableType.HIGH_THROUGHPUT);
        repeater(helper, AT.east(), Direction.WEST);
        cable.setValueInternal(BigInteger.valueOf(0x1F2E_3D4CL));
        BlockPos at = helper.absolutePos(AT);
        for (Direction asked : Direction.values()) {
            helper.assertTrue(helper.getLevel().getSignal(at, asked) == 0,
                    "a hundred and twenty eight bit word holds no redstone, " + asked.getName()
                            + " reads " + helper.getLevel().getSignal(at, asked));
        }
        helper.assertTrue(cable.getValue().intValue() == 0x1F2E3D4C,
                "while the bus still holds the whole word, got "
                        + Integer.toHexString(cable.getValue().intValue()));
        helper.succeed();
    }

    /**
     * The wide bus turns wherever the player routes it and needs no junction box to do it: a box is for
     * splitting a bus and for changing widths, not for corners. An L of three cables has to carry one word
     * around the turn.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void theWideBusBendsWithoutABox(GameTestHelper helper) {
        helper.assertTrue(CableType.HIGH_THROUGHPUT.freeRouting,
                "the data bus has to be allowed to turn and split, which is what the placement rule reads");
        cable(helper, AT, CableType.HIGH_THROUGHPUT);
        cable(helper, AT.east(), CableType.HIGH_THROUGHPUT);
        CableBlockEntity round = cable(helper, AT.east().north(), CableType.HIGH_THROUGHPUT);
        repeater(helper, AT.west(), Direction.EAST);
        helper.setBlock(AT.west(2), Blocks.REDSTONE_BLOCK);

        helper.startSequence().thenExecuteAfter(10, () -> {
            helper.assertTrue(round.getValue().intValue() == 15,
                    "a word has to come round the corner with no box in it, got " + round.getValue());
            helper.succeed();
        });
    }

    /**
     * The call Short Circuit actually makes, from the position one of its circuits would stand in - at the
     * open end of a run, which is where a wire hands power over. The seam is ours to hold either way, so the
     * driven level is asserted in every build; with {@code ./gradlew runGameTestServer -PwithShortCircuit} the
     * mod is really loaded, and its circuit block goes down at the end to show both mods sit in one level and
     * that reading us does not write us.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void whatShortCircuitAsksForIsOurSignal(GameTestHelper helper) {
        CableBlockEntity cable = cable(helper, AT, CableType.LOSSY_4);
        repeater(helper, AT.east(), Direction.WEST);
        helper.setBlock(AT.east(2), Blocks.REDSTONE_BLOCK);
        BlockPos at = helper.absolutePos(AT);

        helper.startSequence().thenExecuteAfter(10, () -> {
            helper.assertTrue(helper.getLevel().getSignal(at, Direction.EAST) == 15,
                    "the open end of a driven run answers the vanilla query, got "
                            + helper.getLevel().getSignal(at, Direction.EAST));
            if (!net.neoforged.fml.ModList.get().isLoaded("short_circuit")) {
                helper.succeed();
                return;
            }
            net.minecraft.world.level.block.Block circuit =
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                                    "short_circuit", "circuit"));
            helper.assertTrue(circuit != Blocks.AIR, "Short Circuit's circuit block resolves by that id");
            helper.setBlock(AT.west(), circuit);
            helper.startSequence().thenExecuteAfter(12, () -> {
                helper.assertTrue(helper.getLevel().getSignal(at, Direction.EAST) == 15,
                        "a circuit standing there still reads the signal, got "
                                + helper.getLevel().getSignal(at, Direction.EAST));
                helper.assertTrue(cable.getValue().intValue() == 15,
                        "and the repeater still owns the word, so nothing feeds back into the bus, got "
                                + cable.getValue());
                helper.succeed();
            });
        });
    }

    /**
     * The crossing itself, as a wide word leaving in slices: a box reads the hundred and twenty eight bit bus
     * in on one face and publishes four bits at a time on the other five, each at its own offset. The data bus
     * carries no redstone of its own, so this is the shape a mod that speaks plain levels has to be wired
     * into. Asserted on the block state, which is the box's own answer without vanilla's dust-like maximum
     * over the neighbours.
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

    /**
     * The rule that replaced the old one: a plain source is an input. Only a plain source, though - a cable that
     * took its word from another cable's shown strength would let two runs drive each other and the decay maths
     * would stop describing anything, so another cable never counts as a driver.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void onlyPlainSourcesFeedACable(GameTestHelper helper) {
        CableBlockEntity fed = cable(helper, AT, CableType.LOSSLESS_4);
        helper.setBlock(AT.west(), Blocks.REDSTONE_BLOCK);
        CableBlockEntity lonely = cable(helper, new BlockPos(6, 1, 6), CableType.LOSSLESS_4);

        helper.startSequence().thenExecuteAfter(10, () -> {
            helper.assertTrue(fed.getValue().signum() > 0,
                    "a redstone block beside the run feeds it, got " + fed.getValue());
            helper.assertTrue(lonely.getValue().signum() == 0,
                    "while a run with nothing driving it stays at zero, got " + lonely.getValue());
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

    /**
     * A cut face is a real stop, not a decoration: a low bit cable whose input face has been cut with the wrench
     * lets nothing in, shows no stub, and keeps the cut across a save. A wide run has no faces to cut, because it
     * does not join anything on its sides in the first place.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 400)
    public static void aCutFaceStopsTheRunBothWays(GameTestHelper helper) {
        BlockPos at = new BlockPos(2, 1, 7);
        CableBlockEntity cable = cable(helper, at, CableType.LOSSY_4);
        helper.setBlock(at.west(), Blocks.REDSTONE_BLOCK);

        helper.startSequence().thenExecuteAfter(6, () -> {
            helper.assertTrue(cable.getValue().signum() > 0, "the block feeds the run, got " + cable.getValue());
            helper.assertTrue(helper.getBlockState(at).getValue(CableBlock.FACES[Direction.WEST.ordinal()]),
                    "and the run shows the stub");
            helper.assertTrue(cable.toggleCut(Direction.WEST), "the face can be cut");
            helper.assertTrue(cable.saveWithoutMetadata(helper.getLevel().registryAccess())
                            .getInt("CutMask") != 0,
                    "and the cut has to be written down");
        }).thenExecuteAfter(6, () -> {
            helper.assertTrue(cable.getValue().signum() == 0,
                    "a cut face stops the input, got " + cable.getValue());
            helper.assertTrue(!helper.getBlockState(at).getValue(CableBlock.FACES[Direction.WEST.ordinal()]),
                    "and the stub is gone with it");
            helper.assertTrue(!cable.toggleCut(Direction.WEST), "the cut can be taken back");
        }).thenExecuteAfter(6, () -> {
            helper.assertTrue(cable.getValue().signum() > 0,
                    "and the run comes back, got " + cable.getValue());
            CableBlockEntity wide = cable(helper, new BlockPos(6, 1, 7), CableType.LOSSY_8);
            helper.assertTrue(!wide.toggleCut(Direction.NORTH), "a wide run has no faces to cut");
            helper.succeed();
        });
    }

    /**
     * A run laid before its driver has to pick that driver up when it arrives. The resolver is event driven - it
     * only re-reads a run when the network says something changed - so a neighbour appearing has to wake it,
     * otherwise the cable shows zero until some unrelated event happens to do the waking.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 400)
    public static void aSourcePlacedLaterStillFeedsTheRun(GameTestHelper helper) {
        BlockPos at = new BlockPos(2, 1, 8);
        CableBlockEntity cable = cable(helper, at, CableType.LOSSY_4);

        helper.startSequence().thenExecuteAfter(6, () -> {
            helper.assertTrue(cable.getValue().signum() == 0,
                    "with nothing driving it the run is quiet, got " + cable.getValue());
            long before = CableNetwork.epochOf(helper.getLevel());
            helper.setBlock(at.west(), Blocks.REDSTONE_BLOCK);
            // The wake has to be immediate: a neighbour appearing is itself the signal to re-read the run.
            helper.assertTrue(CableNetwork.epochOf(helper.getLevel()) > before,
                    "placing a driver has to wake the resolver, epoch stayed at " + before);
        }).thenExecuteAfter(6, () -> {
            helper.assertTrue(cable.getValue().signum() > 0,
                    "the block that arrived later still has to feed it, got " + cable.getValue());
            helper.succeed();
        });
    }

    /**
     * A plain redstone line drives a redstone cable, and it fills every lane: an eight bit lossy cable is
     * physically two redstone lines, so a strength arriving at one end has to appear on both of them. A lossless
     * run has nothing to decay, so any signal at all arrives as full strength, and the data bus is not a redstone
     * line and takes nothing.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void plainRedstoneFillsEveryLane(GameTestHelper helper) {
        BlockPos source = new BlockPos(1, 1, 2);
        helper.setBlock(source, Blocks.REDSTONE_BLOCK);
        for (int step = 1; step <= 3; step++) {
            helper.setBlock(source.east(step).below(), Blocks.STONE);
            helper.setBlock(source.east(step), Blocks.REDSTONE_WIRE);
        }
        CableBlockEntity lossy = cable(helper, source.east(4), CableType.LOSSY_8);

        BlockPos plain = new BlockPos(1, 1, 6);
        helper.setBlock(plain.west(), Blocks.REDSTONE_BLOCK);
        CableBlockEntity lossless = cable(helper, plain, CableType.LOSSLESS_8);

        BlockPos bus = new BlockPos(6, 1, 6);
        helper.setBlock(bus.west(), Blocks.REDSTONE_BLOCK);
        CableBlockEntity data = cable(helper, bus, CableType.HIGH_THROUGHPUT);

        helper.startSequence().thenExecuteAfter(10, () -> {
            int strength = helper.getLevel().getSignal(helper.absolutePos(source.east(3)), Direction.EAST);
            helper.assertTrue(strength > 0 && strength < 15,
                    "the dust run has to deliver a decayed strength, got " + strength);
            int expected = strength | (strength << 4);
            helper.assertTrue(lossy.getValue().intValue() == expected,
                    "both lanes of an eight bit run have to carry the strength that arrived, expected "
                            + Integer.toHexString(expected) + " got "
                            + Integer.toHexString(lossy.getValue().intValue()));
            helper.assertTrue(lossless.getValue().signum() > 0,
                    "a lossless run takes the signal at full strength, got " + lossless.getValue());
            helper.assertTrue(data.getValue().signum() == 0,
                    "the data bus is not a redstone line and takes nothing, got " + data.getValue());
            helper.succeed();
        });
    }

    /**
     * The three families dress for their width. A low bit redstone cable grows a stub toward whatever it is wired
     * to, including an ordinary lever, block or lamp; a wide redstone run is one bar with an axis and no stubs at
     * all, because it does not turn; and the data bus is a transmitter again, with its own skin.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void cableFamiliesDressForTheirWidth(GameTestHelper helper) {
        BlockPos low = new BlockPos(1, 1, 1);
        cable(helper, low, CableType.LOSSY_4);
        helper.setBlock(low.west(), Blocks.REDSTONE_BLOCK);
        helper.setBlock(low.north(), Blocks.REDSTONE_LAMP);

        BlockPos wide = new BlockPos(4, 1, 1);
        cable(helper, wide, CableType.LOSSY_8);
        cable(helper, wide.east(), CableType.LOSSY_8);
        helper.setBlock(wide.north(), Blocks.REDSTONE_BLOCK);

        BlockPos bus = new BlockPos(2, 1, 5);
        cable(helper, bus, CableType.HIGH_THROUGHPUT);
        helper.setBlock(bus.west(), LogicBlockMod.CABLE_BOX.get());

        helper.startSequence().thenExecuteAfter(6, () -> {
            BlockState lowState = helper.getBlockState(low);
            helper.assertTrue(lowState.getValue(CableBlock.KIND) == CableBlock.Kind.LOW,
                    "a four bit cable is a low bit transmitter, got " + lowState.getValue(CableBlock.KIND));
            helper.assertTrue(lowState.getValue(CableBlock.FACES[Direction.WEST.ordinal()]),
                    "and it shows a stub toward the block it is wired to");
            helper.assertTrue(lowState.getValue(CableBlock.FACES[Direction.NORTH.ordinal()]),
                    "and toward a lamp, which is a device rather than a source");

            BlockState wideState = helper.getBlockState(wide);
            helper.assertTrue(wideState.getValue(CableBlock.KIND) == CableBlock.Kind.HIGH,
                    "an eight bit cable is a wide run, got " + wideState.getValue(CableBlock.KIND));
            helper.assertTrue(wideState.getValue(CableBlock.AXIS) == Direction.Axis.X,
                    "lying along the way its neighbour sits, got " + wideState.getValue(CableBlock.AXIS));
            for (Direction face : Direction.values()) {
                helper.assertTrue(!wideState.getValue(CableBlock.FACES[face.ordinal()]),
                        "a wide run has no stubs, but " + face.getName() + " is flagged");
            }

            BlockState busState = helper.getBlockState(bus);
            helper.assertTrue(busState.getValue(CableBlock.KIND) == CableBlock.Kind.DATA,
                    "the data bus has its own family, got " + busState.getValue(CableBlock.KIND));
            helper.assertTrue(busState.getValue(CableBlock.FACES[Direction.WEST.ordinal()]),
                    "and still grows a stub toward the box it feeds");
            helper.succeed();
        });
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
