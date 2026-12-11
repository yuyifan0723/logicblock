package com.logicblock;

import java.math.BigInteger;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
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

    void setValueInternal(BigInteger value) {
        this.value = value;
        setChanged();
        notifyPlainReaders();
    }

    /**
     * Plain redstone readers are event driven: a lamp or a piston only looks again when a neighbour says
     * something changed. The notification is skipped while the four bits they can see stay where they were,
     * because a bus word moves far more often than its low nibble does.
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
     * The redstone strength this cable shows to the world. Vanilla caps a level at fifteen, so the low
     * nibble is what a lamp, a piston or another mod's circuit block can see; the rest of the word stays on
     * the bus, where it belongs.
     */
    public int getEmittedStrength() {
        int mask = Math.min(15, type.maxLaneValue());
        return value.and(BigInteger.valueOf(mask)).intValue();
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
