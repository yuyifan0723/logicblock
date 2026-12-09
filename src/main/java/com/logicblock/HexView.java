package com.logicblock;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * A sixteen column hex dump with an ASCII gutter, used by the register and memory bank panels
 * so a few hundred bits of storage stay readable. One page is 256 bytes, which is both the
 * whole slot cache and a convenient window into a file backed image.
 */
final class HexView {
    static final int COLUMNS = 16;
    static final int ROWS = 16;
    static final int PAGE_BYTES = COLUMNS * ROWS;
    static final int CELL_WIDTH = 9;
    static final int ROW_WIDTH = 34;
    static final int ROW_HEIGHT = 8;
    static final int ASCII_WIDTH = 7 * COLUMNS;

    private HexView() {
    }

    static int width() {
        return ROW_WIDTH + COLUMNS * CELL_WIDTH + 6 + ASCII_WIDTH;
    }

    static int height() {
        return ROWS * ROW_HEIGHT;
    }

    static void draw(GuiGraphics graphics, Font font, int x, int y, byte[] data, int base, int highlight,
            int textColor, int dimColor, int accentColor) {
        draw(graphics, font, x, y, data, base, highlight, highlight, textColor, dimColor, accentColor);
    }

    /**
     * Draws {@code data} starting at {@code base}, with the bytes from {@code from} to {@code to}
     * picked out. The address label shows the real offset inside the whole image, so paging and the
     * bank's word addressing stay comparable.
     */
    static void draw(GuiGraphics graphics, Font font, int x, int y, byte[] data, int base, int from,
            int to, int textColor, int dimColor, int accentColor) {
        for (int row = 0; row < ROWS; row++) {
            int rowStart = base + row * COLUMNS;
            graphics.drawString(font, String.format("%04x", rowStart), x, y + row * ROW_HEIGHT, dimColor, false);
            for (int column = 0; column < COLUMNS; column++) {
                int at = rowStart + column;
                int cellX = x + ROW_WIDTH + column * CELL_WIDTH;
                if (at >= data.length) {
                    break;
                }
                boolean chosen = from <= to && at >= from && at <= to;
                if (chosen) {
                    graphics.fill(cellX - 1, y + row * ROW_HEIGHT - 1,
                            cellX + CELL_WIDTH - 2, y + row * ROW_HEIGHT + 7, 0x40FFFFFF);
                }
                graphics.drawString(font, String.format("%02x", data[at] & 0xFF), cellX,
                        y + row * ROW_HEIGHT, chosen ? accentColor : textColor, false);
            }
            StringBuilder ascii = new StringBuilder(COLUMNS);
            for (int column = 0; column < COLUMNS; column++) {
                int at = rowStart + column;
                if (at >= data.length) {
                    break;
                }
                int value = data[at] & 0xFF;
                ascii.append(value >= 32 && value < 127 ? (char) value : '.');
            }
            graphics.drawString(font, ascii.toString(),
                    x + ROW_WIDTH + COLUMNS * CELL_WIDTH + 6, y + row * ROW_HEIGHT, dimColor, false);
        }
    }

    /** Byte offset under the cursor, or -1 when the pointer is outside the grid. */
    static int hoverOffset(int x, int y, double mouseX, double mouseY, int base) {
        int column = (int) ((mouseX - x - ROW_WIDTH) / CELL_WIDTH);
        int row = (int) ((mouseY - y) / ROW_HEIGHT);
        if (column < 0 || column >= COLUMNS || row < 0 || row >= ROWS) {
            return -1;
        }
        return base + row * COLUMNS + column;
    }
}
