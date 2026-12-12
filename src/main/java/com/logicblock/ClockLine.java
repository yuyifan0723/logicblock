package com.logicblock;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The redstone line a machine takes its beat from.
 *
 * <p>Nothing in this mod keeps its own tempo once a clock face is set: the machine steps on an edge of the
 * redstone feeding that face, in either direction, which is how several stores in one circuit stay in step. Only
 * a block that declares itself a signal source counts - a lamp or a wall sitting on the face is silence - and a
 * change arriving faster than two ticks apart is dropped, which is the fastest a redstone line carries an edge.
 */
final class ClockLine {
    /** Two ticks is the shortest believable gap between edges of a redstone line. */
    static final int MIN_TICKS = 2;

    private int lastLevel = -1;
    private int cooldown;

    /** True on an accepted edge of the line on this face; always false while no face is set. */
    boolean step(Level world, BlockPos pos, @Nullable Direction face) {
        if (cooldown > 0) {
            cooldown--;
        }
        if (face == null) {
            return false;
        }
        BlockPos line = pos.relative(face);
        BlockState state = world.getBlockState(line);
        int level = state.isSignalSource() ? state.getSignal(world, line, face) : 0;
        if (lastLevel < 0) {
            // The first look only establishes where the line is sitting; it is not an edge.
            lastLevel = level;
            return false;
        }
        if (level == lastLevel) {
            return false;
        }
        lastLevel = level;
        if (cooldown > 0) {
            return false;
        }
        cooldown = MIN_TICKS;
        return true;
    }

    /** Forgets the line, so a machine that has its clock face pulled out starts fresh when one is set again. */
    void reset() {
        lastLevel = -1;
        cooldown = 0;
    }
}
