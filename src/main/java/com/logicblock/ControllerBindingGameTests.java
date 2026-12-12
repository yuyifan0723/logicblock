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
