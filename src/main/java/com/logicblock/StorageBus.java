package com.logicblock;

import javax.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Which storage devices a machine can see through the wide bus, and the regions they offer.
 *
 * This is the boundary the design asks for. Rather than every device knowing every other device, a
 * machine asks the bus it is plugged into what is hanging off it, and the answer is a list of named
 * regions it can then splice into a segment list. Only the high throughput cable carries this, since
 * it is the one with no loss and enough width to move a frame, and a plain fixed width cable stays
 * a signal path rather than an address space.
 *
 * Discovery walks the cable run, which is not cheap, so the answer is cached against the network
 * epoch: it is recomputed when a cable or a device changes and reused otherwise, exactly like the
 * signal resolution.
 */
public final class StorageBus {
    /** One region of one device that a controller or terminal may bind. */
    public record DeviceRef(int kind, UUID id, String label, BlockPos pos, long sizeBytes) {
    }

    private static final Map<BlockPos, Cached> CACHE = new LinkedHashMap<>();
    private static final int CACHE_LIMIT = 128;

    private StorageBus() {
    }

    private record Cached(long epoch, List<DeviceRef> devices) {
    }

    /** Devices reachable from {@code pos} through high throughput cable, plus direct neighbours. */
    public static List<DeviceRef> devices(ServerLevel level, BlockPos pos) {
        long epoch = CableNetwork.epochOf(level);
        Cached cached = CACHE.get(pos);
        if (cached != null && cached.epoch() == epoch) {
            return cached.devices();
        }

        List<DeviceRef> found = new ArrayList<>();
        java.util.Set<java.util.UUID> seen = new java.util.HashSet<>();
        // A device plugged straight into the machine counts, with no cable in between.
        for (Direction direction : Direction.values()) {
            if (level.isLoaded(pos.relative(direction))) {
                collect(level.getBlockEntity(pos.relative(direction)), found, seen);
            }
        }
        // Only the wide bus carries addresses. A fixed width cable is a signal path, and walking it
        // here would make a lossy four bit run look like shared storage.
        for (Direction direction : Direction.values()) {
            BlockPos probe = pos.relative(direction);
            CableBlockEntity neighbour = asCable(level, probe);
            if (neighbour == null || neighbour.getCableType() != CableType.HIGH_THROUGHPUT) {
                continue;
            }
            for (BlockEntity machine : CableNetwork.attachedMachines(level, probe,
                    CableType.HIGH_THROUGHPUT)) {
                collect(machine, found, seen);
            }
        }

        if (CACHE.size() > CACHE_LIMIT) {
            CACHE.clear();
        }
        CACHE.put(pos, new Cached(epoch, found));
        return found;
    }

    private static CableBlockEntity asCable(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof CableBlockEntity cable ? cable : null;
    }

    private static void collect(BlockEntity entity, List<DeviceRef> into,
            java.util.Set<java.util.UUID> seen) {
        if (entity instanceof MemoryBankBlockEntity bank) {
            long capacity = bank.capacityBytes();
            if (seen.add(bank.storeId())) {
                into.add(new DeviceRef(Segment.KIND_MEMORY, bank.storeId(),
                        "memory " + Math.max(1, (int) (capacity / 1024)) + "KB",
                        bank.getBlockPos(), capacity));
            }
            return;
        }
        if (entity instanceof DiskRackBlockEntity rack) {
            for (ItemStack disk : rack.disks()) {
                if (disk.isEmpty()) {
                    continue;
                }
                UUID id = SolidStateDiskItem.getId(disk);
                if (id == null) {
                    continue;
                }
                if (seen.add(id)) {
                    into.add(new DeviceRef(Segment.KIND_DISK, id,
                            SolidStateDiskItem.getGrade(disk).serializedName.toUpperCase() + ' '
                                    + Math.max(1, SolidStateDiskItem.getSizeBytes(disk)
                                            / (1024 * 1024)) + "MB",
                            rack.getBlockPos(), SolidStateDiskItem.getSizeBytes(disk)));
                }
            }
        }
    }

    /**
     * A whole device as one segment, clamped to what the device actually holds. Callers who want a
     * partial region build the segment themselves, which keeps this honest about sizes.
     */
    public static Segment segmentFor(DeviceRef ref) {
        int length = (int) Math.max(1L, Math.min(ref.sizeBytes(), SegmentStore.MAX_REQUEST_BYTES));
        return new Segment(ref.kind(), ref.id().toString(), 0L, length);
    }

    /**
     * The devices a single block contributes to the bus. A disk rack answers with every disk it holds, a bank
     * with its own store, and anything that is not storage with nothing, which is how a link knows whether the
     * block under the cursor is worth attaching.
     */
    public static java.util.List<DeviceRef> devicesAt(@Nullable BlockEntity entity) {
        java.util.List<DeviceRef> refs = new java.util.ArrayList<>();
        if (entity != null) {
            collect(entity, refs, new java.util.HashSet<>());
        }
        return refs;
    }

    /** Wipe the cache, which tests and chunk unloads need. */
    public static void invalidate() {
        CACHE.clear();
    }

    public static int cachedEntries() {
        return CACHE.size();
    }
}
