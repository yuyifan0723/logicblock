package com.logicblock;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** The product of the glittering-dust brewing. Nobody knows why this works. */
public class LiquidCrystalBottleItem extends Item {
    public LiquidCrystalBottleItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.logicblock.liquid_crystal_mystery")
                .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
    }
}
