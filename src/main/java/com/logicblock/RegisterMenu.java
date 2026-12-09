package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

public class RegisterMenu extends AbstractContainerMenu {
    public static final int UP_FACE = 10;
    public static final int DOWN_FACE = 11;
    public static final int BUS_OUT_FACE = 12;
    public static final int BUS_IN_FACE = 13;
    public static final int HALT = 14;
    public static final int CLOCK_SLOWER = 30;
    public static final int CLOCK_FASTER = 31;
    public static final int CLOCK_PAUSE = 32;
    public static final int CLOCK_STEP = 33;

    private final BlockPos pos;

    public RegisterMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(LogicBlockMod.SHIFT_REGISTER_MENU.get(), containerId);
        this.pos = pos;
    }

    public RegisterMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(containerId, inventory, data.readBlockPos());
    }

    public BlockPos getPos() {
        return pos;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockState(pos).is(LogicBlockMod.SHIFT_REGISTER.get())
                && player.distanceToSqr(Vec3.atCenterOf(pos)) <= 64.0D
                && player.level().getBlockEntity(pos) instanceof ShiftRegisterBlockEntity;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player)
                || !(player.level().getBlockEntity(pos) instanceof ShiftRegisterBlockEntity register)) {
            return false;
        }
        switch (id) {
            case UP_FACE -> register.cycleUpFace();
            case DOWN_FACE -> register.cycleDownFace();
            case BUS_OUT_FACE -> register.cycleBusOutFace();
            case BUS_IN_FACE -> register.cycleBusInFace();
            case HALT -> register.halt();
            case CLOCK_SLOWER -> register.clock().changeDivider(1);
            case CLOCK_FASTER -> register.clock().changeDivider(-1);
            case CLOCK_PAUSE -> register.clock().togglePaused();
            case CLOCK_STEP -> register.clock().requestStep();
            default -> {
                return false;
            }
        }
        register.onConfigurationChanged();
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
