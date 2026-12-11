package com.logicblock;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Keyboard capture panel. Every key pressed while it is open becomes an eight bit code on the bus;
 * the left shift key lets go, which is how the design releases the keyboard without the player
 * having to close a window first.
 */
public class KeyboardScreen extends Screen implements MenuAccess<KeyboardMenu> {
    /**
     * Opening a panel does not stop the world. Vanilla pauses in single player for its own
     * inventories only when the screen says so, and a circuit editor that freezes the tick would
     * freeze the very signals the player is watching.
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final int WIDTH = 220;
    private static final int HEIGHT = 118;
    private final KeyboardMenu menu;
    private int lastCode = KeyboardBlockEntity.NO_KEY;
    private int sent;

    public KeyboardScreen(KeyboardMenu menu) {
        super(EditorUi.text("container.logicblock.keyboard"));
        this.menu = menu;
    }

    @Override
    public KeyboardMenu getMenu() {
        return menu;
    }

    @Override
    protected void init() {
        // No widgets: the whole panel exists to swallow the keyboard.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        EditorUi.panel(graphics, x, y, WIDTH, HEIGHT);
        graphics.drawString(font, title, x + 8, y + 8, EditorUi.TEXT, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.keyboard_code",
                        lastCode < 0 ? "--" : String.format("%02x", lastCode),
                        lastCode >= 32 && lastCode < 127 ? String.valueOf((char) lastCode) : "空白"),
                x + 8, y + 26, EditorUi.TEXT_DIM, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.keyboard_sent", sent),
                x + 8, y + 40, EditorUi.TEXT_DIM, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.keyboard_hint"),
                x + 8, y + 62, EditorUi.TEXT_FAINT, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.keyboard_release"),
                x + 8, y + 74, EditorUi.TEXT_FAINT, false);

        for (int index = 0; index < 16; index++) {
            int cx = x + 8 + (index % 8) * 26;
            int cy = y + 88 + (index / 8) * 14;
            boolean lit = lastCode >= 0 && (lastCode & 0xFF) == index;
            graphics.fill(cx, cy, cx + 22, cy + 10, lit ? EditorUi.BUTTON_ACTIVE : EditorUi.ITEM_BG);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_LEFT_SHIFT) {
            send(0, true);
            onClose();
            return true;
        }
        int special = KeyboardBlockEntity.codeFor(keyCode, -1);
        if (special == 0) {
            // Printable characters arrive through charTyped instead, with their real ASCII code.
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        type(special);
        return true;
    }

    /** A mouse panel takes clicks instead of characters. */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (isMouse()) {
            int code = switch (button) {
                case 0 -> MouseBlockEntity.BUTTON_LEFT;
                case 1 -> MouseBlockEntity.BUTTON_RIGHT;
                case 2 -> MouseBlockEntity.BUTTON_MIDDLE;
                default -> -1;
            };
            if (code > 0) {
                lastCode = code;
                sent++;
                send(code, false);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isMouse()) {
            int code = scrollY > 0 ? MouseBlockEntity.WHEEL_UP : MouseBlockEntity.WHEEL_DOWN;
            lastCode = code;
            sent++;
            send(code, false);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private boolean isMouse() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockEntity(menu.getPos()) instanceof MouseBlockEntity;
    }

    @Override
    public boolean charTyped(char ch, int keyCode) {
        type(ch & 0xFF);
        return true;
    }

    private void type(int code) {
        lastCode = code;
        sent++;
        send(code, false);
    }

    private void send(int code, boolean release) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            connection.send(new ModNetwork.KeyboardKeyPayload(menu.getPos(), code, release));
        }
    }

    /** The keyboard is only live while this panel is up, so closing it lets go of the key state. */
    @Override
    public void onClose() {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            connection.send(new ModNetwork.KeyboardKeyPayload(menu.getPos(), 0, true));
        }
        super.onClose();
    }

    public net.minecraft.core.BlockPos keyboardPosition() {
        return menu.getPos();
    }
}
