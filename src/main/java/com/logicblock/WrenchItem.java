package com.logicblock;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

public class WrenchItem extends Item {
    public static final String KEY_COLOR = "WrenchColor";

    public WrenchItem(Properties properties) {
        super(properties);
    }

    public static int getColor(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return 0;
        }
        CompoundTag tag = data.copyTag();
        int color = tag.getInt(KEY_COLOR);
        return color >= 0 && color < CircuitColors.HEX.length ? color : 0;
    }

    public static void setColor(ItemStack stack, int color) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(KEY_COLOR, color));
    }

    public static Component colorName(int color) {
        return Component.translatable("color.logicblock." + CircuitColors.NAMES[color]);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();

        if (level.getBlockEntity(pos) instanceof CableBoxBlockEntity box) {
            int face = context.getClickedFace().ordinal();
            if (!level.isClientSide) {
                if (player != null && player.isShiftKeyDown()) {
                    box.cycleRole(face);
                    if (player != null) {
                        player.displayClientMessage(Component.translatable("message.logicblock.box_face",
                                Component.translatable("gui.logicblock.face." + context.getClickedFace().getName()),
                                boxRoleName(box.getRole(face))), true);
                    }
                } else {
                    box.cycleColor(face);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.getBlockEntity(pos) instanceof MemoryBankBlockEntity bank) {
            if (!level.isClientSide && player != null) {
                if (player.isShiftKeyDown()) {
                    ItemStack ejected = bank.ejectStick();
                    if (ejected != null && !player.getInventory().add(ejected)) {
                        player.drop(ejected, false);
                    }
                    player.displayClientMessage(Component.translatable("message.logicblock.bank_capacity",
                            bank.capacityBytes() / 1024), true);
                } else {
                    bank.cycleOutputFace();
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.getBlockEntity(pos) instanceof ScreenBlockEntity screen) {
            if (!level.isClientSide && player != null) {
                if (player.isShiftKeyDown()) {
                    screen.cycleInputFace();
                    player.displayClientMessage(Component.translatable("message.logicblock.screen_input",
                            Component.translatable("gui.logicblock.face." + screen.inputFace().getName())), true);
                } else {
                    screen.cycleDisplayFace();
                    player.displayClientMessage(Component.translatable("message.logicblock.screen_display",
                            Component.translatable("gui.logicblock.face." + screen.displayFace().getName())), true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.getBlockEntity(pos) instanceof ShiftRegisterBlockEntity register) {
            if (!level.isClientSide && player != null) {
                if (player.isShiftKeyDown()) {
                    register.cycleBusOutFace();
                    player.displayClientMessage(Component.translatable("message.logicblock.register_bus_out",
                            Component.translatable("gui.logicblock.face." + register.busOutFace().getName())), true);
                } else {
                    register.cycleDownFace();
                    player.displayClientMessage(Component.translatable("message.logicblock.register_output",
                            Component.translatable("gui.logicblock.face." + register.downFace().getName())), true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.getBlockEntity(pos) instanceof RepeaterBlockEntity repeater) {
            if (!level.isClientSide) {
                repeater.cycleTargetBits();
                if (player != null) {
                    int target = repeater.getTargetBits();
                    player.displayClientMessage(Component.translatable("message.logicblock.repeater_target",
                            target == RepeaterBlockEntity.AUTO
                                    ? Component.translatable("message.logicblock.repeater_auto")
                                    : Component.translatable("message.logicblock.repeater_bits", target)), true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.getBlockEntity(pos) instanceof CircuitBlockEntity circuit) {
            int color = getColor(stack);
            if (level.isClientSide) {
                // Predict the repaint so the face changes on the same frame.
                if (player == null || !player.isShiftKeyDown()) {
                    circuit.paintFaceClient(context.getClickedFace().ordinal(), color);
                }
            } else if (player != null && player.isShiftKeyDown()) {
                ItemStack item = circuit.createItem();
                level.removeBlock(pos, false);
                if (player.getInventory().add(item)) {
                    player.displayClientMessage(
                            Component.translatable("message.logicblock.circuit_picked", circuit.getCircuit().name), true);
                }
            } else {
                circuit.setFaceColor(context.getClickedFace().ordinal(), color);
                if (player != null) {
                    player.displayClientMessage(Component.translatable("message.logicblock.face_painted",
                            Component.translatable("gui.logicblock.face." + context.getClickedFace().getName()),
                            colorName(color)), true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (player != null && player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                int next = (getColor(stack) + 1) % CircuitColors.HEX.length;
                setColor(stack, next);
                syncHeldItem(player, stack);
                player.displayClientMessage(
                        Component.translatable("message.logicblock.wrench_color", colorName(next)), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useOn(context);
    }

    /** Pushes the updated wrench data to the client immediately so the shown color stays correct. */
    private static void syncHeldItem(Player player, ItemStack stack) {
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            serverPlayer.getInventory().setChanged();
            serverPlayer.inventoryMenu.broadcastChanges();
        }
    }

    private static String boxRoleName(int role) {
        return switch (role) {
            case CableBoxBlockEntity.ROLE_IN -> Component.translatable("gui.logicblock.box_role.in").getString();
            case CableBoxBlockEntity.ROLE_OUT -> Component.translatable("gui.logicblock.box_role.out").getString();
            default -> Component.translatable("gui.logicblock.box_role.off").getString();
        };
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level.isClientSide && selected && entity instanceof Player player && player.tickCount % 40 == 0) {
            player.displayClientMessage(
                    Component.translatable("message.logicblock.wrench_color", colorName(getColor(stack))), true);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.logicblock.wrench_color", colorName(getColor(stack)))
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.logicblock.wrench_usage").withStyle(ChatFormatting.DARK_GRAY));
    }
}
