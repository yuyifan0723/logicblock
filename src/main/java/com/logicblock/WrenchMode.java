package com.logicblock;

/**
 * What a shift click with the wrench does, in the shape Mekanism's configurator uses: shift and wheel to change
 * the mode, shift and click to apply it. Dismantle is the default, so shift clicking a programmed chip keeps
 * handing the design back exactly as it always did.
 */
public enum WrenchMode {
    DISMANTLE("dismantle"),
    CLOCK("clock"),
    CUT("cut"),
    FACE("face"),
    IN_FACE("in_face"),
    ROLE("role"),
    EJECT("eject"),
    WIDTH("width");

    private final String key;

    WrenchMode(String key) {
        this.key = key;
    }

    public String labelKey() {
        return "gui.logicblock.wrench_mode." + key;
    }

    public WrenchMode next() {
        WrenchMode[] values = values();
        return values[(ordinal() + 1) % values.length];
    }

    public static WrenchMode byOrdinal(int ordinal) {
        WrenchMode[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : DISMANTLE;
    }
}
