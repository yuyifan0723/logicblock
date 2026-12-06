package com.logicblock;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Lets wrench-like tools from other mods (Create, etc.) pick up circuit blocks with
 * sneak + right-click, using the common {@code c:tools/wrench} tag plus a name fallback.
 */
@EventBusSubscriber(modid = LogicBlockMod.MODID)
public final class ModCompat {
    private ModCompat() {
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || !player.isShiftKeyDown()) {
            return;
        }
        if (stack.getItem() instanceof WrenchItem) {
            return;
        }
        if (!isWrench(stack)) {
            return;
        }
        if (!(event.getLevel().getBlockEntity(event.getPos()) instanceof CircuitBlockEntity circuit)) {
            return;
        }

        if (!event.getLevel().isClientSide) {
            ItemStack item = circuit.createItem();
            event.getLevel().removeBlock(event.getPos(), false);
            if (!player.getInventory().add(item)) {
                net.minecraft.world.level.block.Block.popResource(event.getLevel(), event.getPos(), item);
            }
            player.displayClientMessage(
                    Component.translatable("message.logicblock.circuit_picked", circuit.getCircuit().name)
                            .withStyle(ChatFormatting.GRAY), true);
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private static boolean isWrench(ItemStack stack) {
        if (stack.is(Tags.Items.TOOLS_WRENCH)) {
            return true;
        }
        // Fallback for wrench tools that are not tagged in the common namespace.
        return stack.getItem().builtInRegistryHolder().key().location().getPath().contains("wrench");
    }
}
