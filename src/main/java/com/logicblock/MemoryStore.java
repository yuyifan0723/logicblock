package com.logicblock;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import net.neoforged.fml.loading.FMLPaths;

/**
 * File-backed byte storage so large memories do not live on the Java heap. Only pages that
 * were actually touched are written, which keeps unused space from occupying disk, matching
 * the requirement that unused pages should not take room.
 */
public final class MemoryStore implements AutoCloseable {
    public static final int PAGE_SIZE = 1024;
    private static final int CACHE_PAGES = 64;

    private final UUID id;
    private final Path file;
    private final int sizeBytes;
    private long spilled;
    private final Map<Integer, byte[]> cache = new LinkedHashMap<>(16, 0.75F, true);
    private final BitSet dirty = new BitSet();
    private final BitSet touched = new BitSet();

    private MemoryStore(UUID id, Path file, int sizeBytes) {
        this.id = id;
        this.file = file;
        this.sizeBytes = sizeBytes;
    }

    public static MemoryStore open(UUID id, int sizeBytes) throws IOException {
        Path directory = directory();
        Files.createDirectories(directory);
        return new MemoryStore(id, directory.resolve(id + ".bin"), Math.max(PAGE_SIZE, sizeBytes));
    }

    public static Path directory() {
        return FMLPaths.GAMEDIR.get().resolve("config").resolve("logicblock").resolve("memory");
    }

    public int size() {
        return sizeBytes;
    }

    private byte[] page(int pageNumber) throws IOException {
        byte[] page = cache.get(pageNumber);
        if (page != null) {
            return page;
        }
        byte[] loaded = load(pageNumber);
        if (!MemoryBudget.claimResident(PAGE_SIZE)) {
            // Out of resident room: hand the bytes over once and let them go. This is the design's
            // virtual memory case, where a cold image is read from its file instead of living in the heap.
            spilled++;
            return loaded;
        }
        while (cache.size() >= CACHE_PAGES) {
            evictOldest();
        }
        cache.put(pageNumber, loaded);
        return loaded;
    }

    /**
     * Drop the least recently used page, writing it out first if it was changed. Evicting a dirty page
     * quietly is how a full cache loses a player's data, and flush only knows about pages it can still
     * find in the cache.
     */
    private void evictOldest() throws IOException {
        int oldest = cache.keySet().iterator().next();
        byte[] page = cache.remove(oldest);
        MemoryBudget.releaseResident(PAGE_SIZE);
        if (dirty.get(oldest) && page != null) {
            try (RandomAccessFile access = new RandomAccessFile(file.toFile(), "rw")) {
                access.seek((long) oldest * PAGE_SIZE);
                access.write(page);
            }
            dirty.clear(oldest);
        }
    }

    /**
     * The same page for a write. A modified page that is not kept would be lost silently, so this evicts
     * from its own cache until there is room, rather than respecting the spill decision.
     */
    private byte[] pageForWrite(int pageNumber) throws IOException {
        byte[] cached = cache.get(pageNumber);
        if (cached != null) {
            return cached;
        }
        while (!MemoryBudget.claimResident(PAGE_SIZE) && !cache.isEmpty()) {
            evictOldest();
        }
        while (cache.size() >= CACHE_PAGES && !cache.containsKey(pageNumber)) {
            evictOldest();
        }
        byte[] loaded = load(pageNumber);
        if (!cache.containsKey(pageNumber)) {
            cache.put(pageNumber, loaded);
        }
        return loaded;
    }

    private byte[] load(int pageNumber) throws IOException {
        byte[] loaded = new byte[PAGE_SIZE];
        if (Files.exists(file)) {
            long fileSize = Files.size(file);
            long offset = (long) pageNumber * PAGE_SIZE;
            if (fileSize > offset) {
                try (RandomAccessFile access = new RandomAccessFile(file.toFile(), "r")) {
                    access.seek(offset);
                    int available = (int) Math.min(PAGE_SIZE, fileSize - offset);
                    access.readFully(loaded, 0, available);
                }
            }
        }
        return loaded;
    }

    public int pagesResident() {
        return cache.size();
    }

    /** Pages read from the file and then dropped, which is the visible sign that spilling happened. */
    public long pagesSpilled() {
        return spilled;
    }

    public int readByte(int address) throws IOException {
        if (address < 0 || address >= sizeBytes) {
            return -1;
        }
        byte[] page = page(address / PAGE_SIZE);
        return page[address % PAGE_SIZE] & 0xFF;
    }

    public void writeByte(int address, int value) throws IOException {
        if (address < 0 || address >= sizeBytes) {
            return;
        }
        int pageNumber = address / PAGE_SIZE;
        byte[] page = pageForWrite(pageNumber);
        page[address % PAGE_SIZE] = (byte) value;
        dirty.set(pageNumber);
        touched.set(pageNumber);
    }

    public int readInt(int alignedAddress) throws IOException {
        int value = 0;
        for (int i = 0; i < 4; i++) {
            int byteValue = readByte(alignedAddress + i);
            if (byteValue < 0) {
                byteValue = 0;
            }
            value |= byteValue << (8 * i);
        }
        return value;
    }

    public void writeInt(int alignedAddress, int value) throws IOException {
        for (int i = 0; i < 4; i++) {
            writeByte(alignedAddress + i, (value >> (8 * i)) & 0xFF);
        }
    }

    /** Writes back only the pages that changed since the last flush. */
    public void flush() throws IOException {
        if (dirty.isEmpty()) {
            return;
        }
        try (RandomAccessFile access = new RandomAccessFile(file.toFile(), "rw")) {
            for (int pageNumber = dirty.nextSetBit(0); pageNumber >= 0; pageNumber = dirty.nextSetBit(pageNumber + 1)) {
                byte[] page = cache.get(pageNumber);
                if (page == null) {
                    continue;
                }
                access.seek((long) pageNumber * PAGE_SIZE);
                access.write(page);
            }
        }
        dirty.clear();
        MemoryBudget.noteImage(id, Files.size(file));
    }

    public int pagesOnDisk() {
        return touched.cardinality();
    }

    @Override
    public void close() {
        try {
            flush();
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Could not flush memory file {}", file, e);
        }
        MemoryBudget.releaseResident((long) cache.size() * PAGE_SIZE);
        cache.clear();
    }

    public static void delete(UUID id) {
        MemoryBudget.forgetImage(id);
        try {
            Files.deleteIfExists(directory().resolve(id + ".bin"));
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Could not delete memory file for {}", id, e);
        }
    }
}
