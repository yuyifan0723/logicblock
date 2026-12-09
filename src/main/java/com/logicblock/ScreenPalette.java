package com.logicblock;

/**
 * The sixteen colours a screen pixel can take. A nibble is what fits on the bus, so the palette
 * is fixed rather than a full RGB channel: index zero means the pixel is dark.
 */
final class ScreenPalette {
    static final int COUNT = 16;
    private static final int[] RGB = {
            0x000000, 0x2A1F3E, 0x3B2E6E, 0x2F5DB0, 0x3FA9F5, 0x4ED8C4,
            0x37C46B, 0x9BE564, 0xF4E44C, 0xF5A623, 0xE86A24, 0xD83838,
            0xB0357F, 0x7E57C2, 0xC9C9D6, 0xFFFFFF,
    };

    private ScreenPalette() {
    }

    static int rgb(int index) {
        return RGB[Math.max(0, Math.min(COUNT - 1, index))];
    }

    static int normalize(int value) {
        return Math.max(0, Math.min(COUNT - 1, value));
    }
}
