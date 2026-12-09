package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Opens the keyboard capture panel; the keys themselves travel as payloads. */
public class KeyboardMenu extends AbstractContainerMenu {
    private final BlockPos pos;

    public KeyboardMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(LogicBlockMod.KEYBOARD_MENU.get(), containerId);
        this.pos = pos;
    }

    public KeyboardMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(containerId, inventory, data.readBlockPos());
    }

    public BlockPos getPos() {
        return pos;
    }

    @Override
    public boolean stillValid(Player player) {
        var state = player.level().getBlockState(pos);
        return (state.is(LogicBlockMod.KEYBOARD.get()) || state.is(LogicBlockMod.MOUSE.get()))
                && player.distanceToSqr(Vec3.atCenterOf(pos)) <= 64.0D;
    }

    /** While this menu is open the device is held, so closing it lets go. */
    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!player.level().isClientSide && player.level().getBlockEntity(pos) instanceof InputDeviceBE device) {
            device.release();
        }
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player) || !(player.level().getBlockEntity(pos) instanceof InputDeviceBE device)) {
            return false;
        }
        if (id == 10) {
            device.cycleOutputFace();
            return true;
        }
        if (id == 11) {
            device.release();
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
