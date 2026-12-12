package com.logicblock;

import java.util.Locale;

/**
 * Cable catalogue. Only the 1-bit lossless and the 4-bit lossy cable may bend or branch;
 * every other cable has to be routed through a cable box.
 */
public enum CableType {
    LOSSY_4(4, true, true, 0),
    LOSSY_8(8, true, false, 1),
    LOSSY_16(16, true, false, 4),
    LOSSY_32(32, true, false, 5),
    LOSSY_128(128, true, false, 3),
    LOSSLESS_1(1, false, true, 2),
    LOSSLESS_2(2, false, false, 2),
    LOSSLESS_4(4, false, false, 3),
    LOSSLESS_8(8, false, false, 4),
    LOSSLESS_32(32, false, false, 5),
    // The data bus is not wiring in the redstone sense: it bends wherever the player routes it and needs no
    // junction box, and it answers nothing to a plain redstone reader.
    HIGH_THROUGHPUT(128, false, true, 3, "cable_high_throughput");

    public final int bits;
    public final boolean lossy;
    /** Whether this cable may turn and split on its own. The data bus may, the wide redstone widths cannot. */
    public final boolean freeRouting;
    /** Bus colour used for the block tint and the palette. */
    public final int colorIndex;
    private final String itemName;

    CableType(int bits, boolean lossy, boolean freeRouting, int colorIndex) {
        this(bits, lossy, freeRouting, colorIndex,
                "cable_" + (lossy ? "lossy_" : "lossless_") + bits);
    }

    CableType(int bits, boolean lossy, boolean freeRouting, int colorIndex, String itemName) {
        this.bits = bits;
        this.lossy = lossy;
        this.freeRouting = freeRouting;
        this.colorIndex = colorIndex;
        this.itemName = itemName;
    }

    /** The widths drawn as a transmitter with connection stubs: one bit lossless and four bit lossy. */
    public boolean isLowBit() {
        return this == LOSSLESS_1 || this == LOSSY_4;
    }

    /** The data bus, which is not a redstone cable and carries its own skin. */
    public boolean isData() {
        return this == HIGH_THROUGHPUT;
    }

    public boolean isBendable() {
        return freeRouting;
    }

    public String serializedName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String itemName() {
        return itemName;
    }

    public int maxLaneValue() {
        return bits >= 32 ? Integer.MAX_VALUE : (1 << bits) - 1;
    }

    public static CableType bySerializedName(String name) {
        for (CableType type : values()) {
            if (type.serializedName().equals(name)) {
                return type;
            }
        }
        return null;
    }
}
