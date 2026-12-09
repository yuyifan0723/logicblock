package com.logicblock;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The operator's two memory knobs, made real.
 *
 * The design splits storage into hot and cold: whatever is changing fastest stays resident, the rest
 * lives in files and is read on demand. It then gives the server owner two numbers, a resident budget and
 * a disk budget, and says the second one has to stop players from expanding memory forever. Before this
 * class both numbers were stored and reported but read by nothing, which made both commands decorative.
 *
 * Two rules follow from that. A memory image may not grow past the virtual budget, and page caches may not
 * hold more than the resident budget across the whole server, so an idle bank stops pushing its working
 * set out of the heap. Reads are what spill; writes never do, because dropping a modified page would lose
 * the player's data rather than merely make the next read slower.
 */
public final class MemoryBudget {
    private static final long MB = 1024L * 1024L;
    private static final Map<UUID, Long> IMAGES = new HashMap<>();
    private static long resident;

    private MemoryBudget() {
    }

    public static synchronized long heapBytes() {
        return (long) StorageSettings.maxHeapMemoryMb() * MB;
    }

    public static synchronized long virtualBytes() {
        long total = 0L;
        for (Long size : IMAGES.values()) {
            total += size;
        }
        return total;
    }

    public static synchronized long residentBytes() {
        return resident;
    }

    public static synchronized int images() {
        return IMAGES.size();
    }

    /**
     * Claim room for a cached page. Returns false when the resident budget is already spent, which is the
     * signal to read the page and then forget it rather than keep it.
     */
    public static synchronized boolean claimResident(long bytes) {
        if (bytes <= 0L) {
            return true;
        }
        if (resident + bytes > heapBytes()) {
            return false;
        }
        resident += bytes;
        return true;
    }

    public static synchronized void releaseResident(long bytes) {
        resident = Math.max(0L, resident - Math.max(0L, bytes));
    }

    /** Room for an image of this many bytes, without pushing the server past its disk budget. */
    public static synchronized boolean allowsImage(UUID id, long bytes) {
        long previous = IMAGES.getOrDefault(id, 0L);
        return virtualBytes() - previous + bytes <= (long) StorageSettings.maxVirtualMemoryMb() * MB;
    }

    public static synchronized void noteImage(UUID id, long bytes) {
        if (id != null) {
            IMAGES.put(id, Math.max(0L, bytes));
        }
    }

    public static synchronized void forgetImage(UUID id) {
        IMAGES.remove(id);
    }

    /** One line for the command output, because an owner needs to see what the knobs are doing. */
    public static String summary() {
        return String.format("%d MB resident of %d MB, %d MB of %d MB on disk in %d images",
                residentBytes() / MB, heapBytes() / MB, virtualBytes() / MB,
                (long) StorageSettings.maxVirtualMemoryMb() * MB / MB, IMAGES.size());
    }

    /** Tests start from a known state. */
    public static synchronized void reset() {
        IMAGES.clear();
        resident = 0L;
    }
}
