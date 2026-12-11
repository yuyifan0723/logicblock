package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.ChatFormatting;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Places a cable of one specific {@link CableType}.
 *
 * <p>Nothing is refused here. An earlier version rejected a wide cable placement that would have formed a
 * corner, which meant a player could not lay two wide cables side by side at all - a wall of cable, a run that
 * passes a machine, any dense wiring - and the rejection read as a broken item rather than as a routing rule.
 * A cable that cannot bend is now simply a cable whose signal goes straight through: it may touch anything, and
 * the solver refuses to carry a word around the corner, which is the same shape vanilla rails have.
 */
public class CableItem extends BlockItem {
    private final CableType type;

    public CableItem(CableType type, Block block, Properties properties) {
        super(block, properties);
        this.type = type;
    }

    /**
     * The width is the number a player has to get right before laying anything, and it is not visible from the
     * item, so the tooltip states it: how many bits the run carries, whether they decay, and whether the run
     * may be turned by hand or has to come through a box.
     */
    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
            TooltipFlag flag) {
        tooltip.add(Component.translatable(type.lossy
                        ? "tooltip.logicblock.cable_lossy" : "tooltip.logicblock.cable_lossless",
                        type.bits, CableSettings.blocksPerLossPoint())
                .withStyle(ChatFormatting.GRAY));
        String routing = type == CableType.HIGH_THROUGHPUT ? "tooltip.logicblock.cable_data"
                : type.freeRouting ? "tooltip.logicblock.cable_bends" : "tooltip.logicblock.cable_box_turn";
        tooltip.add(Component.translatable(routing).withStyle(ChatFormatting.GRAY));
    }

    public CableType getType() {
        return type;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos target = context.getClickedPos().relative(context.getClickedFace());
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
     * Whether a cable of this width, standing at {@code pos} with these neighbours, would have to turn a
     * corner to keep the run alive. Placement never depends on the answer any more; the microscope reports it,
     * because a corner is exactly where a wide bus stops carrying anything and a player wants to be told so.
     */
    public boolean bendsAt(Level level, BlockPos pos) {
        if (type.freeRouting || level.isClientSide) {
            return false;
        }
        return !isStraight(hypotheticalConnections(level, pos, type, pos));
    }

    /**
     * Whether this cable may go down at that position. Always true: a wide cable is allowed to touch whatever
     * it likes, and the solver is what refuses to send a word around a corner. Kept as a method because the
     * placement preview and the tests both want to ask.
     */
    public boolean canPlaceAt(Level level, BlockPos pos) {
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

    /** Kept for the placement preview: a wide cable may always be placed, so this is always true. */
    public boolean canPlace(BlockPlaceContext context) {
        return true;
    }
}
