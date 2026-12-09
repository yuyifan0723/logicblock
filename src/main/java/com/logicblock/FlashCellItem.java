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

/** Flash cells. The cable width used in the recipe decides the grade and its endurance. */
public class FlashCellItem extends Item {
    public static final String KEY_GRADE = "Grade";

    public FlashCellItem(Properties properties) {
        super(properties);
    }

    public static FlashGrade getGrade(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return FlashGrade.QLC;
        }
        CompoundTag tag = data.copyTag();
        return FlashGrade.bySerializedName(tag.getString(KEY_GRADE));
    }

    public static void setGrade(ItemStack stack, FlashGrade grade) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putString(KEY_GRADE, grade.serializedName));
    }

    public static ItemStack withGrade(FlashGrade grade) {
        ItemStack stack = new ItemStack(LogicBlockMod.FLASH_CELL.get());
        setGrade(stack, grade);
        return stack;
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.logicblock.flash_cell", getGrade(stack).serializedName.toUpperCase());
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.logicblock.flash_endurance", getGrade(stack).enduranceWrites)
                .withStyle(ChatFormatting.GRAY));
    }
}
