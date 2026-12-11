package com.logicblock;

import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * The portable microscope. Wearing it shows what the block you are looking at actually holds: bus
 * colours and values on each face of a circuit, the width and remaining reach of a cable, the depth
 * of a register's DMA queue, the bad page count of a disk.
 */
public class MicroscopeItem extends ArmorItem implements LensBearing {
    /**
     * The armour tooltip block - defence points and the "when equipped in the head slot" line - describes
     * combat gear. This is a tool that merely occupies the head slot and grants no protection, so the
     * attributes are reported as empty and the tooltip keeps only what the mod itself says.
     */
    @Override
    public net.minecraft.world.item.component.ItemAttributeModifiers getDefaultAttributeModifiers(
            net.minecraft.world.item.ItemStack stack) {
        return net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY;
    }

    public MicroscopeItem(net.minecraft.core.Holder<ArmorMaterial> material, Properties properties) {
        super(material, ArmorItem.Type.HELMET, properties);
    }

    /** True when the player is wearing it, which is the only way the HUD appears. */
    public static boolean wornBy(@Nullable Player player) {
        if (player == null) {
            return false;
        }
        return hasLens(player.getItemBySlot(EquipmentSlot.HEAD));
    }

    /** The trinket style fallback: holding it also works, since not every pack has a slot mod. */
    public static boolean activeFor(@Nullable Player player) {
        if (player == null) {
            return false;
        }
        return wornBy(player) || hasLens(player.getMainHandItem())
                || hasLens(player.getOffhandItem());
    }

    /** True for the bare microscope and for any goggle that has one fitted. */
    public static boolean hasLens(ItemStack stack) {
        return stack.getItem() instanceof LensBearing;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.logicblock.microscope").withStyle(
                net.minecraft.ChatFormatting.GRAY));
    }
}
