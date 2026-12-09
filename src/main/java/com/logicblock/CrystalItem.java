package com.logicblock;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

/**
 * Crystal blank: the resonator that sets an oscillator's frequency. Periods add when two
 * blanks are combined and drop by {@link #CUT_REDUCTION} when a glass cutter trims one.
 */
public class CrystalItem extends Item {
    public static final int DEFAULT_PERIOD = 128;
    public static final int MIN_PERIOD = 8;
    public static final int MAX_PERIOD = 2048;
    public static final int CUT_REDUCTION = 16;
    public static final String KEY_PERIOD = "Period";

    public CrystalItem(Properties properties) {
        super(properties);
    }

    public static int getPeriod(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return DEFAULT_PERIOD;
        }
        CompoundTag tag = data.copyTag();
        if (!tag.contains(KEY_PERIOD)) {
            return DEFAULT_PERIOD;
        }
        return clamp(tag.getInt(KEY_PERIOD));
    }

    public static void setPeriod(ItemStack stack, int period) {
        int clamped = clamp(period);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(KEY_PERIOD, clamped));
    }

    public static ItemStack withPeriod(int period) {
        ItemStack stack = new ItemStack(LogicBlockMod.CRYSTAL_BLANK.get());
        setPeriod(stack, period);
        return stack;
    }

    /** A cut is only possible while the blank stays above the minimum frequency. */
    public static boolean canCut(ItemStack stack) {
        return getPeriod(stack) - CUT_REDUCTION >= MIN_PERIOD;
    }

    /** What one pass of Create's millstone takes off a blank, a quarter of what a cutter removes. */
    public static final int GRIND_REDUCTION = 4;

    /** Grinding needs a blank of ours, and one that still has somewhere to go. */
    public static boolean canGrind(ItemStack stack) {
        return stack.is(LogicBlockMod.CRYSTAL_BLANK.get())
                && getPeriod(stack) - GRIND_REDUCTION >= MIN_PERIOD;
    }

    /**
     * The ground blank. Everything the input carried stays on it except the period, so a blank tuned by
     * merging keeps to be recognisable as the same piece of quartz rather than a fresh default.
     */
    public static ItemStack grind(ItemStack stack) {
        if (!canGrind(stack)) {
            return ItemStack.EMPTY;
        }
        ItemStack result = stack.copyWithCount(1);
        setPeriod(result, getPeriod(stack) - GRIND_REDUCTION);
        return result;
    }

    public static int clamp(int period) {
        return Math.max(MIN_PERIOD, Math.min(MAX_PERIOD, period));
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.logicblock.crystal_blank", getPeriod(stack));
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        int period = getPeriod(stack);
        tooltip.add(Component.translatable("tooltip.logicblock.crystal_period", period)
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.logicblock.crystal_usage")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
