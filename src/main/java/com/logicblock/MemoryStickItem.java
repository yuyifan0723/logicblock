package com.logicblock;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import org.jetbrains.annotations.Nullable;

/** A RAM stick. Its capacity comes from the operator setting when it is crafted. */
public class MemoryStickItem extends Item {
    public static final String KEY_SIZE = "SizeBytes";

    public MemoryStickItem(Properties properties) {
        super(properties);
    }

    public static int getSizeBytes(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return StorageSettings.stickSizeBytes();
        }
        CompoundTag tag = data.copyTag();
        return tag.contains(KEY_SIZE) ? tag.getInt(KEY_SIZE) : StorageSettings.stickSizeBytes();
    }

    public static ItemStack withSize(int bytes) {
        ItemStack stack = new ItemStack(LogicBlockMod.MEMORY_STICK.get());
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(KEY_SIZE, bytes));
        return stack;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getLevel().getBlockEntity(context.getClickedPos()) instanceof MemoryBankBlockEntity bank) {
            if (!context.getLevel().isClientSide && context.getPlayer() != null) {
                ItemStack stack = context.getItemInHand();
                if (bank.installStick(stack) && context.getPlayer().getAbilities().instabuild == false) {
                    stack.shrink(1);
                }
                context.getPlayer().displayClientMessage(Component.translatable("message.logicblock.stick_installed",
                        getSizeBytes(stack) / 1024, bank.capacityBytes() / 1024), true);
            }
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        return InteractionResult.PASS;
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.logicblock.memory_stick", getSizeBytes(stack) / 1024);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.logicblock.memory_stick")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
