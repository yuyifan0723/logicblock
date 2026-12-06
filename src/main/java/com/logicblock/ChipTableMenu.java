package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

public class ChipTableMenu extends AbstractContainerMenu {
    private final BlockPos pos;
    private final int slot;

    public static void open(ServerPlayer player, BlockPos pos, int slot) {
        player.openMenu(new SimpleMenuProvider(
                (containerId, inventory, p) -> new ChipTableMenu(containerId, inventory, pos, slot),
                Component.translatable("container.logicblock.chip_table")),
                buffer -> {
                    buffer.writeBlockPos(pos);
                    buffer.writeVarInt(slot);
                });
    }

    public ChipTableMenu(int containerId, Inventory inventory, BlockPos pos, int slot) {
        super(LogicBlockMod.CHIP_TABLE_MENU.get(), containerId);
        this.pos = pos;
        this.slot = slot;
    }

    public ChipTableMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(containerId, inventory, data.readBlockPos(), data.readVarInt());
    }

    public BlockPos getPos() {
        return pos;
    }

    public int getSlot() {
        return slot;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockState(pos).is(LogicBlockMod.CHIP_TABLE.get())
                && player.distanceToSqr(Vec3.atCenterOf(pos)) <= 64.0D;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
