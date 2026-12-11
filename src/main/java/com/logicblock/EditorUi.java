package com.logicblock;

import java.util.List;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * Shared look and feel for the mod's panels: the circuit editor and the cable box both draw
 * their buttons, frames and hit testing from here so the two screens stay consistent.
 */
final class EditorUi {
    /**
     * A translation with arguments, made safe.
     *
     * <p>{@code Component.translatable} throws at construction time on any argument that is not a Component, a
     * Number, a Boolean or a String, and a screen that throws while rendering takes the whole client down with
     * it - which is exactly how a {@code 'V'} in the register panel and a {@code (char)} in the keyboard panel
     * crashed the game. Every panel builds its text through here, so a character or an enum cannot reach the
     * chat layer unconverted.
     */
    /**
     * A byte count the way a person reads one: 1536 becomes 1.5 KB rather than 0x600 or 1536.
     */
    public static String bytes(long count) {
        if (count < 1024L) {
            return count + " B";
        }
        String[] units = {"KB", "MB", "GB", "TB"};
        double value = count / 1024.0D;
        for (String unit : units) {
            if (value < 1024.0D || unit.equals(units[units.length - 1])) {
                return (value < 10.0D ? String.format("%.1f", value) : String.valueOf(Math.round(value))) + " " + unit;
            }
            value /= 1024.0D;
        }
        return count + " B";
    }

    public static Component text(String key, Object... args) {
        Object[] safe = new Object[args.length];
        for (int index = 0; index < args.length; index++) {
            Object arg = args[index];
            if (arg instanceof Component || arg instanceof Number || arg instanceof Boolean
                    || arg instanceof String || arg == null) {
                safe[index] = arg == null ? "-" : arg;
            } else {
                safe[index] = String.valueOf(arg);
            }
        }
        return Component.translatable(key, safe);
    }

    static final int BG = 0xF00B1220;
    static final int PANEL = 0xF0121A28;
    static final int PANEL_ALT = 0xF0142032;
    static final int LINE = 0xFF22304A;
    static final int FRAME = 0xFF555555;
    static final int BUTTON = 0xFF1B2637;
    static final int BUTTON_HOVER = 0xFF2A3D58;
    static final int BUTTON_ACTIVE = 0xFF3D6BB3;
    static final int ITEM_BG = 0xFF17202F;
    static final int TEXT = 0xFFD6E2F2;
    static final int TEXT_DIM = 0xFF7C90AD;
    static final int TEXT_FAINT = 0xFF516A8A;
    static final int ACCENT = 0xFF3B82C4;
    static final int OK = 0xFF34D399;
    static final int WARN = 0xFFFFD166;

    private EditorUi() {
    }

    record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        }
    }

    static void panel(GuiGraphics graphics, int x, int y, int w, int h) {
        graphics.fill(x, y, x + w, y + h, PANEL);
        graphics.fill(x, y, x + w, y + 1, FRAME);
        graphics.fill(x, y + h - 1, x + w, y + h, FRAME);
        graphics.fill(x, y, x + 1, y + h, FRAME);
        graphics.fill(x + w - 1, y, x + w, y + h, FRAME);
    }

    /** Draws a labelled button and records it for {@link #click}. Returns the next x offset. */
    static int button(GuiGraphics graphics, Font font, List<Hit> hits, int x, int y, int w, int h,
            String label, int background, int mouseX, int mouseY, Runnable action) {
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        graphics.fill(x, y, x + w, y + h, hovered ? BUTTON_HOVER : background);
        graphics.fill(x, y, x + w, y + 1, hovered ? ACCENT : LINE);
        graphics.fill(x, y + h - 1, x + w, y + h, 0x40000000);
        if (label != null && !label.isEmpty()) {
            String clipped = font.plainSubstrByWidth(label, w - 2);
            graphics.drawString(font, clipped, x + (w - font.width(clipped)) / 2, y + (h - 8) / 2, TEXT, false);
        }
        if (action != null) {
            hits.add(new Hit(x, y, w, h, action));
        }
        return x + w;
    }

    static boolean click(List<Hit> hits, double mouseX, double mouseY) {
        for (Hit hit : List.copyOf(hits)) {
            if (hit.contains(mouseX, mouseY)) {
                hit.action().run();
                return true;
            }
        }
        return false;
    }
}
