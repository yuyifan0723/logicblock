package com.logicblock;

/**
 * Deciding what a block of bytes is, so a panel can be pointed at a region and just show it.
 *
 * The design asks for this to be simple, and it is: a stream written by our own terminal or by a
 * compute cluster carries a four byte tag, and that settles it. The fallbacks only matter for data
 * somebody wrote by hand, and there the honest answer is a heuristic that can be explained in one
 * line each rather than a detector that guesses.
 *
 * A tagged stream also carries its own geometry, which is what lets video play back without the
 * operator typing frame widths into a panel: the header says how many frames there are and how big
 * each one is.
 */
public final class MediaFormat {
    public enum Kind {
        TEXT, IMAGE, VIDEO, UNKNOWN
    }

    /** Tags, four ASCII bytes at the head of the region. */
    public static final int MAGIC_TEXT = 0x4C425458; // "LBTX"
    public static final int MAGIC_IMAGE = 0x4C42494D; // "LBIM"
    public static final int MAGIC_VIDEO = 0x4C425644; // "LBVD"

    /** Header size in bytes: tag, width in tiles, height in tiles, frame count, frame stride. */
    public static final int HEADER_BYTES = 20;

    public record Parsed(Kind kind, int tilesWide, int tilesHigh, int frames, int frameStride,
            boolean tagged, Framebuffer.Format pixels) {
        /**
         * The same stream read as something else, which is what the operator's explicit choice does: the
         * geometry and the pixel width stay, only the reading changes.
         */
        public Parsed asKind(Kind chosen) {
            if (chosen == null) {
                return this;
            }
            Framebuffer.Format width = chosen == Kind.TEXT
                    ? Framebuffer.Format.TEXT
                    : pixels == Framebuffer.Format.TEXT ? Framebuffer.Format.INDEX4 : pixels;
            return new Parsed(chosen, tilesWide, tilesHigh, frames, frameStride, tagged, width);
        }
    }

    private MediaFormat() {
    }

    /** Read the header, or fall back to what the bytes look like. */
    public static Parsed detect(byte[] data) {
        if (data == null || data.length == 0) {
            return new Parsed(Kind.UNKNOWN, 1, 1, 1, 0, false, Framebuffer.Format.INDEX4);
        }
        int tag = readInt(data, 0);
        if (tag == MAGIC_TEXT) {
            return new Parsed(Kind.TEXT, Math.max(1, readShort(data, 4)), Math.max(1, readShort(data, 6)),
                    1, 0, true, Framebuffer.Format.TEXT);
        }
        if (tag == MAGIC_IMAGE || tag == MAGIC_VIDEO) {
            int wide = Math.max(1, readShort(data, 4));
            int high = Math.max(1, readShort(data, 6));
            int frames = tag == MAGIC_IMAGE ? 1 : Math.max(1, readShort(data, 8));
            int stride = readInt(data, 12);
            boolean rgb = (data.length > 16 ? data[16] : 0) != 0;
            return new Parsed(tag == MAGIC_IMAGE ? Kind.IMAGE : Kind.VIDEO, wide, high, frames, stride,
                    true, rgb ? Framebuffer.Format.RGB565 : Framebuffer.Format.INDEX4);
        }
        // Untagged: printable bytes with newlines are text, anything with a plausible frame size is
        // a picture, and a run of zeros is nothing yet.
        if (looksLikeText(data)) {
            return new Parsed(Kind.TEXT, 1, 1, 1, 0, false, Framebuffer.Format.TEXT);
        }
        int pixels = countNonZero(data);
        if (pixels > data.length / 8) {
            return new Parsed(Kind.IMAGE, 1, 1, 1, 0, false, Framebuffer.Format.INDEX4);
        }
        return new Parsed(Kind.UNKNOWN, 1, 1, 1, 0, false, Framebuffer.Format.INDEX4);
    }

    /**
     * Printable bytes with control codes among them are text. The ratio is taken over the bytes that are
     * not zero, because a terminal writes a status line into a page that is otherwise empty, and a rule
     * that counted the empty tail would call that message unknown rather than text.
     */
    private static boolean looksLikeText(byte[] data) {
        int printable = 0;
        int written = 0;
        int checked = Math.min(data.length, 64);
        for (int index = 0; index < checked; index++) {
            int value = data[index] & 0xFF;
            if (value == 0) {
                continue;
            }
            written++;
            if (value == '\n' || value == '\r' || value == '\t' || (value >= 32 && value < 127)
                    || value >= 160) {
                printable++;
            }
        }
        return written > 0 && printable * 5 >= written * 4;
    }

    private static int countNonZero(byte[] data) {
        int count = 0;
        for (byte value : data) {
            if (value != 0) {
                count++;
            }
        }
        return count;
    }

    /** Write a header the detector reads back, which the terminal uses when uploading. */
    public static byte[] header(int tag, int tilesWide, int tilesHigh, int frames, int frameStride,
            boolean rgb) {
        byte[] out = new byte[HEADER_BYTES];
        writeInt(out, 0, tag);
        writeShort(out, 4, tilesWide);
        writeShort(out, 6, tilesHigh);
        writeShort(out, 8, frames);
        writeInt(out, 12, frameStride);
        out[16] = (byte) (rgb ? 1 : 0);
        return out;
    }

    private static int readInt(byte[] data, int at) {
        if (at + 3 >= data.length) {
            return 0;
        }
        return ((data[at] & 0xFF) << 24) | ((data[at + 1] & 0xFF) << 16)
                | ((data[at + 2] & 0xFF) << 8) | (data[at + 3] & 0xFF);
    }

    private static int readShort(byte[] data, int at) {
        if (at + 1 >= data.length) {
            return 0;
        }
        return ((data[at] & 0xFF) << 8) | (data[at + 1] & 0xFF);
    }

    private static void writeInt(byte[] data, int at, int value) {
        data[at] = (byte) (value >>> 24);
        data[at + 1] = (byte) (value >>> 16);
        data[at + 2] = (byte) (value >>> 8);
        data[at + 3] = (byte) value;
    }

    private static void writeShort(byte[] data, int at, int value) {
        data[at] = (byte) (value >>> 8);
        data[at + 1] = (byte) value;
    }

    public static String keyFor(Kind kind) {
        return switch (kind) {
            case TEXT -> "gui.logicblock.media.text";
            case IMAGE -> "gui.logicblock.media.image";
            case VIDEO -> "gui.logicblock.media.video";
            default -> "gui.logicblock.media.unknown";
        };
    }
}
