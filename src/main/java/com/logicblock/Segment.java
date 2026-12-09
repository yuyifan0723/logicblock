package com.logicblock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

/**
 * A dynamic data segment: one region of one storage device, named so several of them can be treated
 * as a single stream.
 *
 * The reason this exists is arithmetic. A 16 by 16 screen at true colour is 6144 bits a frame, which
 * no sane amount of cabling pushes every tick. What a display actually needs is not a data rate but
 * an address: the compute side writes a frame into memory or onto a disk whenever it can, and the
 * screen reads that region on its own clock. Once both sides are looking at an address rather than a
 * wire, the address can be assembled from pieces scattered over several devices, which is what a
 * segment list is for.
 *
 * The same list read backwards becomes an output target: an input device writes into a position that
 * belongs to whichever device holds it, with no idea that three drives are involved.
 */
public record Segment(int kind, String id, long offset, int length) {
    public static final int KIND_MEMORY = 0;
    public static final int KIND_DISK = 1;

    /** Kind numbers the panel and the commands accept. */
    public static final int KIND_COUNT = 2;

    public boolean valid() {
        return (kind == KIND_MEMORY || kind == KIND_DISK) && id != null && !id.isBlank() && length > 0;
    }

    /** A copy with a different region, which is what trimming a segment over several devices needs. */
    public Segment withWindow(long newOffset, int newLength) {
        return new Segment(kind, id, newOffset, newLength);
    }

    /**
     * The storable form, which {@code SegmentStore.parse} reads back. The identifier is kept whole so
     * a listing can be handed straight back to a command; use {@link #display()} where space matters.
     */
    @Override
    public String toString() {
        return (kind == KIND_DISK ? "disk:" : "mem:") + id + "@" + offset + "+" + length;
    }

    /** A short form for chat lines and tooltips, never meant to be parsed. */
    public String display() {
        return (kind == KIND_DISK ? "disk:" : "mem:") + shortId() + "@" + offset + "+" + length;
    }

    private String shortId() {
        return id == null ? "?" : (id.length() > 8 ? id.substring(0, 8) : id);
    }
}
