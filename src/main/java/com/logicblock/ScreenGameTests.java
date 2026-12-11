package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The screen's sixty four bit pixel frames, counted rather than watched. */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class ScreenGameTests {
    private static final BlockPos POS = new BlockPos(2, 1, 2);

    /** No level, so nothing ticks the panel between frames: each apply is exactly one bus word. */
    private static ScreenBlockEntity screen() {
        return new ScreenBlockEntity(POS, LogicBlockMod.SCREEN.get().defaultBlockState());
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void oneFramePaintsEightPixels(GameTestHelper helper) {
        ScreenBlockEntity screen = screen();
        int[] colours = {1, 2, 3, 4, 5, 6, 7, 8};
        screen.apply(ScreenBlockEntity.frame(3, 1, colours));

        for (int index = 0; index < 8; index++) {
            helper.assertTrue(screen.pixelAt(8 + index, 3) == colours[index],
                    "column " + (8 + index) + " of row 3 should be " + colours[index]
                            + ", got " + screen.pixelAt(8 + index, 3));
        }
        helper.assertTrue(screen.pixelAt(0, 3) == 0, "the other half of the row stays dark");
        helper.assertTrue(screen.pixelAt(7, 2) == 0, "other rows stay dark");
        helper.assertTrue(screen.framesPainted() == 1, "one frame counted");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void twoFramesFillARow(GameTestHelper helper) {
        ScreenBlockEntity screen = screen();
        screen.apply(ScreenBlockEntity.frame(7, 0, 9, 9, 9, 9, 0, 0, 0, 0));
        screen.apply(ScreenBlockEntity.frame(7, 1, 0, 0, 0, 0, 11, 11, 11, 11));

        int lit = 0;
        for (int column = 0; column < ScreenBlockEntity.SIDE; column++) {
            if (screen.pixelAt(column, 7) != 0) {
                lit++;
            }
        }
        helper.assertTrue(lit == 8, "four left plus four right, got " + lit);
        helper.assertTrue(screen.pixelAt(4, 7) == 0 && screen.pixelAt(8, 7) == 0,
                "the dark columns of each half stay dark");
        helper.assertTrue(screen.pixelAt(12, 7) == 11, "the right half paints its own four");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void anIdleWordDoesNotDisturbThePanel(GameTestHelper helper) {
        ScreenBlockEntity screen = screen();
        screen.apply(ScreenBlockEntity.frame(0, 0, 5, 5, 5, 5, 5, 5, 5, 5));
        screen.apply(BigInteger.ZERO);
        helper.assertTrue(screen.pixelAt(0, 0) == 5, "a zero word is not a clear command");
        helper.assertTrue(screen.isLit(), "and the panel is reported lit");

        screen.apply(ScreenBlockEntity.clearFrame());
        helper.assertTrue(!screen.isLit(), "the clear op blanks it");
        helper.assertTrue(screen.pixelAt(0, 0) == 0, "every pixel gone");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void thirtyTwoFramesCoverTheWholePanel(GameTestHelper helper) {
        ScreenBlockEntity screen = screen();
        for (int row = 0; row < ScreenBlockEntity.SIDE; row++) {
            for (int half = 0; half < 2; half++) {
                screen.apply(ScreenBlockEntity.frame(row, half, 6, 6, 6, 6, 6, 6, 6, 6));
            }
        }
        helper.assertTrue(screen.framesPainted() == 32, "a full refresh is thirty two frames, got "
                + screen.framesPainted());
        int dark = 0;
        for (int index = 0; index < ScreenBlockEntity.PIXELS; index++) {
            if (screen.pixel(index) == 0) {
                dark++;
            }
        }
        helper.assertTrue(dark == 0, "nothing left unlit: " + dark);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void thePictureSurvivesASave(GameTestHelper helper) {
        ScreenBlockEntity screen = screen();
        screen.apply(ScreenBlockEntity.frame(11, 0, 12, 13, 14, 15, 1, 2, 3, 4));
        screen.cycleInputFace();
        screen.cycleDisplayFace();

        CompoundTag saved = new CompoundTag();
        screen.saveAdditional(saved, helper.getLevel().registryAccess());

        ScreenBlockEntity reloaded = screen();
        reloaded.loadAdditional(saved, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.pixelAt(0, 11) == 12 && reloaded.pixelAt(7, 11) == 4,
                "the picture must survive the round trip");
        helper.assertTrue(reloaded.inputFace() == screen.inputFace(), "and so must the bus face");
        helper.assertTrue(reloaded.displayFace() == screen.displayFace(), "and the display face");
        helper.assertTrue(reloaded.framesPainted() == screen.framesPainted(), "and the frame count");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void coloursWrapIntoThePalette(GameTestHelper helper) {
        ScreenBlockEntity screen = screen();
        screen.apply(ScreenBlockEntity.frame(0, 0, 0, 15, 16, 31, 99, -1, 5, 7));
        helper.assertTrue(screen.pixelAt(0, 0) == 0, "zero stays dark");
        helper.assertTrue(screen.pixelAt(2, 0) == 0, "sixteen keeps only its low nibble");
        helper.assertTrue(screen.pixelAt(3, 0) == 15, "fifteen is the brightest");
        helper.assertTrue(screen.pixelAt(5, 0) == 15, "a negative index is masked, not wrapped");
        helper.assertTrue(screen.pixelAt(4, 0) == 3, "ninety nine is three on four bits");
        helper.assertTrue(ScreenPalette.rgb(0) == 0x000000, "index zero is black");
        helper.assertTrue(ScreenPalette.rgb(15) == 0xFFFFFF, "index fifteen is white");
        helper.assertTrue(ScreenPalette.rgb(999) == 0xFFFFFF, "and an out of range index clamps");
        helper.succeed();
    }
    /**
     * Which way a panel looks has to be in the block state, not only on the entity: the model can only read the
     * state, and with the facing on the entity alone the plate stayed nailed to the north side while the picture
     * turned elsewhere. This also pins that a screen is a thin panel and a keyboard is a flat deck.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void thePanelPointsWhereTheStateSays(GameTestHelper helper) {
        BlockPos at = new BlockPos(2, 1, 2);
        helper.setBlock(at, LogicBlockMod.SCREEN.get());
        ScreenBlockEntity screen = helper.getBlockEntity(at);
        helper.assertTrue(helper.getBlockState(at).getValue(ScreenBlock.FACING) == Direction.NORTH,
                "a placed panel looks north until it is aimed, got "
                        + helper.getBlockState(at).getValue(ScreenBlock.FACING));
        helper.assertTrue(screen.displayFace() == Direction.NORTH,
                "and the entity agrees with the state it was placed with");

        screen.cycleDisplayFace();
        Direction turned = helper.getBlockState(at).getValue(ScreenBlock.FACING);
        helper.assertTrue(turned == Direction.SOUTH,
                "aiming it has to move the state the model reads, got " + turned);
        helper.assertTrue(screen.displayFace() == turned, "and the entity follows it, not the other way round");

        var shape = helper.getBlockState(at).getShape(helper.getLevel(), helper.absolutePos(at));
        // Two pixels of thickness along the axis it looks out of, and the whole face across the other two.
        double thickness = shape.max(turned.getAxis()) - shape.min(turned.getAxis());
        helper.assertTrue(turned.getAxis() == Direction.Axis.Z && thickness <= 0.25
                        && shape.max(Direction.Axis.X) - shape.min(Direction.Axis.X) >= 0.99
                        && shape.max(Direction.Axis.Y) - shape.min(Direction.Axis.Y) >= 0.99,
                "a panel is two pixels thick against the face it looks out of, got " + shape.bounds());

        BlockPos keys = new BlockPos(6, 1, 2);
        helper.setBlock(keys, LogicBlockMod.KEYBOARD.get());
        var deck = helper.getBlockState(keys).getShape(helper.getLevel(), helper.absolutePos(keys));
        helper.assertTrue(deck.max(Direction.Axis.Y) <= 0.25,
                "a keyboard lies flat on the desk, got " + deck.bounds());
        helper.succeed();
    }

}
