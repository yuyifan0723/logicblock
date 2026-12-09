package com.logicblock;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Trims crystal blanks, which lowers their period; wears out with each cut. */
public class GlassCutterItem extends Item {
    public static final int USES = 64;

    public GlassCutterItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.logicblock.cutter_usage")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
