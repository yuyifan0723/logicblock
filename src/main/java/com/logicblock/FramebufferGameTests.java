package com.logicblock;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Framebuffer arithmetic and the tiled read. A wall has to divide one image among several panels
 * without any of them talking to each other, so the offsets and the stride are worth pinning down
 * before anything is drawn.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class FramebufferGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    private static Segment memory(UUID bank, long offset, int length) {
        return new Segment(Segment.KIND_MEMORY, bank.toString(), offset, length);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void formatsSizeTheImageCorrectly(GameTestHelper helper) {
        helper.assertTrue(Framebuffer.bytesPerPixel(Framebuffer.Format.INDEX4) == 1,
                "indexed mode is a byte per pixel");
        helper.assertTrue(Framebuffer.bytesPerPixel(Framebuffer.Format.RGB565) == 2,
                "true colour is two");
        helper.assertTrue(Framebuffer.rowStride(Framebuffer.Format.INDEX4, 4) == 64,
                "a four tile wall is sixty four bytes a row, got "
                        + Framebuffer.rowStride(Framebuffer.Format.INDEX4, 4));
        // Sixteen pixels a tile, four tiles wide is a sixty four pixel row, and sixty four rows.
        helper.assertTrue(Framebuffer.frameBytes(Framebuffer.Format.INDEX4, 4, 4) == 4096,
                "a four by four wall is four thousand and ninety six bytes, got "
                        + Framebuffer.frameBytes(Framebuffer.Format.INDEX4, 4, 4));
        helper.assertTrue(Framebuffer.frameBytes(Framebuffer.Format.RGB565, 4, 4) == 8192,
                "double that for true colour");
        // The number the design quoted: 16 by 16 by twenty four bits is 6144 bits a single panel.
        helper.assertTrue(Framebuffer.frameBytes(Framebuffer.Format.RGB565, 1, 1) * 8L >= 4096,
                "one panel is already thousands of bits");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void quantisingTrueColourPicksTheNearestEntry(GameTestHelper helper) {
        helper.assertTrue(Framebuffer.quantise(0x000000) == 0, "black is index zero");
        helper.assertTrue(Framebuffer.quantise(0xFFFFFF) == 15, "white is the brightest");
        helper.assertTrue(Framebuffer.quantise(0x040404) == 0, "near black stays black");
        helper.assertTrue(Framebuffer.quantise(0xFBFBFB) == 15, "near white stays white");
        // Round tripping a packed 565 value must not change which entry it maps to.
        int packed = 0xF800;
        helper.assertTrue(Framebuffer.toRgb565((byte) packed, (byte) (packed >>> 8)) == 0xFF0000,
                "five bits of red expand to a full byte of red, got "
                        + Integer.toHexString(Framebuffer.toRgb565((byte) packed, (byte) (packed >>> 8))));
        helper.assertTrue(Framebuffer.quantise(Framebuffer.toRgb565((byte) packed, (byte) (packed >>> 8)))
                        == Framebuffer.quantise(0xFF0000),
                "and quantises the same as the plain value");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void eachPanelSeesItsOwnTileOfTheWall(GameTestHelper helper) {
        UUID bank = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(bank, 4096)) {
            // Fill a four tile wide image: every tile writes its own index into every pixel.
            int stride = Framebuffer.rowStride(Framebuffer.Format.INDEX4, 4);
            for (int tileY = 0; tileY < 2; tileY++) {
                for (int tileX = 0; tileX < 4; tileX++) {
                    for (int row = 0; row < 16; row++) {
                        for (int column = 0; column < 16; column++) {
                            int at = tileY * 16 * stride + tileX * 16 + row * stride + column;
                            store.writeByte(at, tileX + 1);
                        }
                    }
                }
            }
            store.flush();

            List<Segment> segments = List.of(memory(bank, 0, 2048));
            for (int tileX = 0; tileX < 4; tileX++) {
                byte[] tile = Framebuffer.tile(segments, Framebuffer.Format.INDEX4, 0L, 4, tileX, 0);
                helper.assertTrue(tile.length == 256, "a tile is 256 indices");
                helper.assertTrue((tile[0] & 0xFF) == tileX + 1,
                        "tile " + tileX + " reads its own column band, got " + (tile[0] & 0xFF));
                helper.assertTrue((tile[255] & 0xFF) == tileX + 1,
                        "and stays inside it to the last pixel");
            }
            // The second band of tiles was filled with its own column number, one based.
            byte[] lower = Framebuffer.tile(segments, Framebuffer.Format.INDEX4, 0L, 4, 0, 1);
            helper.assertTrue((lower[0] & 0xFF) == 1 && (lower[255] & 0xFF) == 1,
                    "row two tile zero reads its own band, got " + (lower[0] & 0xFF));
            byte[] outside = Framebuffer.tile(segments, Framebuffer.Format.INDEX4, 0L, 4, 0, 5);
            helper.assertTrue((outside[0] & 0xFF) == 0, "past the written image reads dark");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            MemoryStore.delete(bank);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aBoundScreenPullsItsFrameWithoutABus(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.SCREEN.get());
        ScreenBlockEntity screen = helper.getBlockEntity(HERE);
        helper.assertTrue(!screen.isBound(), "a fresh panel is driven by the bus");
        helper.assertTrue(!screen.isLit(), "and dark");

        UUID bank = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(bank, 4096)) {
            for (int i = 0; i < 256; i++) {
                store.writeByte(i, 7);
            }
            store.flush();

            screen.bindFramebuffer(List.of(memory(bank, 0, 256)), Framebuffer.Format.INDEX4,
                    0L, 1, 0, 0, 1);
            helper.assertTrue(screen.isBound(), "binding a segment makes it pull its own picture");
            screen.pullTile();
            helper.assertTrue(screen.pixelAt(0, 0) == 7 && screen.pixelAt(15, 15) == 7,
                    "the tile lands on the panel, got " + screen.pixelAt(0, 0));
            helper.assertTrue(screen.isLit(), "and the panel reports itself lit");
            helper.assertTrue(screen.framesPulled() == 1, "one frame pulled");

            // Binding nothing returns the panel to bus control and clears the picture.
            screen.clearFramebuffer();
            helper.assertTrue(!screen.isBound(), "unbinding works");
            helper.assertTrue(!screen.isLit(), "and the panel goes dark");
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        } finally {
            MemoryStore.delete(bank);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theBindingSurvivesASave(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.SCREEN.get());
        ScreenBlockEntity screen = helper.getBlockEntity(HERE);
        UUID bank = UUID.randomUUID();
        screen.bindFramebuffer(List.of(memory(bank, 64, 256)), Framebuffer.Format.RGB565,
                12L, 3, 1, 2, 10);

        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        screen.saveAdditional(tag, helper.getLevel().registryAccess());

        ScreenBlockEntity reloaded = new ScreenBlockEntity(helper.absolutePos(HERE),
                LogicBlockMod.SCREEN.get().defaultBlockState());
        reloaded.loadAdditional(tag, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.isBound(), "the binding reloads");
        helper.assertTrue(reloaded.format() == Framebuffer.Format.RGB565, "with its format");
        helper.assertTrue(reloaded.tilesWide() == 3 && reloaded.tileX() == 1 && reloaded.tileY() == 2,
                "and its place in the wall");
        helper.assertTrue(reloaded.segments().size() == 1, "one segment");
        Segment segment = reloaded.segments().get(0);
        helper.assertTrue(segment.offset() == 64 && segment.length() == 256,
                "with the region intact, got " + segment);
        helper.assertTrue(segment.id().equals(bank.toString()), "and the same device");
        helper.assertTrue(reloaded.refreshTicks() == 10, "and the refresh rate");
        helper.succeed();
    }
}
