package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Terminal panel: bind a rack, choose a bay, switch upload mode, and cancel a stuck session. */
public class TerminalMenu extends AbstractContainerMenu {
    public static final int BIND_RACK = 10;
    public static final int CLEAR_BINDING = 11;
    public static final int CYCLE_SLOT = 12;
    public static final int TOGGLE_STREAMING = 13;
    public static final int TOGGLE_DELETE_AFTER = 14;
    public static final int CANCEL = 15;

    private final BlockPos pos;

    public TerminalMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(LogicBlockMod.TERMINAL_MENU.get(), containerId);
        this.pos = pos;
    }

    public TerminalMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(containerId, inventory, data.readBlockPos());
    }

    public BlockPos getPos() {
        return pos;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockState(pos).is(LogicBlockMod.TERMINAL.get())
                && player.distanceToSqr(Vec3.atCenterOf(pos)) <= 64.0D
                && player.level().getBlockEntity(pos) instanceof TerminalBlockEntity;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player) || !(player.level().getBlockEntity(pos) instanceof TerminalBlockEntity terminal)) {
            return false;
        }
        switch (id) {
            case BIND_RACK -> terminal.bindNearest(
                    target -> player.level().getBlockEntity(target) instanceof DiskRackBlockEntity);
            case CLEAR_BINDING -> terminal.clearBinding();
            case CYCLE_SLOT -> terminal.cycleSlot();
            case TOGGLE_STREAMING -> terminal.toggleStreaming();
            case TOGGLE_DELETE_AFTER -> terminal.toggleDeleteAfter();
            case CANCEL -> terminal.abort();
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Closing the panel abandons an unfinished upload rather than leaving it half written. */
    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!player.level().isClientSide
                && player.level().getBlockEntity(pos) instanceof TerminalBlockEntity terminal) {
            terminal.abort();
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
