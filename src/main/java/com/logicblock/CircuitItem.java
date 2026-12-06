package com.logicblock;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Carries a circuit definition (and painted faces). It is also the block item for the
 * circuit block, so the same stack can be edited, stored as a chip and placed.
 */
public class CircuitItem extends BlockItem {
    public static final String KEY_CIRCUIT = "Circuit";
    public static final String KEY_FACES = "Faces";

    public CircuitItem(Block block, Properties properties) {
        super(block, properties);
    }

    public static CircuitDef getCircuit(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return CircuitDef.blank("Circuit");
        }
        CompoundTag tag = data.copyTag();
        if (!tag.contains(KEY_CIRCUIT)) {
            return CircuitDef.blank("Circuit");
        }
        try {
            return CircuitDef.fromJson(tag.getString(KEY_CIRCUIT));
        } catch (RuntimeException e) {
            return CircuitDef.blank("Circuit");
        }
    }

    public static int[] getFaces(ItemStack stack) {
        int[] faces = {-1, -1, -1, -1, -1, -1};
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return faces;
        }
        CompoundTag tag = data.copyTag();
        int[] stored = tag.getIntArray(KEY_FACES);
        for (int i = 0; i < Math.min(stored.length, faces.length); i++) {
            faces[i] = stored[i];
        }
        return faces;
    }

    public static void set(ItemStack stack, CircuitDef circuit, int[] faces) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putString(KEY_CIRCUIT, circuit.toJson());
            tag.putIntArray(KEY_FACES, faces);
        });
    }

    public static ItemStack create(CircuitDef circuit, int[] faces) {
        ItemStack stack = new ItemStack(LogicBlockMod.LOGIC_CIRCUIT.get());
        set(stack, circuit, faces);
        return stack;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        BlockPos pos = context.getClickedPos();
        if (player != null && !player.isShiftKeyDown()
                && context.getLevel().getBlockState(pos).is(LogicBlockMod.CHIP_TABLE.get())) {
            if (!context.getLevel().isClientSide && player instanceof ServerPlayer serverPlayer) {
                int slot = context.getHand() == InteractionHand.MAIN_HAND
                        ? serverPlayer.getInventory().selected
                        : 40;
                ChipTableMenu.open(serverPlayer, pos, slot);
            }
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        return super.useOn(context);
    }

    @Override
    protected boolean updateCustomBlockEntityTag(BlockPos pos, net.minecraft.world.level.Level level,
            @Nullable Player player, ItemStack stack, net.minecraft.world.level.block.state.BlockState state) {
        boolean handled = super.updateCustomBlockEntityTag(pos, level, player, stack, state);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CircuitBlockEntity blockEntity) {
            blockEntity.setCircuit(getCircuit(stack));
            int[] faces = getFaces(stack);
            for (int face = 0; face < CircuitBlockEntity.FACES; face++) {
                blockEntity.setFaceColor(face, faces[face]);
            }
            return true;
        }
        return handled;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        CircuitDef circuit = getCircuit(stack);
        tooltip.add(Component.literal(circuit.name).withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.logicblock.circuit_ports",
                circuit.inputs.size(), circuit.outputs.size()).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.logicblock.circuit_place").withStyle(ChatFormatting.DARK_GRAY));
    }

    @Nullable
    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.logicblock.logic_circuit", getCircuit(stack).name);
    }
}
