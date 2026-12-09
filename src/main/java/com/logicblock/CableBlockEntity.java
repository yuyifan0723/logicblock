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
    private long networkEpoch = -1L;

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
        setChanged();
        if (level != null) {
            CableNetwork.bump(level);
        }
    }

    public BigInteger getValue() {
        return value;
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
    }

    /** The cable's value clamped to a redstone strength range, used for tinting. */
    public int getStrengthForTint() {
        int mask = type.bits >= 4 ? 15 : type.maxLaneValue();
        return value.and(BigInteger.valueOf(mask)).intValue();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("CableType", type.serializedName());
        tag.putByteArray("CableValue", value.toByteArray());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        CableType loaded = CableType.bySerializedName(tag.getString("CableType"));
        type = loaded == null ? CableType.LOSSY_4 : loaded;
        byte[] bytes = tag.getByteArray("CableValue");
        value = bytes.length == 0 ? BigInteger.ZERO : new BigInteger(bytes);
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
