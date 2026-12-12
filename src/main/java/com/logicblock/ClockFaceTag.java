package com.logicblock;

import javax.annotation.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;

/**
 * Where a machine takes its clock from.
 *
 * <p>Nothing in this mod keeps time on its own any more: a machine is told when to step by a redstone line
 * plugged into one face, and that face is a setting. The value is written as an ordinal, with -1 for "no clock
 * face", so an old save that never set one keeps its existing behaviour.
 */
final class ClockFaceTag {
    static final String KEY = "ClockFace";
    static final int NONE = -1;

    private ClockFaceTag() {
    }

    @Nullable
    static Direction read(CompoundTag tag) {
        if (!tag.contains(KEY)) {
            return null;
        }
        int ordinal = tag.getInt(KEY);
        if (ordinal < 0 || ordinal >= Direction.values().length) {
            return null;
        }
        return Direction.values()[ordinal];
    }

    static void write(CompoundTag tag, @Nullable Direction face) {
        tag.putInt(KEY, face == null ? NONE : face.ordinal());
    }
}
