package com.logicblock;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Which blocks a creative player just broke.
 *
 * <p>Vanilla hands nothing back for a creative click, but the machines in this mod hold their contents in a
 * block entity - a programmed circuit, the disks in a rack, the width of a cable - and the only hook that runs
 * late enough to release them, {@code onRemove}, never sees a player. Without this, a creative player rearranging
 * a build would spawn a duplicate circuit item for every block they removed, which is an item dupe rather than a
 * convenience.
 *
 * <p>The mark is set from {@code playerWillDestroy} and cleared by {@link #consume}, both of which happen inside
 * the same call, so an entry never outlives the click that made it.
 */
final class CreativeBreaks {
    private static final Map<String, Boolean> MARKED = new ConcurrentHashMap<>();

    private CreativeBreaks() {
    }

    static void record(Level level, BlockPos pos, Player player) {
        if (level != null && !level.isClientSide && player != null && player.isCreative()) {
            MARKED.put(leveldimensionKey(level, pos), Boolean.TRUE);
        }
    }

    /** True once per marked break, so a later removal of a block placed at the same spot is not silenced. */
    static boolean consume(Level level, BlockPos pos) {
        return MARKED.remove(leveldimensionKey(level, pos)) != null;
    }

    /** Positions repeat across dimensions, so the key carries which one. */
    private static String leveldimensionKey(Level level, BlockPos pos) {
        return level.dimension().location() + "@" + pos.asLong();
    }
}
