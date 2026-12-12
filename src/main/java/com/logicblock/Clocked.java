package com.logicblock;

import javax.annotation.Nullable;

import net.minecraft.core.Direction;

/** A machine that steps on an external clock line rather than on its own tempo. */
interface Clocked {
    @Nullable
    Direction clockFace();

    boolean isClockFace(Direction face);

    void setClockFace(@Nullable Direction face);
}
