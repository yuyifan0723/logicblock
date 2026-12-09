package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

public class DiskRackMenu extends AbstractContainerMenu {
    public static final int SELECT_BASE = 0;
    public static final int EJECT = 20;
    public static final int PAGE_BACK = 21;
    public static final int PAGE_FORWARD = 22;
    public static final int FORMAT = 23;
    public static final int SHIP_NOW = 24;
    public static final int TOGGLE_PUMP = 25;
    public static final int CYCLE_SHIP_FACE = 26;
    public static final int CYCLE_PERIOD = 27;
    public static final int INSTALL_PROGRAM = 28;
    public static final int CLEAR_PROGRAM = 29;
    public static final int CYCLE_INPUT_FACE = 30;
    public static final int CYCLE_OUTPUT_FACE = 31;

    private final BlockPos pos;

    public DiskRackMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(LogicBlockMod.DISK_RACK_MENU.get(), containerId);
        this.pos = pos;
    }

    public DiskRackMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(containerId, inventory, data.readBlockPos());
    }

    public BlockPos getPos() {
        return pos;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockState(pos).is(LogicBlockMod.DISK_RACK.get())
                && player.distanceToSqr(Vec3.atCenterOf(pos)) <= 64.0D
                && player.level().getBlockEntity(pos) instanceof DiskRackBlockEntity;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player) || !(player.level().getBlockEntity(pos) instanceof DiskRackBlockEntity rack)) {
            return false;
        }
        if (id >= SELECT_BASE && id < SELECT_BASE + DiskRackBlockEntity.MAX_DISKS) {
            rack.selectDisk(id - SELECT_BASE);
            return true;
        }
        switch (id) {
            case EJECT -> {
                ItemStack ejected = rack.ejectDisk();
                if (ejected != null) {
                    if (!player.getInventory().add(ejected)) {
                        player.drop(ejected, false);
                    }
                }
            }
            case PAGE_BACK -> rack.movePage(-1);
            case PAGE_FORWARD -> rack.movePage(1);
            case FORMAT -> rack.formatSelected(player);
            case SHIP_NOW -> rack.shipWindow();
            case TOGGLE_PUMP -> rack.togglePump();
            case CYCLE_SHIP_FACE -> rack.cycleShipFace();
            case CYCLE_PERIOD -> rack.cyclePumpPeriod();
            case INSTALL_PROGRAM -> {
                // Held in hand rather than consumed: the chip is a configuration, not an ingredient.
                if (!rack.installProgram(player.getMainHandItem())) {
                    return false;
                }
                LogicBlockMod.STORAGE_EVENT.get().fire(player, StorageEventTrigger.PROGRAM_MACHINE);
            }
            case CLEAR_PROGRAM -> rack.clearProgram();
            case CYCLE_INPUT_FACE -> rack.cycleInputFace();
            case CYCLE_OUTPUT_FACE -> rack.cycleOutputFace();
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
