package com.logicblock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Disk rack: a shelf of up to eight solid state disks with an inspector on the front.
 *
 * A disk keeps its identity in the item and its contents in a sparse image file, so the rack
 * itself never holds data. It only holds a 256 byte window of whichever disk is selected, which
 * is what the panel draws as hex and what an operator edits when chasing a bad block. Writes go
 * back through the item so the endurance model still applies: every write costs the disk, and a
 * page that has been rewritten too often starts returning garbage.
 */
public class DiskRackBlockEntity extends BlockEntity {
    public static final int MAX_DISKS = 8;
    public static final int WINDOW_BYTES = 256;

    private final List<ItemStack> disks = new ArrayList<>();
    private int selected;
    private int viewOffset;
    private byte[] viewBytes = new byte[WINDOW_BYTES];
    private List<String> fileList = List.of();

    public DiskRackBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.DISK_RACK_ENTITY.get(), pos, state);
        for (int i = 0; i < MAX_DISKS; i++) {
            disks.add(ItemStack.EMPTY);
        }
    }

    public List<ItemStack> disks() {
        return disks;
    }

    public int selected() {
        return selected;
    }

    public ItemStack selectedDisk() {
        return selected >= 0 && selected < disks.size() ? disks.get(selected) : ItemStack.EMPTY;
    }

    public int viewOffset() {
        return viewOffset;
    }

    public byte[] viewBytes() {
        return viewBytes;
    }

    public List<String> files() {
        return fileList;
    }

    public boolean insertDisk(ItemStack stack) {
        if (!(stack.getItem() instanceof SolidStateDiskItem)) {
            return false;
        }
        for (int i = 0; i < disks.size(); i++) {
            if (disks.get(i).isEmpty()) {
                disks.set(i, stack.copyWithCount(1));
                stack.shrink(1);
                selected = i;
                showPage(0);
                onConfigurationChanged();
                return true;
            }
        }
        return false;
    }

    /**
     * Takes the disk out of a bay and hands it to the caller, which is the only way it can still
     * be read afterwards: an inventory would consume the stack it accepted.
     */
    @Nullable
    public ItemStack ejectDisk() {
        return ejectDisk(selected);
    }

    @Nullable
    public ItemStack ejectDisk(int slot) {
        if (slot < 0 || slot >= disks.size() || disks.get(slot).isEmpty()) {
            return null;
        }
        ItemStack removed = disks.get(slot);
        disks.set(slot, ItemStack.EMPTY);
        showPage(0);
        onConfigurationChanged();
        return removed;
    }

    public void selectDisk(int slot) {
        if (slot >= 0 && slot < disks.size()) {
            selected = slot;
            showPage(0);
            onConfigurationChanged();
        }
    }

    /** Loads the 256 byte window the panel shows, reading through the disk's damage table. */
    public void showPage(int offset) {
        java.util.Arrays.fill(viewBytes, (byte) 0);
        fileList = List.of();
        ItemStack disk = selectedDisk();
        if (disk.isEmpty()) {
            viewOffset = 0;
            setChanged();
            return;
        }
        int pages = Math.max(1, SolidStateDiskItem.diskPages(disk));
        int maxPage = Math.max(0, (pages * DiskStore.PAGE_SIZE - WINDOW_BYTES) / DiskStore.PAGE_SIZE);
        viewOffset = Math.max(0, Math.min(maxPage, offset / DiskStore.PAGE_SIZE)) * DiskStore.PAGE_SIZE;
        try (DiskStore store = SolidStateDiskItem.store(disk)) {
            int firstPage = viewOffset / DiskStore.PAGE_SIZE;
            for (int i = 0; i < WINDOW_BYTES; i += DiskStore.PAGE_SIZE) {
                byte[] page = store.readPage(firstPage + i / DiskStore.PAGE_SIZE);
                System.arraycopy(page, 0, viewBytes, i, Math.min(DiskStore.PAGE_SIZE, WINDOW_BYTES - i));
            }
            fileList = store.isFormatted() ? store.listFiles() : List.of();
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Disk rack at {} could not read the selected disk", worldPosition, e);
        }
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public void movePage(int direction) {
        showPage(viewOffset + direction * WINDOW_BYTES);
    }

    /**
     * Edits one byte of the image. The write goes back through the item so it costs the disk an
     * erase cycle and can itself produce new damage.
     */
    public boolean writeByte(@Nullable Player player, int address, int value) {
        ItemStack disk = selectedDisk();
        if (disk.isEmpty() || address < 0 || address >= WINDOW_BYTES + viewOffset) {
            return false;
        }
        int absolute = viewOffset + address;
        int page = absolute / DiskStore.PAGE_SIZE;
        int within = absolute % DiskStore.PAGE_SIZE;
        try (DiskStore store = SolidStateDiskItem.store(disk)) {
            byte[] data = store.readPage(page);
            if (within >= data.length) {
                return false;
            }
            data[within] = (byte) (value & 0xFF);
            store.writePage(page, data);
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Disk rack at {} could not write byte {}", worldPosition, absolute, e);
            return false;
        }
        SolidStateDiskItem.registerWrite(disk);
        if (player != null) {
            SolidStateDiskItem.notifyDiskState(level, player, disk);
        }
        showPage(viewOffset);
        return true;
    }

    public boolean formatSelected(@Nullable Player player) {
        ItemStack disk = selectedDisk();
        if (disk.isEmpty()) {
            return false;
        }
        try {
            SolidStateDiskItem.format(disk);
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Disk rack at {} could not format the disk", worldPosition, e);
            return false;
        }
        if (player != null) {
            SolidStateDiskItem.notifyDiskState(level, player, disk);
        }
        showPage(viewOffset);
        return true;
    }

    private void onConfigurationChanged() {
        setChanged();
        if (level != null && !level.isClientSide) {
            // The rack advertises its disks on the wide bus, so adding or removing one changes what
            // terminals and controllers are allowed to see.
            CableNetwork.bump(level);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** Used by tests: the rack is the operator's station, so it drives the wear bookkeeping. */
    public int totalWrites() {
        int total = 0;
        for (ItemStack disk : disks) {
            if (!disk.isEmpty()) {
                total += (int) Math.min(Integer.MAX_VALUE, SolidStateDiskItem.getWrites(disk));
            }
        }
        return total;
    }

    public void dropContents(@Nullable Player player) {
        if (level == null || level.isClientSide) {
            return;
        }
        for (ItemStack disk : disks) {
            if (!disk.isEmpty()) {
                Block.popResource(level, worldPosition, disk);
            }
        }
        disks.replaceAll(disk -> ItemStack.EMPTY);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Selected", selected);
        tag.putInt("ViewOffset", viewOffset);
        tag.putByteArray("ViewBytes", viewBytes);
        ListTag slots = new ListTag();
        for (int bay = 0; bay < disks.size(); bay++) {
            ItemStack disk = disks.get(bay);
            if (disk.isEmpty()) {
                // An empty stack cannot be encoded at all in this version, so it is simply absent.
                continue;
            }
            CompoundTag entry = new CompoundTag();
            entry.putInt("Bay", bay);
            entry.put("Stack", disk.save(registries, new CompoundTag()));
            slots.add(entry);
        }
        tag.put("Disks", slots);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        selected = Math.max(0, Math.min(MAX_DISKS - 1, tag.getInt("Selected")));
        viewOffset = tag.getInt("ViewOffset");
        byte[] window = tag.getByteArray("ViewBytes");
        if (window.length == WINDOW_BYTES) {
            viewBytes = window;
        }
        disks.clear();
        while (disks.size() < MAX_DISKS) {
            disks.add(ItemStack.EMPTY);
        }
        for (Tag raw : tag.getList("Disks", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) raw;
            int bay = entry.getInt("Bay");
            if (bay < 0 || bay >= MAX_DISKS) {
                continue;
            }
            disks.set(bay, ItemStack.parseOptional(registries, entry.getCompound("Stack")));
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection connection,
            ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        this.loadWithComponents(packet.getTag(), registries);
        if (level instanceof net.minecraft.client.multiplayer.ClientLevel clientLevel) {
            int sx = net.minecraft.core.SectionPos.blockToSectionCoord(worldPosition.getX());
            int sy = net.minecraft.core.SectionPos.blockToSectionCoord(worldPosition.getY());
            int sz = net.minecraft.core.SectionPos.blockToSectionCoord(worldPosition.getZ());
            clientLevel.setSectionDirtyWithNeighbors(sx, sy, sz);
        }
    }
}
