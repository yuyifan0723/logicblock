package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The remote half of the input output layer: binding, carrying a word across ten blocks, and keys.
 * Bindings are absolute, which is why the helper's relative coordinates are translated before they
 * reach a block entity.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class ControllerGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theOutputControllerReadsABoundMachineAcrossTheRoom(GameTestHelper helper) {
        // A bank with the controller three blocks east, so its east face points straight at it.
        helper.setBlock(HERE, LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(HERE);
        helper.setBlock(HERE.east(3), LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE.east(3));

        try {
            bank.debugWrite(0x40, 0x00C0FFEE);
        } catch (java.io.IOException e) {
            helper.fail("io problem: " + e);
            return;
        }
        bank.cycle(MemoryBankBlockEntity.command(MemoryBankBlockEntity.OPCODE_READ, 0x40, true, 0));
        for (int cycle = 0; cycle < 3; cycle++) {
            bank.cycle(MemoryBankBlockEntity.command(MemoryBankBlockEntity.OPCODE_NOP, 0, true, cycle));
        }
        helper.assertTrue(bank.outputWord().intValue() == 0x00C0FFEE,
                "the bank should answer first, got " + bank.outputWord());

        BigInteger read = controller.debugPull(helper.absolutePos(HERE));
        helper.assertTrue(read.intValue() == 0x00C0FFEE,
                "three blocks away the controller must see the same word, got " + read);
        helper.assertTrue(controller.isBound(), "the pull leaves the binding in place");

        // The face pointing back at the source stays silent so the two never feed each other.
        helper.assertTrue(controller.emittedValueForFace(Direction.WEST.ordinal(), 64) == null,
                "the face toward the source must stay quiet");
        BigInteger east = controller.emittedValueForFace(Direction.EAST.ordinal(), 64);
        helper.assertTrue(east != null && east.intValue() == 0x00C0FFEE, "other faces emit, got " + east);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void bindingsRefuseAnythingTooFarAway(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        helper.setBlock(HERE.north(12), Blocks.IRON_BLOCK);
        helper.setBlock(HERE.south(2), Blocks.IRON_BLOCK);
        BlockPos far = helper.absolutePos(HERE.north(12));
        BlockPos near = helper.absolutePos(HERE.south(2));

        helper.assertTrue(!controller.bind(far), "twelve blocks is beyond the ten block range");
        helper.assertTrue(!controller.bind(helper.absolutePos(HERE)), "a controller cannot bind itself");
        helper.assertTrue(!controller.isBound(), "and stays unbound after a refusal");

        helper.assertTrue(controller.bindNearest(pos -> pos.equals(far) || pos.equals(near)),
                "the search must find a block inside range");
        helper.assertTrue(near.equals(controller.bound()), "and prefer the nearer one, got "
                + controller.bound());
        helper.assertTrue(controller.boundDistance()
                <= ControllerBlockEntity.RANGE * ControllerBlockEntity.RANGE,
                "the stored distance stays inside range, got " + controller.boundDistance());

        controller.clearBinding();
        helper.assertTrue(!controller.isBound(), "unbinding works");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theInputControllerFeedsARemoteScreen(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos screenHere = HERE.east(6);
        helper.setBlock(screenHere, LogicBlockMod.SCREEN.get());
        ScreenBlockEntity screen = helper.getBlockEntity(screenHere);

        BigInteger frame = ScreenBlockEntity.frame(4, 0, 1, 2, 3, 4, 5, 6, 7, 8);
        helper.assertTrue(controller.debugPush(helper.absolutePos(screenHere), frame),
                "a screen is a legal target");
        helper.assertTrue(screen.pixelAt(7, 4) == 8,
                "the remote write should land, got " + screen.pixelAt(7, 4));
        helper.assertTrue(controller.wordsDelivered() == 1, "one word delivered");

        controller.clearBinding();
        helper.assertTrue(!controller.debugPush(helper.absolutePos(HERE.north(30)), frame),
                "out of range must be refused");
        helper.assertTrue(!controller.isBound(), "and nothing gets bound by a refusal");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theInputControllerFeedsARemoteRegister(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos registerHere = HERE.above(4);
        helper.setBlock(registerHere, LogicBlockMod.SHIFT_REGISTER.get());
        ShiftRegisterBlockEntity register = helper.getBlockEntity(registerHere);

        controller.debugPush(helper.absolutePos(registerHere), ShiftRegisterBlockEntity.frame(
                ShiftRegisterBlockEntity.OP_WRITE, 6, 0, 0));
        controller.debugPush(helper.absolutePos(registerHere), BigInteger.valueOf(0x0000000012345678L));
        helper.assertTrue(register.slotValueOf(6) == 0x12345678L,
                "a remote write must reach the slot cache, got " + Long.toHexString(register.slotValueOf(6)));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theKeyboardHoldsOneKeyUntilReleased(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.KEYBOARD.get());
        KeyboardBlockEntity keyboard = helper.getBlockEntity(HERE);

        helper.assertTrue(keyboard.word().equals(BigInteger.ZERO), "nothing pressed, nothing sent");
        helper.assertTrue(keyboard.press('a'), "a key press is accepted");
        helper.assertTrue(keyboard.isHeld() && keyboard.lastCode() == 'a', "the code is remembered");
        helper.assertTrue(!keyboard.press('a'), "holding the same key is not a new edge");
        helper.assertTrue(keyboard.keysSent() == 1, "one edge counted, got " + keyboard.keysSent());

        BigInteger word = keyboard.word();
        helper.assertTrue(word.testBit(63), "the enable bit marks a live key");
        helper.assertTrue((word.intValue() & 0xFF) == 'a', "the low byte is the code, got " + word);
        BigInteger emitted = keyboard.emittedValueForFace(Direction.EAST.ordinal(), 64);
        helper.assertTrue(emitted != null && emitted.equals(word), "the output face carries the word");
        helper.assertTrue(keyboard.emittedValueForFace(Direction.WEST.ordinal(), 64) == null,
                "other faces stay quiet");
        helper.assertTrue(keyboard.getFaceStrength(Direction.EAST.ordinal()) == ('a' & 15),
                "plain redstone sees the low nibble");

        keyboard.press('b');
        helper.assertTrue(keyboard.lastCode() == 'b' && keyboard.keysSent() == 2, "a new key counts");
        keyboard.release();
        helper.assertTrue(!keyboard.isHeld() && keyboard.word().equals(BigInteger.ZERO),
                "releasing silences the keyboard");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void keysMapIntoEightBits(GameTestHelper helper) {
        helper.assertTrue(KeyboardBlockEntity.codeFor(0, 'Z') == 'Z', "printable keys keep their ASCII");
        helper.assertTrue(KeyboardBlockEntity.codeFor(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, -1) == 13,
                "enter maps to carriage return");
        helper.assertTrue(KeyboardBlockEntity.codeFor(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, -1) == 8,
                "backspace maps to eight");
        helper.assertTrue(KeyboardBlockEntity.codeFor(org.lwjgl.glfw.GLFW.GLFW_KEY_UP, -1) == 1,
                "the arrows get their own codes");
        helper.assertTrue(KeyboardBlockEntity.codeFor(org.lwjgl.glfw.GLFW.GLFW_KEY_F, -1) == 0,
                "an unmapped key sends nothing");
        helper.assertTrue(KeyboardBlockEntity.codeFor(0, 0xE9) == 0xE9, "high latin1 still fits a byte");
        helper.succeed();
    }
}
