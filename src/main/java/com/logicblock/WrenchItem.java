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
    public static final String KEY_MODE = "WrenchMode";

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

    public static WrenchMode getMode(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? WrenchMode.DISMANTLE
                : WrenchMode.byOrdinal(data.copyTag().getInt(KEY_MODE));
    }

    /** Advances the mode by one and returns the new one, which is what the wheel does. */
    public static WrenchMode nextMode(ItemStack stack) {
        WrenchMode next = getMode(stack).next();
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(KEY_MODE, next.ordinal()));
        return next;
    }

    public static Component colorName(int color) {
        return Component.translatable("color.logicblock." + CircuitColors.NAMES[color]);
    }

    /**
     * A shift click applies the selected mode, the way Mekanism's configurator works; the wheel changes the mode
     * (see the client scroll handler). Dismantle is the default, so a shift click on a programmed chip still
     * hands the design back into the inventory exactly as before.
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player != null && player.isShiftKeyDown()) {
            return applyMode(context, getMode(context.getItemInHand()));
        }
        return paintOrCycle(context);
    }

    /** A plain click keeps doing what it always did: paint a chip face, or cycle what that block cycles. */
    private InteractionResult paintOrCycle(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();
        net.minecraft.core.Direction face = context.getClickedFace();

        if (level.getBlockEntity(pos) instanceof CableBoxBlockEntity box) {
            if (!level.isClientSide) {
                box.cycleColor(face.ordinal());
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.getBlockEntity(pos) instanceof MemoryBankBlockEntity bank) {
            if (!level.isClientSide) {
                bank.cycleOutputFace();
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.getBlockEntity(pos) instanceof ScreenBlockEntity screen) {
            if (!level.isClientSide && player != null) {
                screen.cycleDisplayFace();
                player.displayClientMessage(Component.translatable("message.logicblock.screen_display",
                        Component.translatable("gui.logicblock.face." + screen.displayFace().getName())), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.getBlockEntity(pos) instanceof ShiftRegisterBlockEntity register) {
            if (!level.isClientSide && player != null) {
                register.cycleDownFace();
                player.displayClientMessage(Component.translatable("message.logicblock.register_output",
                        Component.translatable("gui.logicblock.face." + register.downFace().getName())), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.getBlockEntity(pos) instanceof RepeaterBlockEntity repeater) {
            if (!level.isClientSide) {
                repeater.cycleTargetBits();
                if (player != null) {
                    tellRepeater(player, repeater);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.getBlockEntity(pos) instanceof CircuitBlockEntity circuit) {
            int color = getColor(stack);
            if (level.isClientSide) {
                // Predict the repaint so the face changes on the same frame.
                circuit.paintFaceClient(face.ordinal(), color);
            } else if (player != null) {
                circuit.setFaceColor(face.ordinal(), color);
                player.displayClientMessage(Component.translatable("message.logicblock.face_painted",
                        Component.translatable("gui.logicblock.face." + face.getName()),
                        colorName(color)), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (player != null) {
            // Nothing to paint or cycle here, so a plain click steps the swatch. This used to live on the shift
            // click, which now means "apply the mode".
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

    /** One mode, one click. A block the mode does not fit is left alone rather than eaten. */
    private InteractionResult applyMode(UseOnContext context, WrenchMode mode) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        net.minecraft.core.Direction face = context.getClickedFace();
        net.minecraft.world.level.block.entity.BlockEntity entity = level.getBlockEntity(pos);

        switch (mode) {
            case DISMANTLE -> {
                if (entity instanceof CircuitBlockEntity circuit) {
                    if (!level.isClientSide && player != null) {
                        ItemStack item = circuit.createItem();
                        level.removeBlock(pos, false);
                        if (player.getInventory().add(item)) {
                            player.displayClientMessage(Component.translatable(
                                    "message.logicblock.circuit_picked", circuit.getCircuit().name), true);
                        }
                    }
                    return InteractionResult.sidedSuccess(level.isClientSide);
                }
                if (entity != null) {
                    if (!level.isClientSide) {
                        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
                        // The block's own removal path hands back its item, and for a rack the disks inside it.
                        level.destroyBlock(pos, true, player);
                        if (player != null) {
                            player.displayClientMessage(Component.translatable("message.logicblock.dismantled",
                                    Component.translatable(state.getBlock().getDescriptionId())), true);
                        }
                    }
                    return InteractionResult.sidedSuccess(level.isClientSide);
                }
            }
            case CLOCK -> {
                if (entity instanceof Clocked clocked) {
                    if (!level.isClientSide && player != null) {
                        boolean had = clocked.isClockFace(face);
                        clocked.setClockFace(had ? null : face);
                        player.displayClientMessage(Component.translatable(
                                had ? "message.logicblock.clock_face_off" : "message.logicblock.clock_face",
                                Component.translatable("gui.logicblock.face." + face.getName())), true);
                    }
                    return InteractionResult.sidedSuccess(level.isClientSide);
                }
            }
            case CUT -> {
                if (entity instanceof CableBlockEntity cable) {
                    if (!level.isClientSide && player != null) {
                        boolean now = cable.toggleCut(face);
                        player.displayClientMessage(Component.translatable(
                                now ? "message.logicblock.cable_cut" : "message.logicblock.cable_cut_off",
                                Component.translatable("gui.logicblock.face." + face.getName())), true);
                    }
                    return InteractionResult.sidedSuccess(level.isClientSide);
                }
            }
            case ROLE -> {
                if (entity instanceof CableBoxBlockEntity box) {
                    if (!level.isClientSide && player != null) {
                        box.cycleRole(face.ordinal());
                        player.displayClientMessage(Component.translatable("message.logicblock.box_face",
                                Component.translatable("gui.logicblock.face." + face.getName()),
                                boxRoleName(box.getRole(face.ordinal()))), true);
                    }
                    return InteractionResult.sidedSuccess(level.isClientSide);
                }
            }
            case EJECT -> {
                if (entity instanceof MemoryBankBlockEntity bank) {
                    if (!level.isClientSide && player != null) {
                        ItemStack ejected = bank.ejectStick();
                        if (ejected != null && !player.getInventory().add(ejected)) {
                            player.drop(ejected, false);
                        }
                        player.displayClientMessage(Component.translatable("message.logicblock.bank_capacity",
                                EditorUi.bytes(bank.capacityBytes())), true);
                    }
                    return InteractionResult.sidedSuccess(level.isClientSide);
                }
            }
            case FACE -> {
                if (!level.isClientSide && player != null) {
                    if (entity instanceof MemoryBankBlockEntity bank) {
                        bank.cycleOutputFace();
                    } else if (entity instanceof ShiftRegisterBlockEntity register) {
                        register.cycleDownFace();
                        player.displayClientMessage(Component.translatable("message.logicblock.register_output",
                                Component.translatable("gui.logicblock.face." + register.downFace().getName())), true);
                    } else if (entity instanceof ScreenBlockEntity screen) {
                        screen.cycleDisplayFace();
                        player.displayClientMessage(Component.translatable("message.logicblock.screen_display",
                                Component.translatable("gui.logicblock.face." + screen.displayFace().getName())), true);
                    }
                }
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
            case IN_FACE -> {
                if (!level.isClientSide && player != null) {
                    if (entity instanceof ScreenBlockEntity screen) {
                        screen.cycleInputFace();
                        player.displayClientMessage(Component.translatable("message.logicblock.screen_input",
                                Component.translatable("gui.logicblock.face." + screen.inputFace().getName())), true);
                    } else if (entity instanceof ShiftRegisterBlockEntity register) {
                        register.cycleBusOutFace();
                        player.displayClientMessage(Component.translatable("message.logicblock.register_bus_out",
                                Component.translatable("gui.logicblock.face." + register.busOutFace().getName())), true);
                    }
                }
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
            case WIDTH -> {
                if (entity instanceof RepeaterBlockEntity repeater) {
                    if (!level.isClientSide) {
                        repeater.cycleTargetBits();
                        if (player != null) {
                            tellRepeater(player, repeater);
                        }
                    }
                    return InteractionResult.sidedSuccess(level.isClientSide);
                }
            }
        }
        return InteractionResult.PASS;
    }

    private static void tellRepeater(Player player, RepeaterBlockEntity repeater) {
        int target = repeater.getTargetBits();
        player.displayClientMessage(Component.translatable("message.logicblock.repeater_target",
                target == RepeaterBlockEntity.AUTO
                        ? Component.translatable("message.logicblock.repeater_auto")
                        : Component.translatable("message.logicblock.repeater_bits", target)), true);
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
            player.displayClientMessage(Component.translatable("message.logicblock.wrench_mode",
                    Component.translatable(getMode(stack).labelKey())), true);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.logicblock.wrench_color", colorName(getColor(stack)))
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.logicblock.wrench_mode",
                        Component.translatable(getMode(stack).labelKey()))
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.logicblock.wrench_usage").withStyle(ChatFormatting.DARK_GRAY));
    }
}
