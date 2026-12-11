package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

/**
 * The one way a block opens its panel.
 *
 * <p>Every menu in this mod is placed at a block, so its client side constructor reads a position back out of
 * the open-screen buffer. {@code openMenu(provider)} without a writer sends that buffer empty, the client
 * constructor throws on the missing value and the connection is dropped with a protocol error - which is what
 * right clicking a cable box did before this helper existed. Routing the opens through here means the write and
 * the read cannot drift apart by accident, and {@code MenuRoundTripGameTests} proves they agree for each menu.
 */
final class Menus {
    /** Builds the menu the way a {@code MenuSupplier} would, with the position already known. */
    interface Factory {
        AbstractContainerMenu create(int containerId, Inventory inventory, BlockPos pos);
    }

    private Menus() {
    }

    static void openBlock(ServerPlayer player, BlockPos pos, Component title, Factory factory) {
        player.openMenu(new SimpleMenuProvider(
                        (containerId, inventory, serverPlayer) -> factory.create(containerId, inventory, pos),
                        title),
                buffer -> buffer.writeBlockPos(pos));
    }
}
