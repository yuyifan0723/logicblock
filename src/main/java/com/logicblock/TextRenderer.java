package com.logicblock;

import java.util.ArrayList;
import java.util.List;

/**
 * Turning stored bytes into pixels, which is what lets a disk hold a status message instead of a
 * frame.
 *
 * The stream is UTF-8, and because UTF-8 is a superset of ASCII a plain English message reads back
 * one byte per character with no declaration anywhere. Anything the atlas does not cover still draws,
 * as the replacement box, so a truncated multi byte character is visible on the panel rather than
 * silently missing.
 *
 * Position comes from the text itself: newline moves down a line, carriage return goes back to the
 * left margin, a tab steps to the next column, and a line that runs past the wrap width moves to the
 * next row. That is the whole layout model, which is deliberate: the design puts the control in the
 * data, so a machine writing a message decides where it lands.
 */
public final class TextRenderer {
    /** Columns before wrapping, at scale one. */
    public static final int NO_WRAP = Integer.MAX_VALUE;
    private static final int TAB_COLUMNS = 2;

    private TextRenderer() {
    }

    /** Decode a UTF-8 byte run into code points, ASCII passing straight through. */
    public static List<Integer> decodeUtf8(byte[] bytes) {
        return decode(bytes, true);
    }

    /**
     * Decode a byte run. UTF-8 is the default; single byte mode treats every byte as one character,
     * which is what an operator picks when the data was written by something that is not UTF-8 at all,
     * such as a page of CP437 from a compute cluster or a one byte-per-glyph font table.
     */
    public static List<Integer> decode(byte[] bytes, boolean utf8) {
        List<Integer> codePoints = new ArrayList<>();
        if (!utf8) {
            for (byte value : bytes) {
                codePoints.add(value & 0xFF);
            }
            return codePoints;
        }
        int index = 0;
        while (index < bytes.length) {
            int lead = bytes[index++] & 0xFF;
            if (lead < 0x80) {
                codePoints.add(lead);
                continue;
            }
            int extra = lead >= 0xF0 ? 3 : lead >= 0xE0 ? 2 : 1;
            if (index + extra > bytes.length) {
                // A sequence cut off by the end of the buffer still has to show as something.
                codePoints.add((int) '?');
                break;
            }
            int value = lead & (0x7F >> extra);
            for (int step = 0; step < extra; step++) {
                value = (value << 6) | (bytes[index++] & 0x3F);
            }
            codePoints.add(value);
        }
        return codePoints;
    }

    public static int draw(byte[] target, int targetWidth, int targetHeight, int startX, int startY,
            int scale, int colourIndex, byte[] stream, int offset, int length, int wrapColumns) {
        return draw(target, targetWidth, targetHeight, startX, startY, scale, colourIndex, stream,
                offset, length, wrapColumns, true);
    }

    /**
     * Draws into a wall sized buffer of palette indices. Returns the number of cells placed, which
     * is what the panel reports as "characters shown".
     */
    public static int draw(byte[] target, int targetWidth, int targetHeight, int startX, int startY,
            int scale, int colourIndex, byte[] stream, int offset, int length, int wrapColumns,
            boolean utf8) {
        if (target == null || targetWidth <= 0 || stream == null) {
            return 0;
        }
        int cell = Math.max(1, scale);
        int advance = GlyphAtlas.CELL * cell;
        int lineHeight = GlyphAtlas.LINE * cell;
        int x = startX;
        int y = startY;
        int originX = startX;
        int placed = 0;

        int end = Math.min(stream.length, offset + Math.max(0, length));
        for (int codePoint : decode(java.util.Arrays.copyOfRange(stream, offset, end), utf8)) {
            if (codePoint == '\n') {
                x = originX;
                y += lineHeight;
                continue;
            }
            if (codePoint == '\r') {
                x = originX;
                continue;
            }
            if (codePoint == '\t') {
                x += advance * TAB_COLUMNS;
                continue;
            }
            if (codePoint < 32) {
                continue;
            }
            if (wrapColumns != NO_WRAP && x + advance > originX + wrapColumns * advance) {
                x = originX;
                y += lineHeight;
            }
            paint(target, targetWidth, targetHeight, x, y, cell,
                    GlyphAtlas.covers(codePoint) ? codePoint : 0, colourIndex);
            x += advance;
            placed++;
        }
        return placed;
    }

    private static void paint(byte[] target, int width, int height, int x, int y, int scale,
            int codePoint, int colourIndex) {
        int ink = ScreenPalette.normalize(colourIndex);
        for (int row = 0; row < GlyphAtlas.LINE; row++) {
            int bits = GlyphAtlas.row(codePoint, row);
            if (bits == 0) {
                continue;
            }
            for (int column = 0; column < GlyphAtlas.CELL; column++) {
                if ((bits & (1 << (GlyphAtlas.CELL - 1 - column))) == 0) {
                    continue;
                }
                for (int sy = 0; sy < scale; sy++) {
                    for (int sx = 0; sx < scale; sx++) {
                        int px = x + column * scale + sx;
                        int py = y + row * scale + sy;
                        if (px < 0 || py < 0 || px >= width || py >= height) {
                            continue;
                        }
                        target[py * width + px] = (byte) ink;
                    }
                }
            }
        }
    }

    /** How many characters fit across a wall of the given pixel width. */
    public static int columnsFor(int pixelsWide, int scale) {
        return Math.max(1, pixelsWide / (GlyphAtlas.CELL * Math.max(1, scale)));
    }

    public static int rowsFor(int pixelsHigh, int scale) {
        return Math.max(1, pixelsHigh / (GlyphAtlas.LINE * Math.max(1, scale)));
    }
}
