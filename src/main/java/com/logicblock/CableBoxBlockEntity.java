package com.logicblock;

import java.math.BigInteger;
import java.util.Arrays;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Junction box: wide cables may not bend or split on their own, so they terminate here and
 * the box re-publishes lane slices onto other faces. Each face has a role, a bus colour, a
 * lane offset and a lane width, which is what makes 32-bit buses splittable into 4x8-bit runs.
 */
public class CableBoxBlockEntity extends BlockEntity {
    public static final int FACES = 6;
    public static final int MAX_BITS = 128;

    public static final int ROLE_OFF = 0;
    public static final int ROLE_IN = 1;
    public static final int ROLE_OUT = 2;
    public static final int[] WIDTHS = {1, 2, 4, 8, 16, 32, 64, 128};

    private final int[] roles = new int[FACES];
    private final int[] colors = new int[FACES];
    private final int[] offsets = new int[FACES];
    private final int[] widths = new int[FACES];
    private final BigInteger[] published = new BigInteger[FACES];
    private final int[] shownToVanilla = new int[FACES];
    private BigInteger bus = BigInteger.ZERO;

    public CableBoxBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.CABLE_BOX_ENTITY.get(), pos, state);
        Arrays.fill(colors, -1);
        Arrays.fill(widths, 8);
        Arrays.fill(shownToVanilla, -1);
        for (int i = 0; i < FACES; i++) {
            published[i] = BigInteger.ZERO;
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, CableBoxBlockEntity box) {
        box.tick();
    }

    private void tick() {
        if (level == null || level.isClientSide) {
            return;
        }

        BigInteger nextBus = BigInteger.ZERO;
        for (int face = 0; face < FACES; face++) {
            if (roles[face] != ROLE_IN) {
                continue;
            }
            BigInteger value = readNeighbour(face);
            if (value == null) {
                continue;
            }
            BigInteger masked = value.and(mask(widths[face]));
            nextBus = nextBus.or(masked.shiftLeft(offsets[face]));
        }

        boolean busChanged = !nextBus.equals(bus);
        bus = nextBus;

        boolean publishedChanged = false;
        for (int face = 0; face < FACES; face++) {
            BigInteger expected = BigInteger.ZERO;
            if (roles[face] == ROLE_OUT) {
                expected = bus.shiftRight(offsets[face]).and(mask(widths[face]));
            }
            if (!expected.equals(published[face])) {
                published[face] = expected;
                publishedChanged = true;
            }
        }

        if (busChanged || publishedChanged) {
            setChanged();
            if (publishedChanged) {
                CableNetwork.bump(level);
            }
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
        if (publishedChanged) {
            notifyPlainReaders();
        }
    }

    /**
     * Plain redstone readers look again only when a neighbour announces a change, and a vanilla level can
     * carry four bits. One announcement per face whose nibble moved, so a bus churning in its upper lanes
     * costs the world nothing.
     */
    private void notifyPlainReaders() {
        BigInteger nibble = BigInteger.valueOf(15);
        boolean changed = false;
        for (int face = 0; face < FACES; face++) {
            int shown = published[face].and(nibble).intValue();
            if (shown != shownToVanilla[face]) {
                shownToVanilla[face] = shown;
                changed = true;
            }
        }
        if (changed) {
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        }
    }

    @Nullable
    private BigInteger readNeighbour(int face) {
        Direction direction = Direction.values()[face];
        BlockPos neighbourPos = worldPosition.relative(direction);
        BlockEntity neighbour = level.getBlockEntity(neighbourPos);
        if (neighbour instanceof CableBlockEntity cable) {
            return cable.getValue();
        }
        if (neighbour instanceof CircuitBlockEntity chip) {
            return chip.emittedValueForFace(direction.getOpposite().ordinal(), widths[face]);
        }
        if (neighbour instanceof CableBoxBlockEntity otherBox) {
            return otherBox.publishedForFace(direction.getOpposite().ordinal());
        }
        return null;
    }

    /** Value this box drives onto a cable touching {@code face}. */
    public BigInteger publishedForFace(int face, int cableBits) {
        if (face < 0 || face >= FACES || roles[face] != ROLE_OUT) {
            return null;
        }
        return published[face].and(mask(cableBits));
    }

    public BigInteger publishedForFace(int face) {
        return face >= 0 && face < FACES && roles[face] == ROLE_OUT ? published[face] : BigInteger.ZERO;
    }

    public int getRole(int face) {
        return roles[face];
    }

    public int getColor(int face) {
        return colors[face];
    }

    public int getOffset(int face) {
        return offsets[face];
    }

    public int getWidth(int face) {
        return widths[face];
    }

    /** The internal 128-bit bus, for the panel's lane map. */
    public BigInteger busValue() {
        return bus;
    }

    /** Direct configuration used by tests and future automation blocks. */
    public void configure(int face, int role, int color, int width, int offset) {
        if (face < 0 || face >= FACES) {
            return;
        }
        roles[face] = Math.max(0, Math.min(2, role));
        colors[face] = color;
        widths[face] = Math.max(1, Math.min(MAX_BITS, width));
        offsets[face] = Math.max(0, Math.min(MAX_BITS - widths[face], offset));
        onConfigurationChanged();
    }

    public void cycleRole(int face) {
        roles[face] = (roles[face] + 1) % 3;
        onConfigurationChanged();
    }

    public void cycleColor(int face) {
        colors[face] = colors[face] < 0 ? 0 : (colors[face] + 1) % CircuitColors.HEX.length;
        onConfigurationChanged();
    }

    public void cycleWidth(int face) {
        for (int i = 0; i < WIDTHS.length; i++) {
            if (WIDTHS[i] == widths[face]) {
                widths[face] = WIDTHS[(i + 1) % WIDTHS.length];
                break;
            }
        }
        offsets[face] = Math.min(offsets[face], MAX_BITS - widths[face]);
        onConfigurationChanged();
    }

    public void cycleOffset(int face) {
        int step = Math.max(1, widths[face]);
        int next = offsets[face] + step;
        if (next > MAX_BITS - widths[face]) {
            next = 0;
        }
        offsets[face] = next;
        onConfigurationChanged();
    }

    private void onConfigurationChanged() {
        setChanged();
        if (level != null && !level.isClientSide) {
            tick();
            CableNetwork.bump(level);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static BigInteger mask(int bits) {
        if (bits >= 128) {
            return new BigInteger("ffffffffffffffffffffffffffffffff", 16);
        }
        return BigInteger.ONE.shiftLeft(Math.max(1, bits)).subtract(BigInteger.ONE);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putIntArray("Roles", roles);
        tag.putIntArray("Colors", colors);
        tag.putIntArray("Offsets", offsets);
        tag.putIntArray("Widths", widths);
        tag.putByteArray("Bus", bus.toByteArray());
        int[] publishedFlat = new int[FACES];
        for (int i = 0; i < FACES; i++) {
            publishedFlat[i] = published[i].intValue();
        }
        tag.putIntArray("Published", publishedFlat);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        Arrays.fill(roles, 0);
        Arrays.fill(colors, -1);
        Arrays.fill(offsets, 0);
        Arrays.fill(widths, 8);
        bus = BigInteger.ZERO;
        Arrays.fill(published, BigInteger.ZERO);

        int[] loadedRoles = tag.getIntArray("Roles");
        int[] loadedColors = tag.getIntArray("Colors");
        int[] loadedOffsets = tag.getIntArray("Offsets");
        int[] loadedWidths = tag.getIntArray("Widths");
        for (int i = 0; i < FACES; i++) {
            if (i < loadedRoles.length) {
                roles[i] = Math.max(0, Math.min(2, loadedRoles[i]));
            }
            if (i < loadedColors.length) {
                colors[i] = loadedColors[i];
            }
            if (i < loadedOffsets.length) {
                offsets[i] = Math.max(0, Math.min(MAX_BITS - 1, loadedOffsets[i]));
            }
            if (i < loadedWidths.length && loadedWidths[i] >= 1 && loadedWidths[i] <= MAX_BITS) {
                widths[i] = loadedWidths[i];
            }
        }
        byte[] busBytes = tag.getByteArray("Bus");
        if (busBytes.length > 0) {
            bus = new BigInteger(busBytes);
        }
        int[] loadedPublished = tag.getIntArray("Published");
        for (int i = 0; i < Math.min(loadedPublished.length, FACES); i++) {
            published[i] = BigInteger.valueOf(loadedPublished[i]);
        }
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
}
