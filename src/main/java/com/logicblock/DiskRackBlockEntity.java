package com.logicblock;

import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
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
public class DiskRackBlockEntity extends BlockEntity implements Clocked {
    public static final int MAX_DISKS = 8;
    public static final int WINDOW_BYTES = 256;
    private static final Direction[] DIRECTIONS = Direction.values();

    private final List<ItemStack> disks = new ArrayList<>();
    private int selected;
    private int viewOffset;
    private byte[] viewBytes = new byte[WINDOW_BYTES];
    private List<String> fileList = List.of();
    private List<String> partitionList = List.of();

    /** The shipping side: where a page goes when the rack is asked to hand it over. */
    private Direction shipFace = Direction.UP;
    private boolean pumping;
    private int pumpPeriod = 4;
    private int pumpCountdown;
    private final ClockLine clockLine = new ClockLine();
    private long windowsShipped;

    /** The facing side: a word on the input face is a page number, unless a program says otherwise. */
    private int inputFace = Direction.WEST.ordinal();
    private int outputFace = Direction.EAST.ordinal();
    private final MachineProgram.Slot program = new MachineProgram.Slot();
    private BigInteger lastSeen = BigInteger.ZERO;

    /**
     * The face this machine takes its clock from, or null when no clock line is plugged in. Machines no longer
     * keep their own tempo: they step when the line on this face changes, which is what makes two stores in one
     * circuit move together instead of each counting its own ticks.
     */
    @javax.annotation.Nullable
    private net.minecraft.core.Direction clockFace;

    @Override
    @javax.annotation.Nullable
    public net.minecraft.core.Direction clockFace() {
        return clockFace;
    }

    @Override
    public boolean isClockFace(net.minecraft.core.Direction face) {
        return clockFace == face;
    }

    @Override
    public void setClockFace(@javax.annotation.Nullable net.minecraft.core.Direction face) {
        this.clockFace = face;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    public DiskRackBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.DISK_RACK_ENTITY.get(), pos, state);
        for (int i = 0; i < MAX_DISKS; i++) {
            disks.add(ItemStack.EMPTY);
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, DiskRackBlockEntity rack) {
        if (level.isClientSide) {
            return;
        }
        rack.followBus(level);
        if (!rack.pumping) {
            return;
        }
        // A rack with a clock line ships one window per edge; without one it keeps its own period.
        boolean ready = rack.clockFace() != null
                ? rack.clockLine.step(level, pos, rack.clockFace())
                : --rack.pumpCountdown <= 0;
        if (!ready) {
            return;
        }
        rack.pumpCountdown = Math.max(1, rack.pumpPeriod);
        // A pump that cannot reach anything stops rather than spinning, so a pulled drive or a
        // moved store does not leave the rack reading disks for nothing.
        if (rack.shipWindow() == 0) {
            rack.pumping = false;
            rack.setChanged();
            return;
        }
        rack.advancePage();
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

    /** The partition table of the selected disk, for the panel line the design calls for. */
    public List<String> partitions() {
        return partitionList;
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
            List<String> parts = new ArrayList<>();
            for (DiskStore.Partition partition : store.partitions()) {
                parts.add(partition.name() + "@" + partition.firstCluster() + "+" + partition.clusters());
            }
            partitionList = List.copyOf(parts);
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

    /** Next page, wrapping at the end of the disk so a pump can loop a clip. */
    public void advancePage() {
        ItemStack disk = selectedDisk();
        if (disk.isEmpty()) {
            return;
        }
        int pages = Math.max(1, SolidStateDiskItem.diskPages(disk));
        int next = viewOffset / DiskStore.PAGE_SIZE + 1;
        showPage((next % pages) * DiskStore.PAGE_SIZE);
    }

    public Direction shipFace() {
        return shipFace;
    }

    public void cycleShipFace() {
        shipFace = DIRECTIONS[(shipFace.ordinal() + 1) % DIRECTIONS.length];
        onConfigurationChanged();
    }

    public boolean isPumping() {
        return pumping;
    }

    public boolean togglePump() {
        pumping = !pumping;
        pumpCountdown = 0;
        setChanged();
        return pumping;
    }

    public int pumpPeriod() {
        return pumpPeriod;
    }

    /** Ticks between shipped pages, cycled so a slow wall and a fast one can both be served. */
    public void cyclePumpPeriod() {
        pumpPeriod = switch (pumpPeriod) {
            case 1 -> 2;
            case 2 -> 4;
            case 4 -> 8;
            case 8 -> 16;
            default -> 1;
        };
        setChanged();
    }

    public long windowsShipped() {
        return windowsShipped;
    }

    public int inputFace() {
        return inputFace;
    }

    public int outputFace() {
        return outputFace;
    }

    public void cycleInputFace() {
        inputFace = (inputFace + 1) % Direction.values().length;
        lastSeen = BigInteger.ZERO;
        onConfigurationChanged();
    }

    public void cycleOutputFace() {
        outputFace = (outputFace + 1) % Direction.values().length;
        onConfigurationChanged();
    }

    /** Burn a drawn design into the rack so the bus word means something other than a page number. */
    public boolean installProgram(ItemStack stack) {
        if (!program.install(stack)) {
            return false;
        }
        lastSeen = BigInteger.ZERO;
        onConfigurationChanged();
        return true;
    }

    public void clearProgram() {
        program.clear();
        lastSeen = BigInteger.ZERO;
        onConfigurationChanged();
    }

    public String programLabel() {
        return program.label();
    }

    /** A new word on the input face is a seek, unless the program turns it into something else. */
    private void followBus(Level level) {
        BigInteger raw = CableNetwork.machineValueAt(level, worldPosition,
                Direction.values()[Math.abs(inputFace) % Direction.values().length], 32);
        if (raw == null || raw.equals(lastSeen) || selectedDisk().isEmpty()) {
            return;
        }
        lastSeen = raw;
        seek(raw);
    }

    /**
     * The whole of the bus facing behaviour, kept in one place so a test can drive it: the word, after
     * whatever the program does to it, is the page to show.
     */
    public void seek(BigInteger word) {
        BigInteger pageWord = program.apply(word);
        int pages = Math.max(1, SolidStateDiskItem.diskPages(selectedDisk()));
        int page = Math.floorMod(pageWord.intValue(), pages);
        if (page * DiskStore.PAGE_SIZE != viewOffset) {
            showPage(page * DiskStore.PAGE_SIZE);
        }
    }

    /** Where the rack is in the disk, which is what the wide bus gets to see. */
    @Nullable
    public BigInteger emittedValueForFace(int face, int cableBits) {
        if (face != outputFace) {
            return null;
        }
        int bits = Math.max(1, Math.min(32, cableBits));
        return BigInteger.valueOf(viewOffset / DiskStore.PAGE_SIZE)
                .and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
    }

    public int getFaceStrength(int face) {
        BigInteger value = emittedValueForFace(face, 4);
        return value == null ? 0 : value.intValue() & 15;
    }

    /**
     * Hand the window the rack is showing to the live store on the ship face, which is the only way a
     * disk takes part in a display. Reading a drive frame by frame would make a worn, block oriented
     * device do a frame buffer's job; copying it into a register lets the wall read fast memory instead.
     */
    public int shipWindow() {
        if (level == null || viewBytes.length == 0) {
            return 0;
        }
        BlockEntity target = level.getBlockEntity(worldPosition.relative(shipFace));
        int written = 0;
        if (target instanceof ShiftRegisterBlockEntity register) {
            written = register.loadWindow(viewBytes, viewOffset);
        } else if (target instanceof MemoryBankBlockEntity bank) {
            written = bank.loadWindow(viewBytes, viewOffset);
        }
        if (written > 0) {
            windowsShipped++;
            setChanged();
            if (!level.isClientSide) {
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                        Block.UPDATE_CLIENTS);
                CableNetwork.bump(level);
            }
        }
        return written;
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
        ClockFaceTag.write(tag, clockFace);
        tag.putInt("Selected", selected);
        tag.putInt("ViewOffset", viewOffset);
        tag.putByteArray("ViewBytes", viewBytes);
        tag.putInt("ShipFace", shipFace.ordinal());
        tag.putBoolean("Pumping", pumping);
        tag.putInt("PumpPeriod", pumpPeriod);
        tag.putLong("WindowsShipped", windowsShipped);
        tag.putInt("InputFace", inputFace);
        tag.putInt("OutputFace", outputFace);
        program.save(tag);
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
        clockFace = ClockFaceTag.read(tag);
        selected = Math.max(0, Math.min(MAX_DISKS - 1, tag.getInt("Selected")));
        viewOffset = tag.getInt("ViewOffset");
        byte[] window = tag.getByteArray("ViewBytes");
        if (window.length == WINDOW_BYTES) {
            viewBytes = window;
        }
        shipFace = DIRECTIONS[Math.abs(tag.getInt("ShipFace")) % DIRECTIONS.length];
        pumping = tag.getBoolean("Pumping");
        pumpPeriod = Math.max(1, tag.getInt("PumpPeriod"));
        pumpCountdown = pumpPeriod;
        windowsShipped = tag.getLong("WindowsShipped");
        inputFace = Math.abs(tag.getInt("InputFace")) % Direction.values().length;
        outputFace = Math.abs(tag.getInt("OutputFace")) % Direction.values().length;
        program.load(tag);
        lastSeen = BigInteger.ZERO;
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
        CompoundTag tag = saveWithoutMetadata(registries);
        program.stripDesign(tag);
        return tag;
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
