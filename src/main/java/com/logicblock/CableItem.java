package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Places a cable of one specific {@link CableType}. Cables that may not bend or branch are
 * rejected here, which is what forces long wide buses through cable boxes.
 */
public class CableItem extends BlockItem {
    private final CableType type;

    public CableItem(CableType type, Block block, Properties properties) {
        super(block, properties);
        this.type = type;
    }

    public CableType getType() {
        return type;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos target = context.getClickedPos().relative(context.getClickedFace());
        if (!level.isClientSide && context.getPlayer() != null && !isPlacementAllowed(level, target)) {
            context.getPlayer().displayClientMessage(Component.translatable("message.logicblock.cable_needs_box"), true);
            return InteractionResult.FAIL;
        }
        InteractionResult result = super.useOn(context);
        if (!level.isClientSide && result.consumesAction()) {
            if (level.getBlockEntity(target) instanceof CableBlockEntity cable) {
                cable.setType(type);
            }
            CableNetwork.bump(level);
        }
        return result;
    }

    @Override
    protected boolean updateCustomBlockEntityTag(BlockPos pos, Level level, @javax.annotation.Nullable Player player,
            ItemStack stack, net.minecraft.world.level.block.state.BlockState state) {
        boolean handled = super.updateCustomBlockEntityTag(pos, level, player, stack, state);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CableBlockEntity cable) {
            cable.setType(type);
        }
        return handled;
    }

    /**
     * A cable placement is legal when the new cable itself, and every already placed cable that
     * cannot bend, would still form a straight line (or a free-routing topology).
     */
    public boolean isPlacementAllowed(Level level, BlockPos pos) {
        if (level.isClientSide) {
            return true;
        }
        List<Direction> own = hypotheticalConnections(level, pos, type, pos);
        if (!type.freeRouting && !isStraight(own)) {
            return false;
        }
        for (Direction direction : own) {
            BlockPos neighbourPos = pos.relative(direction);
            BlockEntity neighbour = level.getBlockEntity(neighbourPos);
            if (neighbour instanceof CableBlockEntity cable && !cable.getCableType().freeRouting) {
                List<Direction> theirs = hypotheticalConnections(level, neighbourPos, cable.getCableType(), pos);
                if (!isStraight(theirs)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Diagnostics used by tests and operators to see why a placement would be rejected. */
    public String describePlacement(Level level, BlockPos pos) {
        List<Direction> own = hypotheticalConnections(level, pos, type, pos);
        StringBuilder builder = new StringBuilder("own" + own);
        for (Direction direction : own) {
            BlockPos neighbourPos = pos.relative(direction);
            BlockEntity neighbour = level.getBlockEntity(neighbourPos);
            if (neighbour instanceof CableBlockEntity cable) {
                builder.append(" / neighbour").append(neighbourPos)
                        .append(cable.getCableType())
                        .append(hypotheticalConnections(level, neighbourPos, cable.getCableType(), pos));
            }
        }
        return builder.toString();
    }

    private static List<Direction> hypotheticalConnections(Level level, BlockPos centre, CableType type, BlockPos extra) {
        List<Direction> result = new ArrayList<>();
        for (Direction direction : Direction.values()) {
            BlockPos other = centre.relative(direction);
            if (other.equals(extra)) {
                result.add(direction);
                continue;
            }
            BlockEntity entity = level.getBlockEntity(other);
            if (entity instanceof CableBlockEntity cable && cable.getCableType() == type) {
                result.add(direction);
            } else if (entity instanceof CircuitBlockEntity chip && chip.hasPaintedFace(direction.getOpposite().ordinal())) {
                result.add(direction);
            } else if (entity instanceof CableBoxBlockEntity || entity instanceof RepeaterBlockEntity
                    || entity instanceof ShiftRegisterBlockEntity) {
                result.add(direction);
            }
        }
        return result;
    }

    private static boolean isStraight(List<Direction> connections) {
        if (connections.size() <= 1) {
            return true;
        }
        if (connections.size() > 2) {
            return false;
        }
        return connections.get(0) == connections.get(1).getOpposite();
    }

    /** Reuse the block place context so sneaking placement onto a face still validates. */
    public boolean canPlace(BlockPlaceContext context) {
        return isPlacementAllowed(context.getLevel(), context.getClickedPos().relative(context.getClickedFace()));
    }
}
