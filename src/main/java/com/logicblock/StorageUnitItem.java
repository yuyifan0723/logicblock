package com.logicblock;

import java.util.List;

import net.minecraft.ChatFormatting;
import java.util.Locale;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;

/** Eight flash cells around a control line: the building block of a disk. */
public class StorageUnitItem extends Item {
    public static final String KEY_GRADE = FlashCellItem.KEY_GRADE;

    public StorageUnitItem(Properties properties) {
        super(properties);
    }

    public static FlashGrade getGrade(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return FlashGrade.QLC;
        }
        return FlashGrade.bySerializedName(data.copyTag().getString(KEY_GRADE));
    }

    public static void setGrade(ItemStack stack, FlashGrade grade) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putString(KEY_GRADE, grade.serializedName));
    }

    public static ItemStack withGrade(FlashGrade grade) {
        ItemStack stack = new ItemStack(LogicBlockMod.STORAGE_UNIT.get());
        setGrade(stack, grade);
        return stack;
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.logicblock.storage_unit",
                getGrade(stack).serializedName.toUpperCase());
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.logicblock.storage_unit",
                getGrade(stack).serializedName.toUpperCase(Locale.ROOT))
                .withStyle(ChatFormatting.GRAY));
    }
}
