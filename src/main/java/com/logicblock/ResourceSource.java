package com.logicblock;

import java.io.IOException;
import java.util.UUID;

import javax.annotation.Nullable;

/**
 * What a display device is allowed to read, and how.
 *
 * The distinction matters. A register or a memory bank is live: whatever is in it right now is what
 * should be on the panel, so the operator picks an address range and the panel follows it. A disk is
 * not live: it holds files, and the unit of meaningful access there is a page, not an offset, so a
 * disk contributes page selections and nothing else. Letting a display stream from a disk would turn
 * a slow, worn, block oriented device into video RAM, which is exactly the wrong tool.
 *
 * Byte order is part of the source rather than the format because it is a property of whoever wrote
 * the data. A compute cluster that packs pixels little endian and a panel reading them big endian
 * produces garbage that looks almost right, which is the worst kind of bug to chase on a screen.
 */
public record ResourceSource(int kind, UUID deviceId, long start, long end, int page, int order) {
    public static final int KIND_MEMORY = 0;
    public static final int KIND_REGISTER = 1;
    public static final int KIND_DISK_PAGE = 2;
    /** The bytes a terminal is holding for whoever wants to show them. */
    public static final int KIND_TERMINAL = 3;

    public static final int ORDER_LITTLE = 0;
    public static final int ORDER_BIG = 1;

    public static final int MAX_RANGE = 64 * 1024;

    public static ResourceSource range(int kind, UUID deviceId, long start, long end, int order) {
        long from = Math.max(0L, Math.min(start, end));
        long to = Math.min(Math.max(from, Math.max(start, end)), from + MAX_RANGE);
        return new ResourceSource(kind, deviceId, from, to, -1, order);
    }

    /** A terminal's retained upload, which exists only while the operator keeps it. */
    public static ResourceSource upload(UUID id, long length) {
        return new ResourceSource(KIND_TERMINAL, id, 0L,
                Math.max(1L, Math.min(length, (long) MAX_RANGE)), -1, ORDER_LITTLE);
    }

    /** A disk page, which is the only shape a disk is offered in. */
    public static ResourceSource diskPage(UUID imageId, int pageIndex) {
        return new ResourceSource(KIND_DISK_PAGE, imageId, 0L, DiskStore.PAGE_SIZE,
                Math.max(0, pageIndex), ORDER_LITTLE);
    }

    public boolean isDisk() {
        return kind == KIND_DISK_PAGE;
    }

    public boolean isUpload() {
        return kind == KIND_TERMINAL;
    }

    public boolean bigEndian() {
        return order == ORDER_BIG;
    }

    /** Bytes this source can produce. */
    public int length() {
        if (isDisk()) {
            return DiskStore.PAGE_SIZE;
        }
        return (int) Math.max(0L, Math.min(MAX_RANGE, end - start));
    }

    /**
     * Read the source. {@code register} supplies the block entity when this is a register source,
     * since a register's cache lives in the block rather than in a file. Returns null when the
     * device is gone, which callers treat as a blank frame: a pulled drive should not stop a wall.
     */
    @Nullable
    public byte[] read(@Nullable ShiftRegisterBlockEntity register) {
        return read(register, null);
    }

    @Nullable
    public byte[] read(@Nullable ShiftRegisterBlockEntity register,
            @Nullable TerminalBlockEntity terminal) {
        if (deviceId == null) {
            return null;
        }
        if (isUpload()) {
            return terminal == null ? null : terminal.readUpload((int) start, length());
        }
        if (kind == KIND_REGISTER) {
            return register == null ? null : register.range(start, length());
        }
        try {
            if (isDisk()) {
                byte[] out = new byte[DiskStore.PAGE_SIZE];
                try (DiskStore store = DiskStore.open(deviceId, (int) Math.min(Integer.MAX_VALUE, (long) DiskStore.PAGE_SIZE * (page + 1L)))) {
                    byte[] raw = store.readPage(page);
                    System.arraycopy(raw, 0, out, 0, Math.min(out.length, raw.length));
                }
                return out;
            }
            byte[] out = new byte[length()];
            try (MemoryStore store = MemoryStore.open(deviceId, MemoryBankBlockEntity.MAX_ADDRESS_SPACE)) {
                for (int index = 0; index < out.length; index++) {
                    out[index] = (byte) Math.max(0, store.readByte((int) (start + index)));
                }
            }
            return out;
        } catch (IllegalArgumentException | IOException e) {
            return null;
        }
    }

    /** Same bytes, with the pairs swapped when the source was declared big endian. */
    public byte[] ordered(byte[] raw) {
        if (raw == null || !bigEndian() || raw.length < 2) {
            return raw;
        }
        byte[] swapped = new byte[raw.length];
        for (int index = 0; index + 1 < raw.length; index += 2) {
            swapped[index] = raw[index + 1];
            swapped[index + 1] = raw[index];
        }
        if (raw.length % 2 != 0) {
            swapped[raw.length - 1] = raw[raw.length - 1];
        }
        return swapped;
    }

    public String label() {
        if (isDisk()) {
            return "disk page " + page + " " + shortId();
        }
        String what = switch (kind) {
            case KIND_REGISTER -> "register";
            case KIND_TERMINAL -> "upload";
            default -> "memory";
        };
        return what + " " + shortId() + " " + start + ".." + end
                + (bigEndian() ? " BE" : " LE");
    }

    /** The whole source as one storable line, so a binding survives a chunk reload. */
    public String describe() {
        return kind + ":" + deviceId + ":" + start + ":" + end + ":" + page + ":" + order;
    }

    @Nullable
    public static ResourceSource parse(String text) {
        String[] parts = text.split(":");
        if (parts.length != 6) {
            return null;
        }
        try {
            return new ResourceSource(Integer.parseInt(parts[0]), UUID.fromString(parts[1]),
                    Long.parseLong(parts[2]), Long.parseLong(parts[3]), Integer.parseInt(parts[4]),
                    Integer.parseInt(parts[5]));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String shortId() {
        String text = String.valueOf(deviceId);
        return text.length() > 8 ? text.substring(0, 8) : text;
    }
}
