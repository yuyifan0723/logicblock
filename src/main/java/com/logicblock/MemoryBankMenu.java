package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

public class MemoryBankMenu extends AbstractContainerMenu {
    public static final int INPUT_FACE_BASE = 10;
    public static final int OUTPUT_FACE_BASE = 20;
    public static final int EJECT_STICK = 30;

    private final BlockPos pos;

    public MemoryBankMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(LogicBlockMod.MEMORY_BANK_MENU.get(), containerId);
        this.pos = pos;
    }

    public MemoryBankMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(containerId, inventory, data.readBlockPos());
    }

    public BlockPos getPos() {
        return pos;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockState(pos).is(LogicBlockMod.MEMORY_BANK.get())
                && player.distanceToSqr(Vec3.atCenterOf(pos)) <= 64.0D
                && player.level().getBlockEntity(pos) instanceof MemoryBankBlockEntity;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player) || !(player.level().getBlockEntity(pos) instanceof MemoryBankBlockEntity bank)) {
            return false;
        }
        if (id == EJECT_STICK) {
            ItemStack ejected = bank.ejectStick();
            if (ejected != null && !player.getInventory().add(ejected)) {
                player.drop(ejected, false);
            }
            return true;
        }
        if (id < OUTPUT_FACE_BASE) {
            bank.cycleInputFace();
            return true;
        }
        if (id < EJECT_STICK) {
            bank.cycleOutputFace();
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
