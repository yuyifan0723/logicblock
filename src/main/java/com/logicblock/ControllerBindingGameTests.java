package com.logicblock;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The two click gesture, held on the server: pick a controller up, point at machines, put it back down. These
 * legs are the difference between "a click bound something" and "a click bound the right thing, more than once,
 * and stopped when the player said stop" - which is what a player actually judges when a link lands on the wrong
 * rack and nothing says so.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class ControllerBindingGameTests {
    private static final BlockPos CONTROLLER = new BlockPos(2, 1, 2);
    private static final BlockPos FIRST = new BlockPos(4, 1, 2);
    private static final BlockPos SECOND = new BlockPos(6, 1, 2);
    private static final BlockPos STRAY = new BlockPos(8, 1, 2);

    /** A player who cannot receive chat still deserves the gesture, so the reporting goes to this instead. */
    private static final class Recorder implements ControllerBinding.Sink {
        private int spoken;
        @Nullable
        private BlockPos anchored;

        @Override
        public void say(Component message) {
            spoken++;
        }

        @Override
        public void anchor(@Nullable BlockPos controller) {
            anchored = controller;
        }
    }

    /** The gesture happens in the world, so a test has to hand it world coordinates, not structure ones. */
    private static BlockPos abs(GameTestHelper helper, BlockPos at) {
        return helper.absolutePos(at);
    }

    private static void rig(GameTestHelper helper) {
        helper.setBlock(CONTROLLER, LogicBlockMod.INPUT_CONTROLLER.get());
        helper.setBlock(FIRST, LogicBlockMod.MEMORY_BANK.get());
        helper.setBlock(SECOND, LogicBlockMod.MEMORY_BANK.get());
        helper.setBlock(STRAY, net.minecraft.world.level.block.Blocks.STONE);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aLinkTakesTwoClicksAndThenChains(GameTestHelper helper) {
        rig(helper);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var level = helper.getLevel();
        var log = new Recorder();

        helper.assertTrue(!ControllerBinding.isLinking(player), "nobody is laying a link to start with");
        helper.assertTrue(!ControllerBinding.click(level, player, abs(helper, FIRST), log),
                "and pointing at a machine without a picked up controller is just mining");
        InputControllerBlockEntity controller = helper.getBlockEntity(CONTROLLER);
        helper.assertTrue(controller.bindings().isEmpty(), "which binds nothing, got " + controller.bindings());

        helper.assertTrue(ControllerBinding.click(level, player, abs(helper, CONTROLLER), log), "picking it up works");
        helper.assertTrue(ControllerBinding.isLinking(player), "and the link is open");
        helper.assertTrue(log.anchored != null && log.anchored.equals(helper.absolutePos(CONTROLLER)),
                "the client is told which controller is being held, got " + log.anchored);
        helper.assertTrue(log.spoken > 0, "and the player is told what just happened");

        ControllerBinding.click(level, player, abs(helper, FIRST), log);
        ControllerBinding.click(level, player, abs(helper, SECOND), log);
        List<BlockPos> bound = controller.bindings();
        helper.assertTrue(bound.contains(helper.absolutePos(FIRST)) && bound.contains(helper.absolutePos(SECOND)),
                "an input controller keeps every machine it was pointed at, got " + bound);
        helper.assertTrue(controller.captureTarget().size() == 2,
                "and captures into both storages, got " + controller.captureTarget().size());

        helper.assertTrue(ControllerBinding.click(level, player, abs(helper, CONTROLLER), log),
                "clicking the controller again puts it down");
        helper.assertTrue(!ControllerBinding.isLinking(player), "and the link is closed");
        helper.assertTrue(log.anchored == null, "the client is told that too");
        int before = controller.bindings().size();
        helper.assertTrue(!ControllerBinding.click(level, player, STRAY, log),
                "so a later click on a machine is nobody's business");
        helper.assertTrue(controller.bindings().size() == before, "and binds nothing");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aLinkRefusesWhatIsNotADevice(GameTestHelper helper) {
        rig(helper);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var log = new Recorder();
        ControllerBinding.click(helper.getLevel(), player, abs(helper, CONTROLLER), log);
        InputControllerBlockEntity controller = helper.getBlockEntity(CONTROLLER);
        helper.assertTrue(ControllerBinding.click(helper.getLevel(), player, abs(helper, STRAY), log),
                "a click while linking is the link's to answer, so the stone is not broken");
        helper.assertTrue(controller.bindings().isEmpty(),
                "and a block that is not a device is not attached, got " + controller.bindings());
        helper.assertTrue(log.spoken > 0, "the player is told it was refused");

        // The same rule on the output side, which reaches it through the base class rather than the capture list.
        BlockPos out = new BlockPos(2, 1, 6);
        BlockPos stone = new BlockPos(4, 1, 6);
        BlockPos screen = new BlockPos(6, 1, 6);
        helper.setBlock(out, LogicBlockMod.OUTPUT_CONTROLLER.get());
        helper.setBlock(stone, net.minecraft.world.level.block.Blocks.STONE);
        helper.setBlock(screen, LogicBlockMod.SCREEN.get());
        var other = helper.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var second = new Recorder();
        ControllerBinding.click(helper.getLevel(), other, abs(helper, out), second);
        helper.assertTrue(ControllerBinding.click(helper.getLevel(), other, abs(helper, stone), second),
                "the output controller is holding the link too");
        OutputControllerBlockEntity driver = helper.getBlockEntity(out);
        helper.assertTrue(!driver.isBound(), "and a wall is not something it can drive");
        ControllerBinding.click(helper.getLevel(), other, abs(helper, screen), second);
        helper.assertTrue(helper.absolutePos(screen).equals(driver.bound()),
                "while a screen is, got " + driver.bound());
        helper.succeed();
    }

    /**
     * The other half of the design note: the devices a controller gathers from are its input, and what it puts
     * on the bus is whatever the operator says the gathered word means. Installing a circuit as the controller's
     * program has to change that word, which is the difference between a binding page and a machine you can
     * actually configure.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aLinkedControllerShapesWhatItPushesOut(GameTestHelper helper) {
        BlockPos at = new BlockPos(2, 1, 6);
        // A register is the sink this leg needs: the controller pushes its word into a BusSink.
        BlockPos bank = new BlockPos(4, 1, 6);
        helper.setBlock(at, LogicBlockMod.INPUT_CONTROLLER.get());
        helper.setBlock(bank, LogicBlockMod.SHIFT_REGISTER.get());
        InputControllerBlockEntity input = helper.getBlockEntity(at);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var log = new Recorder();

        ControllerBinding.click(helper.getLevel(), player, abs(helper, at), log);
        ControllerBinding.click(helper.getLevel(), player, abs(helper, bank), log);
        helper.assertTrue(input.bindings().contains(helper.absolutePos(bank)),
                "the bank has to be attached, got " + input.bindings());

        helper.assertTrue(input.debugPush(helper.absolutePos(bank), java.math.BigInteger.ZERO),
                "and the controller has to have a word to send");
        helper.assertTrue(input.emittedValueForFace(net.minecraft.core.Direction.EAST.ordinal(), 64)
                        .equals(java.math.BigInteger.ZERO),
                "unprogrammed, a zero word goes out as zero");

        CircuitDef inverter = CircuitDef.blank("Invert");
        CircuitDef.Node in = inverter.addNode("INPUT", "A", 0, 0, 3, 1);
        CircuitDef.Node gate = inverter.addNode("NOT", "N", 150, 0, 5, 1);
        CircuitDef.Node out = inverter.addNode("OUTPUT", "Y", 300, 0, 2, 1);
        inverter.connect(CircuitDef.End.of(in.id, "y", 0), CircuitDef.End.of(gate.id, "a", 0));
        inverter.connect(CircuitDef.End.of(gate.id, "y", 0), CircuitDef.End.of(out.id, "a", 0));
        inverter.refreshPorts();

        helper.assertTrue(!input.installProgram(net.minecraft.world.item.ItemStack.EMPTY),
                "an empty hand installs nothing");
        helper.assertTrue(input.installProgram(CircuitItem.create(inverter, new int[] {-1, -1, -1, -1, -1, -1})),
                "a held design installs");
        helper.assertTrue(!input.programLabel().equals("raw"), "and the panel reports it, got " + input.programLabel());
        helper.assertTrue(input.emittedValueForFace(net.minecraft.core.Direction.EAST.ordinal(), 64)
                        .equals(java.math.BigInteger.ONE),
                "so the zero word now leaves as the one the inverter asked for");

        input.clearProgram();
        helper.assertTrue(input.emittedValueForFace(net.minecraft.core.Direction.EAST.ordinal(), 64)
                        .equals(java.math.BigInteger.ZERO),
                "and unloading it puts the raw word back");
        helper.succeed();
    }

    /**
     * An idle link must not stay open forever: that is how a server ends up holding positions in chunks nobody
     * visits, and how a player ends up binding the next machine they happen to click.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void anIdleLinkClosesItself(GameTestHelper helper) {
        rig(helper);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var log = new Recorder();
        long previous = ControllerBinding.linkTimeoutMs;
        // A negative timeout means the link is already stale the moment it is created.
        ControllerBinding.linkTimeoutMs = -1_000L;
        try {
            ControllerBinding.click(helper.getLevel(), player, abs(helper, CONTROLLER), log);
            helper.assertTrue(!ControllerBinding.isLinking(player), "with no time on the clock the link is over");
            helper.assertTrue(ControllerBinding.openLinks() == 0,
                    "and nothing is left held, got " + ControllerBinding.openLinks());
        } finally {
            ControllerBinding.linkTimeoutMs = previous;
        }
        helper.assertTrue(ControllerBinding.click(helper.getLevel(), player, abs(helper, CONTROLLER), log),
                "with the real timeout the same click opens a link");
        ControllerBinding.cancel(player);
        helper.assertTrue(ControllerBinding.openLinks() == 0, "and cancelling closes it again");
        helper.succeed();
    }
}
