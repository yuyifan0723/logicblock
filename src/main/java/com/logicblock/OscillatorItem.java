package com.logicblock;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** An oscillator assembled from a crystal blank; it keeps the blank's period. */
public class OscillatorItem extends BlockItem {
    public static final String KEY_PERIOD = CrystalItem.KEY_PERIOD;

    public OscillatorItem(Block block, Properties properties) {
        super(block, properties);
    }

    public static int getPeriod(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return CrystalItem.DEFAULT_PERIOD;
        }
        CompoundTag tag = data.copyTag();
        return tag.contains(KEY_PERIOD) ? CrystalItem.clamp(tag.getInt(KEY_PERIOD)) : CrystalItem.DEFAULT_PERIOD;
    }

    public static void setPeriod(ItemStack stack, int period) {
        int clamped = CrystalItem.clamp(period);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(KEY_PERIOD, clamped));
    }

    public static ItemStack withPeriod(int period) {
        ItemStack stack = new ItemStack(LogicBlockMod.OSCILLATOR.get());
        setPeriod(stack, period);
        return stack;
    }

    @Override
    protected boolean updateCustomBlockEntityTag(BlockPos pos, Level level, @Nullable Player player,
            ItemStack stack, BlockState state) {
        boolean handled = super.updateCustomBlockEntityTag(pos, level, player, stack, state);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof OscillatorBlockEntity oscillator) {
            oscillator.setPeriod(getPeriod(stack));
        }
        return handled;
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.logicblock.oscillator", getPeriod(stack));
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.logicblock.oscillator_usage")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
