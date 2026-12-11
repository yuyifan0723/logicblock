package com.logicblock;

import java.util.List;

import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * The merged helmet the design asks for: Create's goggles with our lens in them, so one piece of
 * headwear does both jobs. It is its own item rather than a re-labelled microscope, because the
 * point of the combination is that you keep the goggles.
 */
public class GoggleMicroscopeItem extends ArmorItem implements LensBearing {
    /** Same reasoning as {@link MicroscopeItem}: worn, but not armour. */
    @Override
    public net.minecraft.world.item.component.ItemAttributeModifiers getDefaultAttributeModifiers(
            net.minecraft.world.item.ItemStack stack) {
        return net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY;
    }

    private final String kind;

    public GoggleMicroscopeItem(Holder<ArmorMaterial> material, String kind, Item.Properties properties) {
        super(material, ArmorItem.Type.HELMET, properties);
        this.kind = kind;
    }

    public String kind() {
        return kind;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
            TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.logicblock.microscope").withStyle(
                net.minecraft.ChatFormatting.GRAY));
    }
}
