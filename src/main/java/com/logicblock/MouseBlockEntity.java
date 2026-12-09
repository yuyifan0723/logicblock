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

/**
 * The mouse: a second input device, with three buttons and a wheel rather than a character set.
 *
 * Codes are kept in a range the keyboard never produces, so a machine wired to both can tell them
 * apart without a second bus: one to three are the buttons, four and five are the wheel. Like the
 * keyboard it holds its word until the next input, and a repeat of the same button is not a new
 * edge.
 */
public class MouseBlockEntity extends BlockEntity implements InputDeviceBE {
    public static final int BUTTON_LEFT = 1;
    public static final int BUTTON_RIGHT = 2;
    public static final int BUTTON_MIDDLE = 3;
    public static final int WHEEL_UP = 4;
    public static final int WHEEL_DOWN = 5;

    private int code = -1;
    private boolean held;
    private Direction outputFace = Direction.EAST;
    private int clicks;

    public MouseBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.MOUSE_ENTITY.get(), pos, state);
    }

    public static boolean isKnownCode(int value) {
        return value >= BUTTON_LEFT && value <= WHEEL_DOWN;
    }

    @Override
    public boolean press(int scancode) {
        if (!isKnownCode(scancode)) {
            return false;
        }
        if (held && scancode == code) {
            return false;
        }
        code = scancode;
        held = true;
        clicks++;
        publish();
        return true;
    }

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
        return clicks;
    }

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
        return face == outputFace.ordinal() && held ? (code & 15) : 0;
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

    private void publish() {
        setChanged();
        if (level != null && !level.isClientSide) {
            CableNetwork.bump(level);
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Code", code);
        tag.putBoolean("Held", held);
        tag.putInt("OutputFace", outputFace.ordinal());
        tag.putInt("Clicks", clicks);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        code = tag.contains("Code") ? tag.getInt("Code") : -1;
        held = tag.getBoolean("Held");
        outputFace = Direction.values()[Math.abs(tag.getInt("OutputFace")) % Direction.values().length];
        clicks = tag.getInt("Clicks");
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
            ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        this.loadWithComponents(packet.getTag(), registries);
    }
}
