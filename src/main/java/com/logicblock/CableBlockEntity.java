package com.logicblock;

import java.math.BigInteger;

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

public class CableBlockEntity extends BlockEntity {
    private CableType type = CableType.LOSSY_4;
    private BigInteger value = BigInteger.ZERO;
    private int shownToVanilla = -1;
    private long networkEpoch = -1L;
    /** What the last resolve learned about the drive side, for the microscope. */
    private int sourceBits;
    private int hopsFromSource;

    public CableBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.CABLE_BLOCK_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, CableBlockEntity cable) {
        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            CableNetwork.resolve(serverLevel, cable);
        }
    }

    public CableType getCableType() {
        return type;
    }

    public void setType(CableType type) {
        this.type = type;
        this.networkEpoch = -1L;
        this.sourceBits = 0;
        this.hopsFromSource = 0;
        setChanged();
        if (level != null) {
            CableNetwork.bump(level);
            // Which neighbours count depends on the width, so a wrench click changes the arms too.
            CableBlock.refresh(level, worldPosition);
        }
    }

    public BigInteger getValue() {
        return value;
    }

    /** Bits the machine on the far side emits, which can be more than this cable carries. */
    public int sourceBits() {
        return sourceBits;
    }

    /** How many cables in from the driver this one sits, so attenuation can be stated as a distance. */
    public int hopsFromSource() {
        return hopsFromSource;
    }

    /** Recorded by the resolver on the same walk that computes the value, so it costs no extra pass. */
    void setDiagnosed(int bits, int hops) {
        if (this.sourceBits == bits && this.hopsFromSource == hops) {
            return;
        }
        this.sourceBits = bits;
        this.hopsFromSource = hops;
        setChanged();
    }

    public long getNetworkEpoch() {
        return networkEpoch;
    }

    public void markEpoch(long epoch) {
        this.networkEpoch = epoch;
    }

    /**
     * Faces the operator has cut with the wrench. A cut face neither joins a neighbour, nor feeds the run from
     * it, nor shows a stub - which is how a low bit run is told to stop at a particular side without breaking the
     * block.
     */
    private int cutMask;

    public boolean isCut(Direction face) {
        return face != null && (cutMask & (1 << face.ordinal())) != 0;
    }

    /** Toggles the cut on one face and answers the new state. Only the bendable widths may be cut. */
    public boolean toggleCut(Direction face) {
        if (type.isLowBit() == false || face == null) {
            return false;
        }
        cutMask ^= 1 << face.ordinal();
        setChanged();
        if (level != null && !level.isClientSide) {
            CableBlock.refresh(level, worldPosition);
            CableNetwork.bump(level);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
        return isCut(face);
    }

    void setValueInternal(BigInteger value) {
        this.value = value;
        setChanged();
        notifyPlainReaders();
    }

    /**
     * Plain redstone readers are event driven: a lamp or a piston only looks again when a neighbour says
     * something changed. The notification is skipped while the level they can see stays where it was, because
     * a bus word moves far more often than the strength it shows does.
     */
    private void notifyPlainReaders() {
        if (level == null || level.isClientSide) {
            return;
        }
        int shown = getEmittedStrength();
        if (shown == shownToVanilla) {
            return;
        }
        shownToVanilla = shown;
        level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
    }

    /**
     * The redstone level this cable would show if it were allowed to speak out. One cable carries many
     * signals at once, so it cannot answer with one lane picked out: a lossless run never decays and reads
     * as full strength while anything is on it, a lossy run shows the strongest of its four bit lanes -
     * which is the level that survived the attenuation - and the high throughput cable carries data rather
     * than redstone, so it shows nothing anywhere.
     */
    public int getEmittedStrength() {
        if (type == CableType.HIGH_THROUGHPUT || value.signum() == 0) {
            return 0;
        }
        return type.lossy ? strongestLane() : 15;
    }

    /** The highest level standing among the four bit lanes this cable's width can hold. */
    private int strongestLane() {
        BigInteger nibble = BigInteger.valueOf(15);
        int lanes = Math.max(1, (type.bits + 3) / 4);
        int best = 0;
        for (int lane = 0; lane < lanes; lane++) {
            int level = value.shiftRight(lane * 4).and(nibble).intValue();
            if (level > best) {
                best = level;
            }
        }
        return Math.min(15, best);
    }

    /**
     * The level this cable shows out of one face. A redstone cable speaks only at the open end of its
     * straight segment: the face has to be free, and the face opposite it has to be where the run comes
     * from. A cable in the middle of a run therefore shows nothing, which is what keeps a bus from lighting
     * every lamp it passes, and the high throughput cable shows nothing at all because it carries data.
     */
    public int emittedStrengthTowards(Direction face) {
        int level = getEmittedStrength();
        if (level == 0 || face == null || connectedAt(face) || !connectedAt(face.getOpposite())) {
            return 0;
        }
        return level;
    }

    /** Whether something the bus talks to stands on that face, which is what makes it a joined face. */
    private boolean connectedAt(Direction face) {
        if (level == null) {
            return false;
        }
        BlockEntity other = level.getBlockEntity(worldPosition.relative(face));
        if (other instanceof CableBlockEntity cable) {
            return cable.getCableType() == type;
        }
        return CableNetwork.isBusDevice(other);
    }

    /** The cable's value clamped to a redstone strength range, used for tinting. */
    public int getStrengthForTint() {
        return getEmittedStrength();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("CableType", type.serializedName());
        tag.putByteArray("CableValue", value.toByteArray());
        tag.putShort("SourceBits", (short) Math.min(Short.MAX_VALUE, sourceBits));
        tag.putShort("SourceHops", (short) Math.min(Short.MAX_VALUE, hopsFromSource));
        tag.putInt("CutMask", cutMask);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        CableType loaded = CableType.bySerializedName(tag.getString("CableType"));
        type = loaded == null ? CableType.LOSSY_4 : loaded;
        byte[] bytes = tag.getByteArray("CableValue");
        value = bytes.length == 0 ? BigInteger.ZERO : new BigInteger(bytes);
        sourceBits = Math.max(0, tag.getShort("SourceBits"));
        hopsFromSource = Math.max(0, tag.getShort("SourceHops"));
        cutMask = tag.getInt("CutMask") & 0x3F;
        networkEpoch = -1L;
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

    /** Convenience for the network resolver. */
    static void notifyNeighboursOfChange(net.minecraft.server.level.ServerLevel level, BlockPos pos) {
        level.sendBlockUpdated(pos, level.getBlockState(pos), level.getBlockState(pos), Block.UPDATE_CLIENTS);
    }
}
