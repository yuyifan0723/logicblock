package com.logicblock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The atlas, the text pipeline and the controller that owns a wall. Text is the case where the whole
 * point of segments shows: a machine writes bytes, and the panel shows a message without anyone
 * having to compute pixels.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class TextRenderGameTests {
    private static final BlockPos HERE = new BlockPos(1, 1, 1);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theAtlasHasRealGlyphsForAscii(GameTestHelper helper) {
        helper.assertTrue(GlyphAtlas.CELL > 0 && GlyphAtlas.LINE > 0, "cells are measured");
        helper.assertTrue(GlyphAtlas.covers('A') && GlyphAtlas.hasGlyph('A'), "letters are present");
        helper.assertTrue(GlyphAtlas.hasGlyph('8'), "digits are present");
        helper.assertTrue(!GlyphAtlas.hasGlyph(' '), "a space is blank by design");
        helper.assertTrue(!GlyphAtlas.covers(0x4E2D), "outside Latin-1 there is no glyph");
        helper.assertTrue(GlyphAtlas.covers(0xE9), "accented latin is covered");

        // A letter must have ink in more than one row, or the atlas is just boxes.
        int rows = 0;
        for (int row = 0; row < GlyphAtlas.LINE; row++) {
            if (GlyphAtlas.row('H', row) != 0) {
                rows++;
            }
        }
        helper.assertTrue(rows >= 4, "H should span most of the cell, got " + rows + " rows");
        // The cell keeps a blank margin row, so ink is looked for below it rather than at row zero.
        int iRows = 0;
        for (int row = 1; row < GlyphAtlas.LINE; row++) {
            if (GlyphAtlas.row('I', row) != 0) {
                iRows++;
            }
        }
        helper.assertTrue(iRows >= 3, "I has ink down its stem, got " + iRows + " rows");
        helper.succeed();
    }

    private static int count(byte[] pixels) {
        int lit = 0;
        for (byte value : pixels) {
            if (value != 0) {
                lit++;
            }
        }
        return lit;
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void utf8AndAsciiBothDecode(GameTestHelper helper) {
        List<Integer> plain = TextRenderer.decodeUtf8("Hi!".getBytes(StandardCharsets.UTF_8));
        helper.assertTrue(plain.size() == 3 && plain.get(0) == 'H' && plain.get(2) == '!',
                "ascii passes through, got " + plain);

        List<Integer> accents = TextRenderer.decodeUtf8("é".getBytes(StandardCharsets.UTF_8));
        helper.assertTrue(accents.size() == 1 && accents.get(0) == 0xE9,
                "a two byte sequence becomes one code point, got " + accents);

        List<Integer> outside = TextRenderer.decodeUtf8("中".getBytes(StandardCharsets.UTF_8));
        helper.assertTrue(outside.size() == 1 && outside.get(0) == 0x4E2D,
                "three byte sequences decode even without a glyph, got " + outside);

        byte[] truncated = new byte[] {(byte) 0xC3};
        List<Integer> broken = TextRenderer.decodeUtf8(truncated);
        helper.assertTrue(broken.size() == 1 && broken.get(0) == '?',
                "a cut sequence shows rather than vanishing, got " + broken);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void drawnTextAppearsAsPaletteInk(GameTestHelper helper) {
        byte[] wall = new byte[64 * 64];
        byte[] stream = "OK".getBytes(StandardCharsets.UTF_8);
        int cells = TextRenderer.draw(wall, 64, 64, 0, 0, 1, 15, stream, 0, stream.length,
                TextRenderer.NO_WRAP);
        helper.assertTrue(cells == 2, "two characters placed, got " + cells);

        int lit = 0;
        for (byte value : wall) {
            if (value != 0) {
                lit++;
            }
        }
        helper.assertTrue(lit > 8, "the glyphs really put pixels down, got " + lit);
        helper.assertTrue(wall[0] == 0, "the left bearing stays clean");

        // Scale two doubles the ink and the advance, which is the readable font size control.
        byte[] big = new byte[64 * 64];
        TextRenderer.draw(big, 64, 64, 0, 0, 2, 7, stream, 0, stream.length, TextRenderer.NO_WRAP);
        int bigLit = 0;
        for (byte value : big) {
            if (value != 0) {
                bigLit++;
            }
        }
        helper.assertTrue(bigLit > lit * 2, "scale two roughly quadruples the ink, got "
                + bigLit + " against " + lit);
        helper.assertTrue(TextRenderer.columnsFor(64, 1) > TextRenderer.columnsFor(64, 2),
                "a larger font fits fewer columns");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void newlinesWrappingAndColourAreHonoured(GameTestHelper helper) {
        byte[] wall = new byte[32 * 32];
        byte[] stream = "A\nB".getBytes(StandardCharsets.UTF_8);
        TextRenderer.draw(wall, 32, 32, 0, 0, 1, 3, stream, 0, stream.length, TextRenderer.NO_WRAP);
        int firstLineInk = 0;
        int secondLineInk = 0;
        for (int row = 0; row < GlyphAtlas.LINE; row++) {
            for (int column = 0; column < 32; column++) {
                if (wall[row * 32 + column] != 0) {
                    firstLineInk++;
                }
                if (wall[(GlyphAtlas.LINE + row) * 32 + column] != 0) {
                    secondLineInk++;
                }
            }
        }
        helper.assertTrue(firstLineInk > 0 && secondLineInk > 0,
                "the second letter starts a new line: " + firstLineInk + "/" + secondLineInk);
        boolean secondLineAtMargin = false;
        for (int row = 0; row < GlyphAtlas.LINE; row++) {
            for (int column = 0; column < GlyphAtlas.CELL; column++) {
                if (wall[(GlyphAtlas.LINE + row) * 32 + column] != 0) {
                    secondLineAtMargin = true;
                }
            }
        }
        helper.assertTrue(secondLineAtMargin, "and it starts again at the left margin");

        byte[] coloured = new byte[32 * 32];
        TextRenderer.draw(coloured, 32, 32, 0, 0, 1, 11, stream, 0, 1, TextRenderer.NO_WRAP);
        boolean sawColour = false;
        for (byte value : coloured) {
            if ((value & 0xFF) == 11) {
                sawColour = true;
            }
        }
        helper.assertTrue(sawColour, "the chosen palette index is what gets written");

        byte[] wrapped = new byte[32 * 32];
        byte[] longStream = "AAAA".getBytes(StandardCharsets.UTF_8);
        TextRenderer.draw(wrapped, 32, 32, 0, 0, 1, 15, longStream, 0, longStream.length, 2);
        int below = 0;
        for (int index = GlyphAtlas.LINE * 32 * 1; index < wrapped.length; index++) {
            if (wrapped[index] != 0) {
                below++;
            }
        }
        helper.assertTrue(below > 0, "a wrap width pushes the third letter onto row two");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theControllerOwnsTheWallAndFeedsItsPanels(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos panelOne = HERE.north(2);
        BlockPos panelTwo = HERE.north(2).east();
        helper.setBlock(panelOne, LogicBlockMod.SCREEN.get());
        helper.setBlock(panelTwo, LogicBlockMod.SCREEN.get());
        ScreenBlockEntity left = helper.getBlockEntity(panelOne);
        ScreenBlockEntity right = helper.getBlockEntity(panelTwo);

        UUID bank = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(bank, 4096)) {
            byte[] text = "HELP!!MATE".getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < text.length; i++) {
                store.writeByte(i, text[i]);
            }
            store.flush();

            List<Segment> segments = List.of(
                    new Segment(Segment.KIND_MEMORY, bank.toString(), 0, 64));
            controller.bindDisplay(segments, Framebuffer.Format.TEXT, 0L, 2, 1, 1, 15, 1);
            helper.assertTrue(controller.hasDisplay(), "the controller now owns a wall");
            // A controller takes only as many panels as the wall has tiles, nearest first, so a panel
            // belonging to a neighbour's wall cannot be pulled into this one and shuffle the slices.
            helper.assertTrue(controller.attachScreens() == 2,
                    "the wall takes exactly its two tiles, got " + controller.screens());
            helper.assertTrue(controller.screens().contains(helper.absolutePos(panelOne))
                            && controller.screens().contains(helper.absolutePos(panelTwo)),
                    "and they are the two panels placed here, got " + controller.screens());

            controller.pushFrames(helper.getLevel());
            helper.assertTrue(left.isLit(), "the left panel has ink");
            helper.assertTrue(right.isLit(), "and so has the right one");
            helper.assertTrue(controller.framesPushed() == 1, "one push counted");

            // Different tiles of one message: the second panel must not show the first slice.
            boolean differs = false;
            for (int i = 0; i < left.pixels().length; i++) {
                if (left.pixels()[i] != right.pixels()[i]) {
                    differs = true;
                    break;
                }
            }
            helper.assertTrue(differs, "each panel shows its own part of the wall");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            MemoryStore.delete(bank);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theWallBindingSurvivesASave(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
        OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        UUID bank = UUID.randomUUID();
        controller.bindDisplay(List.of(new Segment(Segment.KIND_MEMORY, bank.toString(), 8, 32)),
                Framebuffer.Format.RGB565, 4L, 3, 2, 2, 9, 6);
        helper.setBlock(HERE.north(), LogicBlockMod.SCREEN.get());
        controller.attachScreens();

        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        controller.saveAdditional(tag, helper.getLevel().registryAccess());

        OutputControllerBlockEntity reloaded = new OutputControllerBlockEntity(
                helper.absolutePos(HERE), LogicBlockMod.OUTPUT_CONTROLLER.get().defaultBlockState());
        reloaded.loadAdditional(tag, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.hasDisplay(), "the display binding reloads");
        helper.assertTrue(reloaded.format() == Framebuffer.Format.RGB565, "with its format");
        helper.assertTrue(reloaded.tilesWide() == 3 && reloaded.tilesHigh() == 2, "and its size");
        helper.assertTrue(reloaded.textScale() == 2 && reloaded.textColour() == 9, "and the text style");
        helper.assertTrue(reloaded.segments().size() == 1, "one segment");
        Segment segment = reloaded.segments().get(0);
        helper.assertTrue(segment.offset() == 8 && segment.length() == 32
                        && segment.id().equals(bank.toString()),
                "the region survives, got " + segment);
        helper.assertTrue(reloaded.screens().size() == 1,
                "and so does the panel list, got " + reloaded.screens() + " not "
                        + helper.absolutePos(HERE.north()));
        helper.succeed();
    }
}
