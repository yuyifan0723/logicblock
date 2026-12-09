package com.logicblock;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.loading.FMLPaths;

/**
 * The terminal: it uploads a file from the operator's machine into a disk in a bound rack.
 *
 * Two modes, because they want different things. Streaming hands each page to the disk image as it
 * arrives, so a huge file costs one page of buffer and the drive fills up while you watch. Buffered
 * keeps the transfer in a staging file first and only writes the image when the upload is complete,
 * so a half sent file never appears on the disk. Either way the staging file is the terminal's own,
 * under {@code config/logicblock/terminal}, and it is deleted when the session ends.
 */
public class TerminalBlockEntity extends ControllerBlockEntity {
    public static final int MAX_NAME_LENGTH = 16;

    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();

    private int slot;
    @Nullable
    private String session;
    /**
     * The upload left behind for other machines when the operator turns deletion off. The design says the
     * file exists during the transfer and while another device is using it, and the display side is exactly
     * that other device, so the bytes have to outlive the session rather than vanish with it.
     */
    private java.util.UUID uploadId;
    private String uploadName = "";
    private long uploadBytes;
    private String uploadFile = "";
    private boolean streaming = true;
    private boolean deleteAfter = true;
    private long declared;
    private long received;
    private int failures;

    public TerminalBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.TERMINAL_ENTITY.get(), pos, state);
    }

    /** One upload in progress, holding whatever it needs to finish or give up. */
    private static final class Session {
        final String id = UUID.randomUUID().toString();
        final UUID diskId;
        BlockPos terminal;
        final String name;
        final boolean streaming;
        final Path staging;
        long declared;
        long received;
        @Nullable
        DiskStore disk;
        @Nullable
        DiskStore.StreamWriter writer;

        Session(UUID diskId, String name, boolean streaming, Path staging) {
            this.diskId = diskId;
            this.name = name;
            this.streaming = streaming;
            this.staging = staging;
        }
    }

    public static Path stagingDirectory() {
        return FMLPaths.GAMEDIR.get().resolve("config").resolve("logicblock").resolve("terminal");
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, TerminalBlockEntity terminal) {
        terminal.tick(level);
    }

    private void tick(Level level) {
        if (!isBound() && !isScanning()) {
            requestScan(target -> level.getBlockEntity(target) instanceof DiskRackBlockEntity);
        }
    }

    public int slot() {
        return slot;
    }

    public void cycleSlot() {
        slot = (slot + 1) % DiskRackBlockEntity.MAX_DISKS;
        publish();
    }

    public boolean isStreaming() {
        return streaming;
    }

    public void toggleStreaming() {
        streaming = !streaming;
        publish();
    }

    public boolean isDeleteAfter() {
        return deleteAfter;
    }

    public void toggleDeleteAfter() {
        deleteAfter = !deleteAfter;
        publish();
    }

    /** The id the client quotes on every chunk, or null while no upload is open. */
    @Nullable
    public String sessionId() {
        return hasSession() ? session : null;
    }

    public String fileName() {
        Session existing = session == null ? null : SESSIONS.get(session);
        return existing == null ? "" : existing.name;
    }

    public boolean hasSession() {
        return session != null && SESSIONS.containsKey(session);
    }

    public long declaredBytes() {
        return declared;
    }

    public long receivedBytes() {
        return received;
    }

    public int failureCount() {
        return failures;
    }

    /** "stream" or "buffer" for the HUD and the panel. */
    public String streamingLabel() {
        return streaming ? "stream" : "buffer";
    }

    public String targetDescription() {
        DiskRackBlockEntity rack = rack();
        if (rack == null) {
            return "none";
        }
        ItemStack disk = rack.disks().size() > slot ? rack.disks().get(slot) : ItemStack.EMPTY;
        if (disk.isEmpty()) {
            return "empty bay";
        }
        return SolidStateDiskItem.getGrade(disk).serializedName + ' '
                + SolidStateDiskItem.getSizeBytes(disk) / (1024 * 1024) + "MB";
    }

    @Nullable
    private DiskRackBlockEntity rack() {
        if (bound == null || level == null || !level.isLoaded(bound)) {
            return null;
        }
        return level.getBlockEntity(bound) instanceof DiskRackBlockEntity rack ? rack : null;
    }

    @Nullable
    private ItemStack rackedDisk() {
        DiskRackBlockEntity rack = rack();
        if (rack == null || slot >= rack.disks().size()) {
            return null;
        }
        ItemStack disk = rack.disks().get(slot);
        return disk.isEmpty() ? null : disk;
    }

    /**
     * Starts a session. The name is trimmed to what a directory entry can hold and stripped of
     * separators, and the declared size must fit both the operator's upload limit and the disk.
     */
    public String begin(Player player, String rawName, long size) {
        if (hasSession()) {
            return "gui.logicblock.terminal_busy";
        }
        ItemStack disk = rackedDisk() == null ? ItemStack.EMPTY : rackedDisk();
        if (disk.isEmpty()) {
            return "gui.logicblock.terminal_no_disk";
        }
        UUID diskId = SolidStateDiskItem.getId(disk);
        if (diskId == null) {
            return "gui.logicblock.terminal_rejected";
        }
        long limit = (long) StorageSettings.terminalUploadMb() * 1024L * 1024L;
        if (size <= 0L || size > limit || size > SolidStateDiskItem.getSizeBytes(disk)) {
            failures++;
            publish();
            return "gui.logicblock.terminal_too_big";
        }
        String name = sanitize(rawName);
        try {
            Files.createDirectories(stagingDirectory());
            DiskStore store = SolidStateDiskItem.store(disk);
            if (!store.isFormatted()) {
                SolidStateDiskItem.format(disk);
                store = SolidStateDiskItem.store(disk);
            }
            Session created = new Session(diskId, name, streaming,
                    stagingDirectory().resolve(shortId() + ".part"));
            created.disk = store;
            created.declared = size;
            if (streaming) {
                created.writer = store.beginFile(name);
            } else {
                Files.deleteIfExists(created.staging);
                Files.createFile(created.staging);
            }
            created.terminal = worldPosition;
            SESSIONS.put(created.id, created);
            session = created.id;
            declared = size;
            received = 0L;
            publish();
            return null;
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Terminal at {} could not start the upload", worldPosition, e);
            failures++;
            publish();
            return "gui.logicblock.terminal_rejected";
        }
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /** Directory entries hold sixteen bytes and a slash would be a path, not a name. */
    public static String sanitize(String raw) {
        String trimmed = raw == null ? "" : raw;
        int slash = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
        if (slash >= 0) {
            trimmed = trimmed.substring(slash + 1);
        }
        StringBuilder clean = new StringBuilder(MAX_NAME_LENGTH);
        for (int i = 0; i < trimmed.length() && clean.length() < MAX_NAME_LENGTH; i++) {
            char ch = trimmed.charAt(i);
            if (ch >= 32 && ch < 127 && ch != ':') {
                clean.append(ch);
            }
        }
        return clean.isEmpty() ? "UPLOAD.BIN" : clean.toString();
    }

    /** Accepts one chunk. Out of order or over budget data is refused rather than spliced in. */
    public boolean acceptChunk(String id, long offset, byte[] data) {
        Session existing = SESSIONS.get(id);
        if (existing == null || offset != existing.received) {
            return false;
        }
        long limit = (long) StorageSettings.terminalUploadMb() * 1024L * 1024L;
        if (existing.received + data.length > Math.min(limit, existing.declared)) {
            return false;
        }
        try {
            if (existing.streaming) {
                existing.writer.write(data, 0, data.length);
            } else {
                try (OutputStream out = Files.newOutputStream(existing.staging,
                        java.nio.file.StandardOpenOption.APPEND)) {
                    out.write(data);
                }
            }
            existing.received += data.length;
            received = existing.received;
            if (existing.received == existing.declared || existing.received % (64L * 1024L) < data.length) {
                publish();
            }
            return true;
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Terminal at {} lost the upload", worldPosition, e);
            abort();
            return false;
        }
    }

    /** Closes the upload: commit what arrived, then clean the staging file away. */
    public String finish(String id) {
        Session existing = SESSIONS.get(id);
        if (existing == null) {
            return "gui.logicblock.terminal_rejected";
        }
        ItemStack disk = rackedDisk();
        if (disk == null || !existing.diskId.equals(SolidStateDiskItem.getId(disk))) {
            abort();
            return "gui.logicblock.terminal_disk_gone";
        }
        try {
            long written;
            if (existing.streaming) {
                written = existing.writer.commit();
            } else {
                try (InputStream input = Files.newInputStream(existing.staging)) {
                    written = existing.disk.writeStreamed(existing.name, input, existing.declared + 1);
                }
            }
            SolidStateDiskItem.registerWrite(disk);
            SolidStateDiskItem.notifyDiskState(level, null, disk);
            received = written;
            declared = written;
            if (deleteAfter) {
                closeSession(existing);
            } else {
                retainUpload(existing);
            }
            publish();
            return null;
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Terminal at {} could not finish the upload", worldPosition, e);
            abort();
            return "gui.logicblock.terminal_rejected";
        }
    }

    public void abort() {
        Session existing = session == null ? null : SESSIONS.get(session);
        if (existing == null) {
            return;
        }
        try {
            if (existing.writer != null) {
                existing.writer.abort();
            }
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Terminal at {} could not roll the upload back", worldPosition, e);
        }
        closeSession(existing);
        publish();
    }

    /** Drop the retained upload, including the file itself if one was kept. */
    public void clearUpload() {
        UUID cleared = uploadId;
        if (!uploadFile.isEmpty()) {
            try {
                Files.deleteIfExists(stagingDirectory().resolve(uploadFile));
            } catch (IOException e) {
                LogicBlockMod.LOGGER.warn("Terminal at {} left {} behind", worldPosition, uploadFile, e);
            }
        }
        uploadId = null;
        uploadName = "";
        uploadBytes = 0L;
        uploadFile = "";
        MemoryBudget.forgetImage(cleared);
    }

    private void closeSession(Session closing) {
        SESSIONS.remove(closing.id);
        try {
            Files.deleteIfExists(closing.staging);
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Terminal at {} left {} behind", worldPosition, closing.staging, e);
        }
        session = null;
        received = 0L;
        declared = 0L;
    }

    /**
     * Keep the staging file addressable instead of deleting it, and remember what it holds. A file kept
     * forever is exactly what the operator's disk budget exists to bound, so the claim is made here and a
     * terminal over it deletes the copy it was offered instead of storing it.
     */
    private void retainUpload(Session kept) throws IOException {
        SESSIONS.remove(kept.id);
        if (kept.disk != null && (!Files.exists(kept.staging) || Files.size(kept.staging) <= 0L)) {
            // Stream mode writes straight into the disk and leaves no local copy behind, so read the
            // committed bytes back out. A retained upload has to work in either mode.
            byte[] contents = kept.disk.readFile(kept.name);
            if (contents != null) {
                Files.createDirectories(stagingDirectory());
                Files.write(kept.staging, contents);
            }
        }
        UUID id = java.util.UUID.nameUUIDFromBytes(
                ("upload:" + worldPosition.asLong() + ":" + kept.name).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        long size = Files.exists(kept.staging) ? Files.size(kept.staging) : 0L;
        if (size <= 0L) {
            Files.deleteIfExists(kept.staging);
            session = null;
            setChanged();
            return;
        }
        if (!MemoryBudget.allowsImage(id, size)) {
            Files.deleteIfExists(kept.staging);
            failures++;
            session = null;
            setChanged();
            return;
        }
        MemoryBudget.noteImage(id, size);
        uploadId = id;
        uploadName = kept.name;
        uploadBytes = size;
        uploadFile = kept.staging.getFileName().toString();
        session = null;
        setChanged();
    }

    public java.util.UUID uploadId() {
        return uploadId;
    }

    public String uploadName() {
        return uploadName;
    }

    public long uploadBytes() {
        return uploadBytes;
    }

    /** What the microscope shows for a file this terminal is still holding for another device. */
    public String retainedLabel() {
        return uploadId == null || uploadBytes <= 0L ? "-" : uploadName + " " + uploadBytes + " B";
    }

    /**
     * The retained bytes, read from the offset the caller asked for. Returns null when nothing was kept, so
     * a display falls back to a blank frame instead of throwing on every refresh.
     */
    public byte[] readUpload(int offset, int length) {
        if (uploadFile.isEmpty() || uploadBytes <= 0L) {
            return null;
        }
        Path file = stagingDirectory().resolve(uploadFile);
        if (!Files.exists(file)) {
            return null;
        }
        byte[] out = new byte[Math.max(0, Math.min(length, (int) Math.min(Integer.MAX_VALUE, uploadBytes)))];
        try (FileChannel channel = FileChannel.open(file, java.nio.file.StandardOpenOption.READ)) {
            int read = 0;
            while (read < out.length) {
                int count = channel.read(java.nio.ByteBuffer.wrap(out, read, out.length - read),
                        (long) Math.max(0, offset) + read);
                if (count <= 0) {
                    break;
                }
                read += count;
            }
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Terminal at {} could not read back its upload", worldPosition, e);
            return null;
        }
        return out;
    }

    public void releaseSession() {
        clearUpload();
        if (session != null) {
            Session existing = SESSIONS.get(session);
            if (existing != null) {
                try {
                    if (existing.writer != null) {
                        existing.writer.abort();
                    }
                } catch (IOException ignored) {
                    // Losing the rollback here only leaves clusters allocated on a dead disk.
                }
                SESSIONS.remove(session);
                try {
                    Files.deleteIfExists(existing.staging);
                } catch (IOException ignored) {
                    // Staging files live under the mod's own folder and are safe to leave.
                }
            }
            session = null;
        }
    }

    private void publish() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    /** Shown by the panel, and by commands that report stuck sessions. */
    public Component statusLine() {
        if (!hasSession()) {
            return Component.translatable("gui.logicblock.terminal_idle", targetDescription());
        }
        return Component.translatable("gui.logicblock.terminal_progress",
                received, declared, streaming ? 1 : 0);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Slot", slot);
        tag.putString("Session", session == null ? "" : session);
        tag.putBoolean("Streaming", streaming);
        tag.putBoolean("DeleteAfter", deleteAfter);
        tag.putString("UploadName", uploadName);
        tag.putString("UploadFile", uploadFile);
        tag.putLong("UploadBytes", uploadBytes);
        if (uploadId != null) {
            tag.putUUID("UploadId", uploadId);
        }
        tag.putLong("Declared", declared);
        tag.putLong("Received", received);
        tag.putInt("Failures", failures);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        slot = Math.max(0, Math.min(DiskRackBlockEntity.MAX_DISKS - 1, tag.getInt("Slot")));
        // Only a session that still exists may be resumed by this block.
        String stored = tag.getString("Session");
        session = !stored.isEmpty() && SESSIONS.containsKey(stored) ? stored : null;
        streaming = !tag.contains("Streaming") || tag.getBoolean("Streaming");
        deleteAfter = !tag.contains("DeleteAfter") || tag.getBoolean("DeleteAfter");
        uploadName = tag.getString("UploadName");
        uploadFile = tag.getString("UploadFile");
        uploadBytes = tag.getLong("UploadBytes");
        uploadId = tag.hasUUID("UploadId") ? tag.getUUID("UploadId") : null;
        if (uploadId != null && uploadBytes > 0L) {
            MemoryBudget.noteImage(uploadId, uploadBytes);
        }
        declared = tag.getLong("Declared");
        received = tag.getLong("Received");
        failures = tag.getInt("Failures");
    }

    /** Which terminal owns an upload id, so a packet cannot land on the wrong console. */
    @Nullable
    public static BlockPos ownerOf(String id) {
        Session existing = SESSIONS.get(id);
        return existing == null ? null : existing.terminal;
    }

    /** Test and diagnostics: how many uploads are open anywhere right now. */
    public static int openSessions() {
        return SESSIONS.size();
    }

    public static void forgetAllSessions() {
        SESSIONS.clear();
    }
}
