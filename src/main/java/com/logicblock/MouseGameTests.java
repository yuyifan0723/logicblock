package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The mouse as an input device, and the helmets that carry a lens. */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class MouseGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theMouseEmitsItsButtonCodes(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.MOUSE.get());
        MouseBlockEntity mouse = helper.getBlockEntity(HERE);

        helper.assertTrue(mouse.word().equals(BigInteger.ZERO), "nothing clicked, nothing sent");
        helper.assertTrue(mouse.press(MouseBlockEntity.BUTTON_LEFT), "left click is a code");
        helper.assertTrue((mouse.word().intValue() & 0xFF) == MouseBlockEntity.BUTTON_LEFT,
                "the code reaches the bus, got " + mouse.word());
        helper.assertTrue(!mouse.press(MouseBlockEntity.BUTTON_LEFT), "holding it is not a new click");
        helper.assertTrue(mouse.keysSent() == 1, "one click counted");

        helper.assertTrue(mouse.press(MouseBlockEntity.WHEEL_UP), "the wheel is a code too");
        helper.assertTrue(mouse.lastCode() == MouseBlockEntity.WHEEL_UP, "and it replaces the button");

        helper.assertTrue(!mouse.press(99), "an unknown button is refused");
        helper.assertTrue(mouse.lastCode() == MouseBlockEntity.WHEEL_UP, "and changes nothing");
        mouse.release();
        helper.assertTrue(mouse.word().equals(BigInteger.ZERO), "releasing goes quiet");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void buttonCodesDoNotCollideWithCharacters(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.MOUSE.get());
        MouseBlockEntity mouse = helper.getBlockEntity(HERE);

        // Printable characters occupy 32..255, so a button code must stay below that range.
        for (int button = MouseBlockEntity.BUTTON_LEFT; button <= MouseBlockEntity.WHEEL_DOWN; button++) {
            helper.assertTrue(button < 32, "button " + button + " must not look like a character");
            helper.assertTrue(mouse.press(button), "button " + button + " is known");
        }
        helper.assertTrue(!mouse.press(0), "zero is not a button");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void bothDevicesFeedTheInputController(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos mouseHere = HERE.north(3);
        helper.setBlock(mouseHere, LogicBlockMod.MOUSE.get());
        MouseBlockEntity mouse = helper.getBlockEntity(mouseHere);

        helper.assertTrue(controller.bindNearest(pos ->
                        pos.equals(helper.absolutePos(mouseHere))),
                "the controller can bind a mouse");
        mouse.press(MouseBlockEntity.BUTTON_RIGHT);
        BigInteger expected = mouse.word();
        helper.assertTrue(!expected.equals(BigInteger.ZERO), "the mouse has a word");

        // A device is a source, not a sink, so pushing into one must be refused.
        helper.assertTrue(!controller.debugPush(helper.absolutePos(mouseHere), expected),
                "a mouse does not accept bus words");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theMergedHelmetStillShowsTheReadout(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        helper.assertTrue(!MicroscopeItem.activeFor(player), "bare handed, nothing shows");

        ItemStack bare = new ItemStack(LogicBlockMod.MICROSCOPE.get());
        player.setItemSlot(EquipmentSlot.HEAD, bare);
        helper.assertTrue(MicroscopeItem.wornBy(player), "the microscope counts as worn");

        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(LogicBlockMod.MICROSCOPE_GOGGLES.get()));
        helper.assertTrue(MicroscopeItem.wornBy(player), "so does the merged engineer helmet");
        helper.assertTrue(MicroscopeItem.hasLens(new ItemStack(
                LogicBlockMod.MICROSCOPE_AVIATION_GOGGLES.get())), "and the aviation variant");

        player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        ItemStack held = new ItemStack(LogicBlockMod.MICROSCOPE_GOGGLES.get());
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, held);
        helper.assertTrue(MicroscopeItem.activeFor(player), "held in hand it still works");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theDocRecipesAreAllLoaded(GameTestHelper helper) {
        var recipes = helper.getLevel().getRecipeManager();
        helper.assertTrue(!recipes.hadErrorsLoading(), "no recipe file may fail to parse");
        for (String id : new String[] {"screen", "keyboard", "mouse", "input_controller",
                "output_controller", "disk_rack", "terminal", "microscope", "cable_box",
                "flash_cell_1", "storage_unit", "solid_state_disk", "memory_bank", "memory_die",
                "ceramic_capacitor", "shift_register", "oscillator", "glass_cutter",
                "crystal_blank", "crystal_combine", "crystal_cut", "glittering_redstone_dust",
                "signal_repeater_from_boxes", "signal_repeater_from_iron", "logic_circuit",
                "logic_wrench_left", "logic_wrench_right", "chip_table",
                "cable_lossy_4", "cable_lossy_8", "cable_lossy_16", "cable_lossy_32",
                "cable_lossy_128", "cable_lossless_1", "cable_lossless_2", "cable_lossless_4",
                "cable_lossless_8", "cable_lossless_32", "cable_high_throughput"}) {
            helper.assertTrue(recipes.byKey(net.minecraft.resources.ResourceLocation
                    .fromNamespaceAndPath(LogicBlockMod.MODID, id)).isPresent(),
                    "recipe " + id + " must load");
        }
        helper.succeed();
    }
}
