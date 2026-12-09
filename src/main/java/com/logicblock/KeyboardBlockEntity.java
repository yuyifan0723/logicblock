package com.logicblock;

import java.math.BigInteger;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

/**
 * The keyboard: eight bits of scancode plus a press bit, held until the next key. Right click
 * opens the capture panel, and left shift lets go of it, which is the release rule the design
 * asks for so a held key cannot keep typing into a machine nobody is driving.
 *
 * Word layout: {@code 63} enable while a key is held, {@code 62} is the release edge, {@code 7-0}
 * the code. Nothing is held, nothing is sent.
 */
public class KeyboardBlockEntity extends BlockEntity implements InputDeviceBE {
    public static final int CODE_BITS = 8;
    public static final int NO_KEY = -1;

    private int code = NO_KEY;
    private boolean held;
    private Direction outputFace = Direction.EAST;
    private int keysSent;

    public KeyboardBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.KEYBOARD_ENTITY.get(), pos, state);
    }

    /**
     * Records a key. A repeat of the same held key does not count again, so the machine reading
     * the bus sees one edge per press rather than one per tick.
     */
    @Override
    public boolean press(int scancode) {
        if (held && scancode == code) {
            return false;
        }
        code = scancode & 0xFF;
        held = true;
        keysSent++;
        publish();
        return true;
    }

    /** Releases the keyboard: one more word with the enable bit clear, then silence. */
    @Override
    public void release() {
        if (!held) {
            return;
        }
        held = false;
        publish();
    }

    @Override
    public boolean isHeld() {
        return held;
    }

    @Override
    public int lastCode() {
        return code;
    }

    @Override
    public int keysSent() {
        return keysSent;
    }

    @Override
    public Direction outputFace() {
        return outputFace;
    }

    @Override
    public void cycleOutputFace() {
        outputFace = Direction.values()[(outputFace.ordinal() + 1) % Direction.values().length];
        publish();
    }

    /** Word driven onto the bus: enable plus the eight bit code. */
    @Override
    public BigInteger word() {
        if (!held || code < 0) {
            return BigInteger.ZERO;
        }
        long raw = (1L << 63) | (code & 0xFFL);
        return BigInteger.valueOf(raw).and(MASK64);
    }

    private static final BigInteger MASK64 = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);

    @Override
    @Nullable
    public BigInteger emittedValueForFace(int face, int cableBits) {
        if (Direction.values()[face] != outputFace) {
            return null;
        }
        int bits = Math.min(64, cableBits);
        return word().and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
    }

    @Override
    public int getFaceStrength(int face) {
        return face == outputFace.ordinal() ? (held ? (code & 15) : 0) : 0;
    }

    /**
     * Maps a GLFW key to the eight bit code the machine sees. Letters and digits keep their ASCII
     * value so a terminal can read them back; the rest of the keyboard is folded into a small
     * table rather than being dropped.
     */
    public static int codeFor(int keyCode, int character) {
        if (character > 0 && character < 256) {
            return character & 0xFF;
        }
        return switch (keyCode) {
            case org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER -> 13;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE -> 8;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_TAB -> 9;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE -> 27;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE -> 32;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_UP -> 1;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN -> 2;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT -> 3;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT -> 4;
            default -> 0;
        };
    }

    private void publish() {
        setChanged();
        if (level != null && !level.isClientSide) {
            CableNetwork.bump(level);
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(@NotNull CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Code", code);
        tag.putBoolean("Held", held);
        tag.putInt("OutputFace", outputFace.ordinal());
        tag.putInt("KeysSent", keysSent);
    }

    @Override
    protected void loadAdditional(@NotNull CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        code = tag.contains("Code") ? tag.getInt("Code") : NO_KEY;
        held = tag.getBoolean("Held");
        outputFace = Direction.values()[Math.abs(tag.getInt("OutputFace")) % Direction.values().length];
        keysSent = tag.getInt("KeysSent");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection connection,
            @Nullable ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        this.loadWithComponents(packet == null ? new CompoundTag() : packet.getTag(), registries);
    }
}
