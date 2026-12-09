package com.logicblock;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import net.neoforged.fml.loading.FMLPaths;

/**
 * Disk image on disk: a superblock, a cluster FAT, one directory page and the data pages.
 * Only pages that were actually written occupy space, so a 4 MB disk full of zeros costs
 * almost nothing on the real drive.
 */
public final class DiskStore implements AutoCloseable {
    public static final int PAGE_SIZE = 1024;
    public static final int SUPERBLOCK_PAGE = 0;
    public static final int FAT_PAGE = 1;
    public static final int DIRECTORY_PAGE = 2;
    public static final int FIRST_DATA_PAGE = 3;
    public static final int MAX_ENTRIES = 40;
    private static final String MAGIC = "LBDISK1";

    private final Path file;
    private final int pageCount;
    private long lastAccessStamped;

    private DiskStore(Path file, int pageCount) {
        this.file = file;
        this.pageCount = pageCount;
    }

    /**
     * Records that this image was used, which is what the cleanup commands read. The design allows
     * this to be maintained by the mod rather than trusting the filesystem, because most Windows
     * mounts do not update access times at all.
     */
    private void recordAccess() {
        long now = System.currentTimeMillis();
        if (now - lastAccessStamped < 60_000L) {
            return;
        }
        lastAccessStamped = now;
        try {
            Files.writeString(accessFile(), Long.toString(now));
        } catch (IOException e) {
            LogicBlockMod.LOGGER.debug("Could not stamp the access time of {}", file, e);
        }
    }

    private Path accessFile() {
        return file.resolveSibling(file.getFileName() + ".access");
    }

    /** Last time this image was read or written, or zero if it never was. */
    public static long lastAccessed(String id) {
        Path image = directory().resolve(id + ".bin");
        Path stamp = image.resolveSibling(image.getFileName() + ".access");
        long best = 0L;
        try {
            if (Files.exists(stamp)) {
                best = Long.parseLong(Files.readString(stamp).trim());
            }
        } catch (NumberFormatException | IOException e) {
            // A missing or broken stamp just means the modification time decides.
        }
        try {
            if (Files.exists(image)) {
                best = Math.max(best, Files.getLastModifiedTime(image).toMillis());
            }
        } catch (IOException e) {
            // Same: unreadable metadata is not a failure of the listing.
        }
        return best;
    }

    public static void forgetAccessStamp(String id) {
        Path image = directory().resolve(id + ".bin");
        try {
            Files.deleteIfExists(image.resolveSibling(image.getFileName() + ".access"));
        } catch (IOException e) {
            LogicBlockMod.LOGGER.debug("Could not clear the access stamp for {}", image, e);
        }
    }

    public static Path directory() {
        return FMLPaths.GAMEDIR.get().resolve("config").resolve("logicblock").resolve("disk");
    }

    /** Ids of every image on the drive, newest first by name, for the operator commands. */
    public static List<String> installedIds() throws IOException {
        if (!Files.exists(directory())) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        try (var stream = Files.list(directory())) {
            stream.filter(path -> path.getFileName().toString().endsWith(".bin"))
                    .map(path -> path.getFileName().toString().replace(".bin", ""))
                    .sorted()
                    .forEach(ids::add);
        }
        return ids;
    }

    public static long sizeOf(String id) throws IOException {
        Path path = directory().resolve(id + ".bin");
        return Files.exists(path) ? Files.size(path) : -1L;
    }

    public static boolean deleteImage(String id) throws IOException {
        forgetAccessStamp(id);
        return Files.deleteIfExists(directory().resolve(id + ".bin"));
    }

    public static DiskStore open(UUID id, int sizeBytes) throws IOException {
        Files.createDirectories(directory());
        int pages = Math.max(FIRST_DATA_PAGE + 1, (sizeBytes + PAGE_SIZE - 1) / PAGE_SIZE);
        return new DiskStore(directory().resolve(id + ".bin"), pages);
    }

    public int pageCount() {
        return pageCount;
    }

    public int clusterCount() {
        return Math.max(0, pageCount - FIRST_DATA_PAGE);
    }

    public Path file() {
        return file;
    }

    public void format() throws IOException {
        byte[] superblock = new byte[PAGE_SIZE];
        ByteBuffer buffer = ByteBuffer.wrap(superblock);
        buffer.put(MAGIC.getBytes(StandardCharsets.US_ASCII));
        buffer.putInt(PAGE_SIZE);
        buffer.putInt(pageCount);
        buffer.putInt(clusterCount());
        writePage(SUPERBLOCK_PAGE, superblock);

        writePage(FAT_PAGE, new byte[PAGE_SIZE]);
        writePage(DIRECTORY_PAGE, new byte[PAGE_SIZE]);
    }

    public boolean isFormatted() {
        try {
            byte[] page = readPage(SUPERBLOCK_PAGE);
            return new String(page, 0, MAGIC.length(), StandardCharsets.US_ASCII).equals(MAGIC);
        } catch (IOException e) {
            return false;
        }
    }

        public byte[] readPage(int page) throws IOException {
        recordAccess();
        byte[] data = new byte[PAGE_SIZE];
        if (!Files.exists(file)) {
            return data;
        }
        try (FileChannel channel = FileChannel.open(file, java.nio.file.StandardOpenOption.READ)) {
            long offset = (long) page * PAGE_SIZE;
            if (channel.size() <= offset) {
                return data;
            }
            int read = 0;
            while (read < PAGE_SIZE) {
                int count = channel.read(ByteBuffer.wrap(data, read, PAGE_SIZE - read), offset + read);
                if (count <= 0) {
                    break;
                }
                read += count;
            }
        }
        return data;
    }

    public void writePage(int page, byte[] data) throws IOException {
        if (page < 0 || page >= pageCount) {
            throw new IOException("page " + page + " is outside the disk");
        }
        recordAccess();
        try (FileChannel channel = FileChannel.open(file,
                java.nio.file.StandardOpenOption.WRITE, java.nio.file.StandardOpenOption.CREATE)) {
            ByteBuffer buffer = ByteBuffer.wrap(data, 0, Math.min(PAGE_SIZE, data.length));
            long written = 0;
            while (buffer.hasRemaining()) {
                written += channel.write(buffer, (long) page * PAGE_SIZE + written);
            }
        }
    }

    private int readFat(int cluster) throws IOException {
        byte[] page = readPage(FAT_PAGE);
        return ByteBuffer.wrap(page, cluster * 4, 4).getInt();
    }

    private void writeFat(int cluster, int value) throws IOException {
        byte[] page = readPage(FAT_PAGE);
        ByteBuffer.wrap(page, cluster * 4, 4).putInt(value);
        writePage(FAT_PAGE, page);
    }

    /** Cluster 0 doubles as the "free" marker in the FAT, so allocation starts at 1. */
    private int allocateCluster() throws IOException {
        for (int cluster = 1; cluster < clusterCount(); cluster++) {
            if (readFat(cluster) == 0) {
                writeFat(cluster, -1);
                return cluster;
            }
        }
        return -1;
    }

    public List<String> listFiles() throws IOException {
        List<String> names = new ArrayList<>();
        byte[] page = readPage(DIRECTORY_PAGE);
        for (int entry = 0; entry < MAX_ENTRIES; entry++) {
            int offset = entry * 24;
            String name = new String(page, offset, 16, StandardCharsets.UTF_8).trim();
            if (name.isEmpty()) {
                continue;
            }
            int size = ByteBuffer.wrap(page, offset + 20, 4).getInt();
            names.add(name + " (" + size + " B)");
        }
        return names;
    }

    private int findEntry(String name) throws IOException {
        byte[] page = readPage(DIRECTORY_PAGE);
        for (int entry = 0; entry < MAX_ENTRIES; entry++) {
            int offset = entry * 24;
            String existing = new String(page, offset, 16, StandardCharsets.UTF_8).trim();
            if (existing.equals(name)) {
                return entry;
            }
        }
        return -1;
    }

    public void writeFile(String name, byte[] data) throws IOException {
        if (!isFormatted()) {
            throw new IOException("disk is not formatted");
        }
        byte[] page = readPage(DIRECTORY_PAGE);
        int entry = findEntry(name);
        if (entry < 0) {
            for (int candidate = 0; candidate < MAX_ENTRIES; candidate++) {
                String existing = new String(page, candidate * 24, 16, StandardCharsets.UTF_8).trim();
                if (existing.isEmpty()) {
                    entry = candidate;
                    break;
                }
            }
        }
        if (entry < 0) {
            throw new IOException("directory is full");
        }

        int offset = entry * 24;
        byte[] nameBytes = new byte[16];
        byte[] raw = name.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(raw, 0, nameBytes, 0, Math.min(16, raw.length));
        for (int i = 0; i < 16; i++) {
            page[offset + i] = nameBytes[i];
        }

        int needed = (data.length + PAGE_SIZE - 1) / PAGE_SIZE;
        int previous = -1;
        int start = ByteBuffer.wrap(page, offset + 16, 4).getInt();
        if (start > 0) {
            truncateChain(start);
        }
        for (int i = 0; i < needed; i++) {
            int cluster = allocateCluster();
            if (cluster < 0) {
                throw new IOException("disk is full");
            }
            if (previous < 0) {
                ByteBuffer.wrap(page, offset + 16, 4).putInt(cluster);
            } else {
                writeFat(previous, cluster);
            }
            previous = cluster;
            byte[] chunk = new byte[PAGE_SIZE];
            int length = Math.min(PAGE_SIZE, data.length - i * PAGE_SIZE);
            System.arraycopy(data, i * PAGE_SIZE, chunk, 0, length);
            writePage(FIRST_DATA_PAGE + cluster, chunk);
        }
        ByteBuffer.wrap(page, offset + 20, 4).putInt(data.length);
        writePage(DIRECTORY_PAGE, page);
    }

    private void truncateChain(int startCluster) throws IOException {
        int cluster = startCluster;
        while (cluster > 0) {
            int next = readFat(cluster);
            writeFat(cluster, 0);
            cluster = next;
        }
    }

    public byte[] readFile(String name) throws IOException {
        byte[] page = readPage(DIRECTORY_PAGE);
        int entry = findEntry(name);
        if (entry < 0) {
            return null;
        }
        int offset = entry * 24;
        int cluster = ByteBuffer.wrap(page, offset + 16, 4).getInt();
        int size = ByteBuffer.wrap(page, offset + 20, 4).getInt();
        List<byte[]> chunks = new ArrayList<>();
        int collected = 0;
        while (cluster > 0 && collected < size) {
            byte[] chunk = readPage(FIRST_DATA_PAGE + cluster);
            int take = Math.min(PAGE_SIZE, size - collected);
            byte[] trimmed = new byte[take];
            System.arraycopy(chunk, 0, trimmed, 0, take);
            chunks.add(trimmed);
            collected += take;
            cluster = readFat(cluster);
        }
        byte[] result = new byte[collected];
        int cursor = 0;
        for (byte[] chunk : chunks) {
            System.arraycopy(chunk, 0, result, cursor, chunk.length);
            cursor += chunk.length;
        }
        return result;
    }

    /** Reads a page through the disk's damage table, applying the wear model. */
    public byte[] readPageDamaged(int page, Map<Integer, Integer> damage, Random random) throws IOException {
        byte[] stored = readPage(page);
        int level = damage.getOrDefault(page, 0);
        if (level <= 0) {
            return stored;
        }
        byte[] result = new byte[stored.length];
        for (int i = 0; i < stored.length; i++) {
            result[i] = (byte) DiskWear.readWithDamage(stored[i] & 0xFF, level, random);
        }
        return result;
    }

    /**
     * Writes a file straight from a stream, one page at a time, so an upload of many hundreds of
     * megabytes costs a single page buffer rather than the whole file. Returns the byte count.
     */
    public long writeStreamed(String name, java.io.InputStream input, long maxBytes) throws IOException {
        if (!isFormatted()) {
            throw new IOException("disk is not formatted");
        }
        byte[] page = readPage(DIRECTORY_PAGE);
        int entry = findEntry(name);
        if (entry < 0) {
            for (int candidate = 0; candidate < MAX_ENTRIES; candidate++) {
                String existing = new String(page, candidate * 24, 16, StandardCharsets.UTF_8).trim();
                if (existing.isEmpty()) {
                    entry = candidate;
                    break;
                }
            }
        }
        if (entry < 0) {
            throw new IOException("directory is full");
        }

        int offset = entry * 24;
        int previous = -1;
        int start = java.nio.ByteBuffer.wrap(page, offset + 16, 4).getInt();
        if (start > 0) {
            truncateChain(start);
        }

        long written = 0L;
        byte[] buffer = new byte[PAGE_SIZE];
        int filled = 0;
        while (true) {
            int read = input.read(buffer, filled, PAGE_SIZE - filled);
            if (read < 0) {
                break;
            }
            filled += read;
            if (filled == PAGE_SIZE) {
                previous = writeCluster(page, offset, previous, buffer, PAGE_SIZE);
                written += PAGE_SIZE;
                filled = 0;
                if (written >= maxBytes) {
                    throw new IOException("upload limited to " + maxBytes + " bytes");
                }
            }
        }
        if (filled > 0) {
            previous = writeCluster(page, offset, previous, buffer, filled);
            written += filled;
        }

        byte[] nameBytes = new byte[16];
        byte[] raw = name.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(raw, 0, nameBytes, 0, Math.min(16, raw.length));
        System.arraycopy(nameBytes, 0, page, offset, 16);
        java.nio.ByteBuffer.wrap(page, offset + 20, 4).putInt((int) Math.min(Integer.MAX_VALUE, written));
        writePage(DIRECTORY_PAGE, page);
        return written;
    }

    private int writeCluster(byte[] directoryPage, int directoryOffset, int previous,
            byte[] buffer, int length) throws IOException {
        int cluster = allocateCluster();
        if (cluster < 0) {
            throw new IOException("disk is full while writing");
        }
        if (previous < 0) {
            java.nio.ByteBuffer.wrap(directoryPage, directoryOffset + 16, 4).putInt(cluster);
        } else {
            writeFat(previous, cluster);
        }
        byte[] page = new byte[PAGE_SIZE];
        System.arraycopy(buffer, 0, page, 0, Math.min(length, buffer.length));
        writePage(FIRST_DATA_PAGE + cluster, page);
        return cluster;
    }

    /**
     * An open file on the image. Pages are allocated and written as whole blocks arrive, so a
     * terminal can stream hundreds of megabytes through without ever holding the file. Nothing is
     * visible in the directory until {@link #commit()}, and an abandoned writer gives its clusters
     * back.
     */
    public final class StreamWriter implements AutoCloseable {
        private final String name;
        private final int entry;
        private final byte[] directory;
        private final byte[] page = new byte[PAGE_SIZE];
        private int filled;
        private int previous = -1;
        private int first = -1;
        private long written;
        private boolean finished;

        private StreamWriter(String name, int entry, byte[] directory) {
            this.name = name;
            this.entry = entry;
            this.directory = directory;
        }

        public long bytesWritten() {
            return written;
        }

        public void write(byte[] data, int offset, int length) throws IOException {
            int cursor = offset;
            int remaining = length;
            while (remaining > 0) {
                int take = Math.min(PAGE_SIZE - filled, remaining);
                System.arraycopy(data, cursor, page, filled, take);
                filled += take;
                cursor += take;
                remaining -= take;
                if (filled == PAGE_SIZE) {
                    flushPage();
                }
            }
        }

        private void flushPage() throws IOException {
            int cluster = allocateCluster();
            if (cluster < 0) {
                throw new IOException("disk is full while streaming " + name);
            }
            if (first < 0) {
                first = cluster;
            }
            if (previous >= 0) {
                writeFat(previous, cluster);
            }
            byte[] copy = new byte[PAGE_SIZE];
            System.arraycopy(page, 0, copy, 0, filled);
            writePage(FIRST_DATA_PAGE + cluster, copy);
            previous = cluster;
            written += filled;
            filled = 0;
        }

        /** Writes the last partial page and publishes the directory entry. */
        public long commit() throws IOException {
            if (finished) {
                return written;
            }
            if (filled > 0) {
                flushPage();
            }
            int offset = entry * 24;
            byte[] nameBytes = new byte[16];
            byte[] raw = name.getBytes(StandardCharsets.UTF_8);
            System.arraycopy(raw, 0, nameBytes, 0, Math.min(16, raw.length));
            System.arraycopy(nameBytes, 0, directory, offset, 16);
            java.nio.ByteBuffer.wrap(directory, offset + 16, 4).putInt(first);
            java.nio.ByteBuffer.wrap(directory, offset + 20, 4)
                    .putInt((int) Math.min(Integer.MAX_VALUE, written));
            writePage(DIRECTORY_PAGE, directory);
            finished = true;
            return written;
        }

        /** Gives the clusters back without touching the directory. */
        public void abort() throws IOException {
            if (finished) {
                return;
            }
            truncateChain(first);
            finished = true;
        }

        @Override
        public void close() throws IOException {
            if (!finished) {
                abort();
            }
        }
    }

    /** Opens a streamed file, reusing an existing directory entry when the name is already there. */
    public StreamWriter beginFile(String name) throws IOException {
        if (!isFormatted()) {
            throw new IOException("disk is not formatted");
        }
        byte[] directory = readPage(DIRECTORY_PAGE);
        int index = findEntry(name);
        if (index < 0) {
            for (int candidate = 0; candidate < MAX_ENTRIES; candidate++) {
                String existing = new String(directory, candidate * 24, 16, StandardCharsets.UTF_8).trim();
                if (existing.isEmpty()) {
                    index = candidate;
                    break;
                }
            }
        }
        if (index < 0) {
            throw new IOException("directory is full");
        }
        int start = java.nio.ByteBuffer.wrap(directory, index * 24 + 16, 4).getInt();
        if (start > 0) {
            truncateChain(start);
            java.nio.ByteBuffer.wrap(directory, index * 24 + 16, 4).putInt(0);
            java.nio.ByteBuffer.wrap(directory, index * 24 + 20, 4).putInt(0);
        }
        return new StreamWriter(name, index, directory);
    }

    public long bytesOnDisk() throws IOException {
        return Files.exists(file) ? Files.size(file) : 0L;
    }

    @Override
    public void close() {
        // Pages are written straight through, so there is nothing buffered to flush.
    }
}
