package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;

/**
 * Shift register panel: the slot cache as a hex dump, the four bus faces and the clock. The
 * cache is one 256 byte page, so the whole thing is on screen at once and the hex view replaces
 * what would otherwise be thirty two unreadable bit fields.
 */
public class RegisterScreen extends Screen implements MenuAccess<RegisterMenu> {
    /**
     * Opening a panel does not stop the world. Vanilla pauses in single player for its own
     * inventories only when the screen says so, and a circuit editor that freezes the tick would
     * freeze the very signals the player is watching.
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final int WIDTH = HexView.width() + 20;
    private static final int HEIGHT = 224;

    private final RegisterMenu menu;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private int leftPos;
    private int topPos;
    private int hoverByte = -1;

    public RegisterScreen(RegisterMenu menu) {
        super(EditorUi.text("container.logicblock.shift_register"));
        this.menu = menu;
    }

    @Override
    public RegisterMenu getMenu() {
        return menu;
    }

    @Override
    protected void init() {
        leftPos = (width - WIDTH) / 2;
        topPos = (height - HEIGHT) / 2;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        hits.clear();

        int x = leftPos;
        int y = topPos;
        EditorUi.panel(graphics, x, y, WIDTH, HEIGHT);
        graphics.drawString(font, title, x + 8, y + 6, EditorUi.TEXT, false);

        ShiftRegisterBlockEntity register = register();
        graphics.drawString(font, EditorUi.text("gui.logicblock.register_capacity",
                        register == null ? 0 : register.capacityBytes() * 8,
                        register == null ? 0 : register.dmaQueueDepth() + register.dmaInFlightDepth()),
                x + 8, y + 20, EditorUi.TEXT_DIM, false);

        byte[] data = register == null ? new byte[0] : register.storageBytes();
        int hexTop = y + 32;
        HexView.draw(graphics, font, x + 10, hexTop, data, 0, hoverByte,
                EditorUi.TEXT, EditorUi.TEXT_FAINT, EditorUi.WARN);
        graphics.drawString(font, EditorUi.text("gui.logicblock.register_legend"),
                x + 10, y + 164, EditorUi.TEXT_FAINT, false);

        int clockY = y + 176;
        int clockDivider = register == null ? 1 : register.clock().divider();
        boolean paused = register != null && register.clock().paused();
        int cx = x + 8;
        cx = EditorUi.button(graphics, font, hits, cx, clockY, 46, 16,
                EditorUi.text("gui.logicblock.clock_slower").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(RegisterMenu.CLOCK_SLOWER)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, clockY, 46, 16,
                EditorUi.text("gui.logicblock.clock_faster").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(RegisterMenu.CLOCK_FASTER)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, clockY, 52, 16,
                EditorUi.text(paused ? "gui.logicblock.clock_run" : "gui.logicblock.clock_pause").getString(),
                paused ? EditorUi.BUTTON_ACTIVE : EditorUi.BUTTON, mouseX, mouseY,
                () -> act(RegisterMenu.CLOCK_PAUSE)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, clockY, 40, 16,
                EditorUi.text("gui.logicblock.clock_step").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(RegisterMenu.CLOCK_STEP)) + 3;
        EditorUi.button(graphics, font, hits, cx, clockY, 44, 16,
                EditorUi.text("gui.logicblock.register_halt").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(RegisterMenu.HALT));
        graphics.drawString(font, EditorUi.text("gui.logicblock.clock_rate",
                clockDivider), x + WIDTH - 96, clockY + 4, EditorUi.TEXT_DIM, false);

        int faceY = y + 198;
        int half = (WIDTH - 20) / 4;
        faceButton(graphics, hits, x + 8, faceY, half - 3,
                "gui.logicblock.register_up", RegisterMenu.UP_FACE,
                register == null ? Direction.WEST : register.upFace(), mouseX, mouseY);
        faceButton(graphics, hits, x + 8 + half, faceY, half - 3,
                "gui.logicblock.register_down", RegisterMenu.DOWN_FACE,
                register == null ? Direction.EAST : register.downFace(), mouseX, mouseY);
        faceButton(graphics, hits, x + 8 + half * 2, faceY, half - 3,
                "gui.logicblock.register_bus_out", RegisterMenu.BUS_OUT_FACE,
                register == null ? Direction.SOUTH : register.busOutFace(), mouseX, mouseY);
        faceButton(graphics, hits, x + 8 + half * 3, faceY, half - 3,
                "gui.logicblock.register_bus_in", RegisterMenu.BUS_IN_FACE,
                register == null ? Direction.NORTH : register.busInFace(), mouseX, mouseY);

        if (register != null && hoverByte >= 0 && hoverByte < data.length) {
            int slot = register.slotAtByte(hoverByte);
            boolean known = slot >= 0;
            graphics.drawString(font, EditorUi.text("gui.logicblock.register_byte_probe",
                            hoverByte, data[hoverByte] & 0xFF, known ? slot : "-",
                            // A char argument is not one of the types a translatable accepts, and the client
                            // takes the whole screen down trying to render it: these have to be strings.
                            known && register.slotValid(slot) ? "V" : "-",
                            known && register.slotDirty(slot) ? "D" : "-",
                            known && register.slotBusy(slot) ? "B" : "-"),
                    x + 8, y + HEIGHT - 12, EditorUi.TEXT_DIM, false);
        }
    }

    private void faceButton(GuiGraphics graphics, List<EditorUi.Hit> hits, int x, int y, int width,
            String key, int action, Direction face, int mouseX, int mouseY) {
        EditorUi.button(graphics, font, hits, x, y, width, 16,
                EditorUi.text(key, faceName(face.ordinal())).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(action));
    }

    private void act(int action) {
        var gameMode = Minecraft.getInstance().gameMode;
        if (gameMode != null) {
            gameMode.handleInventoryButtonClick(menu.containerId, action);
        }
    }

    private ShiftRegisterBlockEntity register() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockEntity(menu.getPos()) instanceof ShiftRegisterBlockEntity register
                ? register : null;
    }

    private static String faceName(int face) {
        return EditorUi.text("gui.logicblock.face." + Direction.values()[face].getName()).getString();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && EditorUi.click(hits, mouseX, mouseY)) {
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        ShiftRegisterBlockEntity register = register();
        if (register == null) {
            hoverByte = -1;
            return;
        }
        int probe = HexView.hoverOffset(leftPos + 10, topPos + 32, mouseX, mouseY, 0);
        hoverByte = probe >= 0 && probe < register.capacityBytes() ? probe : -1;
    }
}
