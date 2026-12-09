package com.logicblock;

/** Tunables that the {@code /logicblock} command family exposes to operators. */
public final class CableSettings {
    /** Lossy cables lose one unit of value every this-many blocks. */
    private static int blocksPerLossPoint = 2;

    private CableSettings() {
    }

    public static int blocksPerLossPoint() {
        return blocksPerLossPoint;
    }

    public static void setBlocksPerLossPoint(int value) {
        blocksPerLossPoint = Math.max(1, Math.min(64, value));
    }
}
