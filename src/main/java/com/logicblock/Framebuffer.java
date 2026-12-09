package com.logicblock;

import java.util.List;

/**
 * Reading a picture out of shared storage, which is what lets screens be tiled into one large
 * display without any of them owning it.
 *
 * A framebuffer is a rectangle of pixels laid out row by row in a segment list, and a screen shows
 * the 16 by 16 tile at its own position in that rectangle. Only the rows it needs are read, so a
 * 64 by 64 wall costs four hundred bytes per screen per refresh rather than the whole image, and
 * whichever device holds each row is somebody else's problem.
 *
 * Two formats, both preset, because the design explicitly does not want players writing renderers.
 * Indexed nibbles are the cheap one: a byte per pixel and a sixteen colour palette, which is exactly
 * what a panel can show anyway. True colour is two bytes per pixel and gets quantised down, which
 * costs a little at the last step and saves the whole trip down a wide cable.
 */
public final class Framebuffer {
    public enum Format {
        /** A byte per pixel, low nibble being the palette index. */
        INDEX4,
        /** Two bytes per pixel, five six five, quantised down to the panel palette. */
        RGB565,
        /** UTF-8 text drawn from the built in atlas, which is the cheap way to show a message. */
        TEXT;

        public static Format byName(String name) {
            for (Format format : values()) {
                if (format.name().equalsIgnoreCase(name)) {
                    return format;
                }
            }
            return INDEX4;
        }
    }

    /** Pixels along one edge of a screen. */
    public static final int TILE = ScreenBlockEntity.SIDE;

    private Framebuffer() {
    }

    public static int bytesPerPixel(Format format) {
        return format == Format.RGB565 ? 2 : 1;
    }

    /** True for the formats that consume a byte stream rather than a pixel array. */
    public static boolean isText(Format format) {
        return format == Format.TEXT;
    }

    /** Bytes along one row of the whole wall. */
    public static int rowStride(Format format, int tilesWide) {
        return TILE * Math.max(1, tilesWide) * bytesPerPixel(format);
    }

    /** Bytes in the whole wall image. */
    public static int frameBytes(Format format, int tilesWide, int tilesHigh) {
        return rowStride(format, tilesWide) * TILE * Math.max(1, tilesHigh);
    }

    /**
     * The palette indices for one tile, taken from the image at {@code base} in the segment stream.
     * Pixels outside the bound segments read as zero, which draws dark rather than throwing.
     */
    public static byte[] tile(List<Segment> segments, Format format, long base, int tilesWide,
            int tileX, int tileY) {
        return tile(segments, format, base, tilesWide, tileX, tileY, 1, 1);
    }

    /**
     * The tile for one panel, with the text options applied when the format is text. Colour is a
     * palette index and scale multiplies each atlas pixel, so a two by two wall at scale one shows
     * a different amount of message than a single panel does.
     */
    public static byte[] tile(List<Segment> segments, Format format, long base, int tilesWide,
            int tileX, int tileY, int textScale, int textColour) {
        byte[] out = new byte[TILE * TILE];
        if (segments == null || segments.isEmpty()) {
            return out;
        }
        if (format == Format.TEXT) {
            // Text is drawn into the whole wall and then cut, so a message can cross panel borders.
            int wallTiles = Math.max(1, tilesWide) * Math.max(1, tileHeightHint(tilesWide));
            byte[] wall = new byte[Math.max(1, tilesWide) * TILE * wallTiles * TILE];
            byte[] stream = SegmentStore.read(segments, base, SegmentStore.MAX_REQUEST_BYTES);
            TextRenderer.draw(wall, Math.max(1, tilesWide) * TILE, wallTiles * TILE,
                    0, 0, Math.max(1, textScale), textColour, stream, 0, stream.length,
                    TextRenderer.NO_WRAP);
            int stride = Math.max(1, tilesWide) * TILE;
            for (int row = 0; row < TILE; row++) {
                int from = (tileY * TILE + row) * stride + tileX * TILE;
                if (from >= 0 && from + TILE <= wall.length) {
                    System.arraycopy(wall, from, out, row * TILE, TILE);
                }
            }
            return out;
        }
        int bpp = bytesPerPixel(format);
        int stride = rowStride(format, tilesWide);
        long origin = base + (long) (Math.max(0, tileY) * TILE) * stride
                + (long) Math.max(0, tileX) * TILE * bpp;
        for (int row = 0; row < TILE; row++) {
            byte[] raw = SegmentStore.read(segments, origin + (long) row * stride, TILE * bpp);
            for (int column = 0; column < TILE; column++) {
                out[row * TILE + column] = (byte) ScreenPalette.normalize(
                        decode(format, raw, column * bpp));
            }
        }
        return out;
    }

    /** One pixel into a palette index. */
    static int decode(Format format, byte[] row, int at) {
        if (at < 0 || at >= row.length || format == Format.TEXT) {
            return 0;
        }
        if (format == Format.INDEX4) {
            return row[at] & 15;
        }
        if (at + 1 >= row.length) {
            return 0;
        }
        return quantise(toRgb565(row[at], row[at + 1]));
    }

    static int toRgb565(byte low, byte high) {
        int packed = ((high & 0xFF) << 8) | (low & 0xFF);
        int red5 = (packed >>> 11) & 31;
        int green6 = (packed >>> 5) & 63;
        int blue5 = packed & 31;
        // Five bits stretch to the full byte by repeating the top bits into the bottom ones.
        int red = (red5 << 3) | (red5 >>> 2);
        int green = (green6 << 2) | (green6 >>> 4);
        int blue = (blue5 << 3) | (blue5 >>> 2);
        return (red << 16) | (green << 8) | blue;
    }

    /** The nearest palette entry, by squared distance, which is what keeps gradients sane. */
    public static int quantise(int rgb) {
        int best = 0;
        int bestDistance = Integer.MAX_VALUE;
        for (int index = 0; index < ScreenPalette.COUNT; index++) {
            int candidate = ScreenPalette.rgb(index);
            int dr = ((candidate >>> 16) & 255) - ((rgb >>> 16) & 255);
            int dg = ((candidate >>> 8) & 255) - ((rgb >>> 8) & 255);
            int db = (candidate & 255) - (rgb & 255);
            int distance = dr * dr + dg * dg + db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = index;
            }
        }
        return best;
    }

    /**
     * Walls are square in the panel, which keeps the stride maths honest without a second
     * dimension in the binding.
     */
    private static int tileHeightHint(int tilesWide) {
        return Math.max(1, tilesWide);
    }

    /** One panel of text, laid out across a whole wall first and then cut. */
    public static byte[] text(byte[] stream, int tilesWide, int tilesHigh, int tileX, int tileY,
            int scale, int colour) {
        return text(stream, tilesWide, tilesHigh, tileX, tileY, scale, colour, true);
    }

    /** The same, with the byte decoding chosen rather than assumed. */
    public static byte[] text(byte[] stream, int tilesWide, int tilesHigh, int tileX, int tileY,
            int scale, int colour, boolean utf8) {
        int wide = Math.max(1, tilesWide) * TILE;
        int high = Math.max(1, tilesHigh) * TILE;
        byte[] wall = new byte[wide * high];
        TextRenderer.draw(wall, wide, high, 0, 0, Math.max(1, scale), colour, stream, 0,
                stream.length, TextRenderer.NO_WRAP, utf8);
        return cut(wall, wide, tileX, tileY);
    }

    /** The sixteen by sixteen block of a row major wall. */
    public static byte[] cut(byte[] wall, int wallWidth, int tileX, int tileY) {
        byte[] out = new byte[TILE * TILE];
        int left = Math.max(0, tileX) * TILE;
        int top = Math.max(0, tileY) * TILE;
        for (int row = 0; row < TILE; row++) {
            int source = (top + row) * wallWidth + left;
            for (int column = 0; column < TILE; column++) {
                int at = source + column;
                if (at >= 0 && at < wall.length) {
                    out[row * TILE + column] = wall[at];
                }
            }
        }
        return out;
    }

    /** One panel of a media stream, offset to the frame the player is on. */
    public static byte[] tileOf(byte[] stream, MediaFormat.Parsed media, long frame, int tilesWide,
            int tilesHigh, int tileX, int tileY, int scale, int colour, boolean utf8) {
        int at = (media.tagged() ? MediaFormat.HEADER_BYTES : 0)
                + (int) Math.max(0L, frame * (long) Math.max(0, media.frameStride()));
        byte[] body = new byte[Math.max(0, stream.length - Math.min(stream.length, at))];
        System.arraycopy(stream, Math.min(stream.length, at), body, 0, body.length);
        // The kind says how to read it, the pixel format says how wide each pixel is.
        return media.kind() == MediaFormat.Kind.TEXT
                ? text(body, tilesWide, tilesHigh, tileX, tileY, scale, colour, utf8)
                : pixels(body, tilesWide, tileX, tileY, media.pixels());
    }

    /** Indexed pixels taken straight from a byte run, cut to one panel. */
    public static byte[] pixels(byte[] stream, int tilesWide, int tileX, int tileY, Format format) {
        byte[] out = new byte[TILE * TILE];
        int bpp = bytesPerPixel(format);
        int stride = rowStride(format, tilesWide);
        for (int row = 0; row < TILE; row++) {
            for (int column = 0; column < TILE; column++) {
                int at = ((tileY * TILE + row) * stride + tileX * TILE * bpp) + column * bpp;
                if (at < 0 || at >= stream.length) {
                    continue;
                }
                out[row * TILE + column] = (byte) ScreenPalette.normalize(
                        decode(format, stream, at));
            }
        }
        return out;
    }

    /** Where a tile sits inside a wall, in pixels. */
    public static int pixelOffsetX(int tileX) {
        return Math.max(0, tileX) * TILE;
    }

    public static int pixelOffsetY(int tileY) {
        return Math.max(0, tileY) * TILE;
    }
}
