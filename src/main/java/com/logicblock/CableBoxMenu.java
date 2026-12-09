package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

public class CableBoxMenu extends AbstractContainerMenu {
    public static final int COLOR_BASE = 10;
    public static final int WIDTH_BASE = 20;
    public static final int OFFSET_BASE = 30;

    private final BlockPos pos;

    public CableBoxMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(LogicBlockMod.CABLE_BOX_MENU.get(), containerId);
        this.pos = pos;
    }

    public CableBoxMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(containerId, inventory, data.readBlockPos());
    }

    public BlockPos getPos() {
        return pos;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockState(pos).is(LogicBlockMod.CABLE_BOX.get())
                && player.distanceToSqr(Vec3.atCenterOf(pos)) <= 64.0D
                && player.level().getBlockEntity(pos) instanceof CableBoxBlockEntity;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player) || !(player.level().getBlockEntity(pos) instanceof CableBoxBlockEntity box)) {
            return false;
        }
        int face = id % 10;
        if (face < 0 || face >= CableBoxBlockEntity.FACES) {
            return false;
        }
        if (id < CableBoxMenu.COLOR_BASE) {
            box.cycleRole(face);
        } else if (id < WIDTH_BASE) {
            box.cycleColor(face);
        } else if (id < OFFSET_BASE) {
            box.cycleWidth(face);
        } else {
            box.cycleOffset(face);
        }
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
