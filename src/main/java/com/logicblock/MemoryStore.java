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

    private final Path file;
    private final int sizeBytes;
    private final Map<Integer, byte[]> cache = new LinkedHashMap<>(16, 0.75F, true);
    private final BitSet dirty = new BitSet();
    private final BitSet touched = new BitSet();

    private MemoryStore(Path file, int sizeBytes) {
        this.file = file;
        this.sizeBytes = sizeBytes;
    }

    public static MemoryStore open(UUID id, int sizeBytes) throws IOException {
        Path directory = directory();
        Files.createDirectories(directory);
        return new MemoryStore(directory.resolve(id + ".bin"), Math.max(PAGE_SIZE, sizeBytes));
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
        if (cache.size() >= CACHE_PAGES) {
            int oldest = cache.keySet().iterator().next();
            cache.remove(oldest);
        }
        cache.put(pageNumber, loaded);
        return loaded;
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
        byte[] page = page(pageNumber);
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
        cache.clear();
    }

    public static void delete(UUID id) {
        try {
            Files.deleteIfExists(directory().resolve(id + ".bin"));
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Could not delete memory file for {}", id, e);
        }
    }
}
