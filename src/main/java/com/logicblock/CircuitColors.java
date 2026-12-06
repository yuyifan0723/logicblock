package com.logicblock;

/** Bus colors shared by the circuit editor, the block tint and the wrench. */
public final class CircuitColors {
    public static final String[] HEX = {
            "#d9534f", "#e08a2b", "#3aa76d", "#3b82c4", "#8b5cf6", "#5c6b80"
    };
    public static final String[] NAMES = {
            "red", "orange", "green", "blue", "purple", "gray"
    };
    public static final int DEFAULT = 5;

    private CircuitColors() {
    }

    public static int indexOf(String hex) {
        if (hex != null) {
            for (int i = 0; i < HEX.length; i++) {
                if (HEX[i].equalsIgnoreCase(hex)) {
                    return i;
                }
            }
        }
        return DEFAULT;
    }

    public static String hex(int index) {
        return HEX[Math.max(0, Math.min(HEX.length - 1, index))];
    }

    public static int rgb(int index) {
        String hex = hex(index);
        return Integer.parseInt(hex.substring(1), 16);
    }

    public static int scaleRgb(int index, float scale) {
        int rgb = rgb(index);
        int r = (int) (((rgb >> 16) & 0xFF) * scale);
        int g = (int) (((rgb >> 8) & 0xFF) * scale);
        int b = (int) ((rgb & 0xFF) * scale);
        return (r << 16) | (g << 8) | b;
    }
}
