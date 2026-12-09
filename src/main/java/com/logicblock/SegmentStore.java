package com.logicblock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

/**
 * Reading and writing a segment list as if it were one contiguous byte range.
 *
 * A request that straddles a segment boundary is split, and each piece goes to whichever device
 * owns it, so a caller asking for 6144 bits of a frame does not care that the frame happens to sit
 * across two drives. Nothing is buffered beyond one call: these are short ranges, and the devices
 * underneath are already file backed.
 *
 * Devices that have gone away read as zeroes rather than throwing. A screen whose disk was pulled
 * should show a dark frame, not take the server tick down with it.
 */
public final class SegmentStore {
    /** The most pieces a single stream is allowed to be cut into, which bounds a listing. */
    public static final int MAX_SEGMENTS = 16;
    /** A single call may not ask for more than this, so a bad length cannot stall a tick. */
    public static final int MAX_REQUEST_BYTES = 16 * 1024;

    private SegmentStore() {
    }

    /** Segments that are usable, dropped if the list is absurd. */
    public static List<Segment> normalise(List<Segment> segments) {
        List<Segment> kept = new ArrayList<>();
        if (segments == null) {
            return kept;
        }
        for (Segment segment : segments) {
            if (segment != null && segment.valid() && kept.size() < MAX_SEGMENTS) {
                kept.add(segment);
            }
        }
        return kept;
    }

    public static long totalLength(List<Segment> segments) {
        long total = 0L;
        for (Segment segment : normalise(segments)) {
            total += segment.length();
        }
        return total;
    }

    /** Reads {@code length} bytes starting at {@code start} of the concatenated stream. */
    public static byte[] read(List<Segment> segments, long start, int length) {
        byte[] out = new byte[Math.max(0, Math.min(length, MAX_REQUEST_BYTES))];
        if (segments == null || segments.isEmpty() || start < 0) {
            return out;
        }
        List<Segment> list = normalise(segments);
        long cursor = 0L;
        int filled = 0;
        for (Segment segment : list) {
            int span = segment.length();
            if (filled >= out.length) {
                break;
            }
            if (cursor + span <= start) {
                cursor += span;
                continue;
            }
            int skip = (int) Math.max(0L, start - cursor);
            int take = Math.min(out.length - filled, span - skip);
            if (take > 0) {
                int produced = readInto(segment, skip, out, filled, take);
                // A device that answered short leaves the rest zero rather than shifting the frame.
                filled += Math.max(0, Math.min(take, produced));
            }
            cursor += span;
        }
        return out;
    }

    /** Writes {@code data} into the concatenated stream at {@code start}. Returns the byte count. */
    public static long write(List<Segment> segments, long start, byte[] data) {
        if (segments == null || data == null || data.length == 0 || start < 0) {
            return 0L;
        }
        List<Segment> list = normalise(segments);
        long cursor = 0L;
        int consumed = 0;
        for (Segment segment : list) {
            int span = segment.length();
            if (consumed >= data.length) {
                break;
            }
            if (cursor + span <= start) {
                cursor += span;
                continue;
            }
            int skip = (int) Math.max(0L, start - cursor);
            int take = Math.min(data.length - consumed, span - skip);
            if (take > 0) {
                byte[] piece = new byte[take];
                System.arraycopy(data, consumed, piece, 0, take);
                int written = writeBack(segment, skip, piece);
                consumed += Math.max(0, Math.min(take, written));
            }
            cursor += span;
        }
        return consumed;
    }

    private static int readInto(Segment segment, int skip, byte[] out, int at, int length) {
        try {
            if (segment.kind() == Segment.KIND_MEMORY) {
                return memory(segment).read(segment.offset() + skip, out, at, length);
            }
            return disk(segment).read(segment.offset() + skip, out, at, length);
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    private static int writeBack(Segment segment, int skip, byte[] data) {
        try {
            if (segment.kind() == Segment.KIND_MEMORY) {
                return memory(segment).write(segment.offset() + skip, data);
            }
            return disk(segment).write(segment.offset() + skip, data);
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    /** The image behind a memory segment, opened through the bank that owns it. */
    private static Backing memory(Segment segment) {
        return new Backing() {
            @Override
            public int read(long offset, byte[] out, int at, int length) throws IOException {
                try (MemoryStore store = MemoryStore.open(java.util.UUID.fromString(segment.id()),
                        MemoryBankBlockEntity.MAX_ADDRESS_SPACE)) {
                    for (int index = 0; index < length; index++) {
                        int value = store.readByte((int) (offset + index));
                        out[at + index] = (byte) Math.max(0, value);
                    }
                }
                return length;
            }

            @Override
            public int write(long offset, byte[] data) throws IOException {
                try (MemoryStore store = MemoryStore.open(java.util.UUID.fromString(segment.id()),
                        MemoryBankBlockEntity.MAX_ADDRESS_SPACE)) {
                    for (int index = 0; index < data.length; index++) {
                        store.writeByte((int) (offset + index), data[index] & 0xFF);
                    }
                    store.flush();
                }
                return data.length;
            }
        };
    }

    private static Backing disk(Segment segment) {
        return new Backing() {
            @Override
            public int read(long offset, byte[] out, int at, int length) throws IOException {
                try (DiskStore store = DiskStore.open(java.util.UUID.fromString(segment.id()),
                        (int) Math.min(Integer.MAX_VALUE, offset + length))) {
                    long cursor = offset;
                    int done = 0;
                    while (done < length) {
                        int page = (int) (cursor / DiskStore.PAGE_SIZE);
                        int within = (int) (cursor % DiskStore.PAGE_SIZE);
                        int take = Math.min(length - done, DiskStore.PAGE_SIZE - within);
                        byte[] data = store.readPage(page);
                        System.arraycopy(data, within, out, at + done, take);
                        done += take;
                        cursor += take;
                    }
                    return done;
                }
            }

            @Override
            public int write(long offset, byte[] data) throws IOException {
                try (DiskStore store = DiskStore.open(java.util.UUID.fromString(segment.id()),
                        (int) Math.min(Integer.MAX_VALUE, offset + data.length))) {
                    long cursor = offset;
                    int done = 0;
                    while (done < data.length) {
                        int page = (int) (cursor / DiskStore.PAGE_SIZE);
                        int within = (int) (cursor % DiskStore.PAGE_SIZE);
                        int take = Math.min(data.length - done, DiskStore.PAGE_SIZE - within);
                        byte[] current = store.readPage(page);
                        System.arraycopy(data, done, current, within, take);
                        store.writePage(page, current);
                        done += take;
                        cursor += take;
                    }
                    return done;
                }
            }
        };
    }

    private interface Backing {
        int read(long offset, byte[] out, int at, int length) throws IOException;

        int write(long offset, byte[] data) throws IOException;
    }

    /** Compact form for NBT and chat: kind, id, offset, length. */
    public static String describe(Segment segment) {
        return segment == null ? "-" : segment.display();
    }

    @Nullable
    public static Segment parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String[] parts = text.split("[:@+]");
        if (parts.length < 4) {
            return null;
        }
        int kind = "disk".equals(parts[0]) ? Segment.KIND_DISK : Segment.KIND_MEMORY;
        try {
            java.util.UUID.fromString(parts[1]);
            return new Segment(kind, parts[1], Long.parseLong(parts[2]), Integer.parseInt(parts[3]));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
