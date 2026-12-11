package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The controller panel: bind a machine, clear the binding, aim the local face. The role travels in
 * the menu buffer so one menu type serves both halves of the pair.
 */
public class ControllerMenu extends AbstractContainerMenu {
    public enum Role {
        OUTPUT, INPUT
    }

    public static final int BIND_NEAREST = 10;
    public static final int CLEAR_BINDING = 11;
    public static final int CYCLE_INPUT_FACE = 12;
    public static final int CYCLE_MEDIA = 13;
    public static final int TOGGLE_ENCODING = 14;
    public static final int CYCLE_CAPTURE = 15;
    public static final int CYCLE_PIXEL_FORMAT = 17;
    public static final int CYCLE_SOURCE = 18;
    public static final int INSTALL_PROGRAM = 19;
    public static final int CLEAR_PROGRAM = 20;

    private final BlockPos pos;
    private final Role role;

    public ControllerMenu(int containerId, Inventory inventory, BlockPos pos, Role role) {
        super(LogicBlockMod.CONTROLLER_MENU.get(), containerId);
        this.pos = pos;
        this.role = role;
        // Opening the panel is what triggers the search, which is the design's ask: the controller
        // looks for storage itself rather than making the operator type an identifier in.
        Player player = inventory.player;
        if (role == Role.OUTPUT && player != null && !player.level().isClientSide()
                && player.level().getBlockEntity(pos) instanceof OutputControllerBlockEntity output) {
            output.scanResources(player.level());
        }
    }

    public ControllerMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(containerId, inventory, data.readBlockPos(),
                data.readBoolean() ? Role.INPUT : Role.OUTPUT);
    }

    public BlockPos getPos() {
        return pos;
    }

    public Role role() {
        return role;
    }

    @Override
    public boolean stillValid(Player player) {
        net.minecraft.world.level.block.state.BlockState state = player.level().getBlockState(pos);
        return (state.is(LogicBlockMod.OUTPUT_CONTROLLER.get()) || state.is(LogicBlockMod.INPUT_CONTROLLER.get()))
                && player.distanceToSqr(Vec3.atCenterOf(pos)) <= 64.0D;
    }

    /** Writes the role into the client buffer alongside the position. */
    public void writeToBuffer(RegistryFriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeBoolean(role == Role.INPUT);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player)) {
            return false;
        }
        var level = player.level();
        if (role == Role.OUTPUT && level.getBlockEntity(pos) instanceof OutputControllerBlockEntity output) {
            if (id == BIND_NEAREST) {
                return output.bindNearest(target -> level.getBlockEntity(target) != null);
            }
            if (id == CLEAR_BINDING) {
                output.clearBinding();
                return true;
            }
            if (id == CYCLE_MEDIA) {
                output.cycleKind();
                return true;
            }
            if (id == TOGGLE_ENCODING) {
                output.toggleTextEncoding();
                return true;
            }
            if (id == CYCLE_PIXEL_FORMAT) {
                output.cyclePixelFormat();
                return true;
            }
            return false;
        }
        if (role == Role.INPUT && level.getBlockEntity(pos) instanceof InputControllerBlockEntity input) {
            if (id == BIND_NEAREST) {
                return input.bindNearest(target -> level.getBlockEntity(target) instanceof BusSink);
            }
            if (id == CLEAR_BINDING) {
                input.clearBinding();
                return true;
            }
            if (id == CYCLE_INPUT_FACE) {
                input.cycleInputFace();
                return true;
            }
            if (id == CYCLE_CAPTURE) {
                input.cycleCaptureTarget(level);
                return true;
            }
            if (id == CYCLE_SOURCE) {
                input.cycleSource(level);
                return true;
            }
            if (id == INSTALL_PROGRAM) {
                // The circuit in hand is a configuration, not an ingredient, so it is not consumed.
                if (!input.installProgram(player.getMainHandItem())) {
                    return false;
                }
                LogicBlockMod.STORAGE_EVENT.get().fire(player, StorageEventTrigger.PROGRAM_MACHINE);
                return true;
            }
            if (id == CLEAR_PROGRAM) {
                input.clearProgram();
                return true;
            }
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
