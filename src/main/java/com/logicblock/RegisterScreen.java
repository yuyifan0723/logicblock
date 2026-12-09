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
 * Shift register panel: the 32 slot cache with its valid, dirty and busy marks, the four bus
 * faces and the DMA state. The table is the visible half of the 256 byte cache that decouples
 * the 20 Hz processor from the 5 Hz memory bank.
 */
public class RegisterScreen extends Screen implements MenuAccess<RegisterMenu> {
    private static final int WIDTH = 214;
    private static final int HEIGHT = 176;
    private static final int COLUMN_WIDTH = WIDTH / 2 - 10;

    private final RegisterMenu menu;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private int leftPos;
    private int topPos;

    public RegisterScreen(RegisterMenu menu) {
        super(Component.translatable("container.logicblock.shift_register"));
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
        graphics.drawString(font, Component.translatable("gui.logicblock.register_capacity",
                        register == null ? 0 : register.capacityBytes() * 8,
                        register == null ? 0 : register.dmaQueueDepth() + register.dmaInFlightDepth()),
                x + 8, y + 20, EditorUi.TEXT_DIM, false);

        int tableTop = y + 32;
        for (int slot = 0; slot < ShiftRegisterBlockEntity.MAX_SLOTS; slot++) {
            int column = slot / 16;
            int row = slot % 16;
            int cellX = x + 8 + column * COLUMN_WIDTH;
            int cellY = tableTop + row * 7;
            if (register == null || slot >= register.capacityBytes() / ShiftRegisterBlockEntity.SLOT_BYTES) {
                graphics.drawString(font, Component.translatable("gui.logicblock.register_slot_empty", slot)
                        .getString(), cellX, cellY, EditorUi.TEXT_FAINT, false);
                continue;
            }
            String marks = (register.slotValid(slot) ? "V" : "-")
                    + (register.slotDirty(slot) ? "D" : "-")
                    + (register.slotBusy(slot) ? "B" : "-");
            int color = register.slotBusy(slot) ? EditorUi.WARN
                    : register.slotDirty(slot) ? EditorUi.ACCENT : EditorUi.TEXT;
            graphics.drawString(font, String.format("%2d %s %016x", slot, marks, register.slotValueOf(slot)),
                    cellX, cellY, color, false);
        }

        int buttonY = HEIGHT - 40;
        faceButton(graphics, hits, x + 8, y + buttonY, COLUMN_WIDTH - 4,
                "gui.logicblock.register_up", RegisterMenu.UP_FACE,
                register == null ? Direction.WEST : register.upFace(), mouseX, mouseY);
        faceButton(graphics, hits, x + 8 + COLUMN_WIDTH + 4, y + buttonY, COLUMN_WIDTH - 4,
                "gui.logicblock.register_down", RegisterMenu.DOWN_FACE,
                register == null ? Direction.EAST : register.downFace(), mouseX, mouseY);
        faceButton(graphics, hits, x + 8, y + buttonY + 18, COLUMN_WIDTH - 4,
                "gui.logicblock.register_bus_out", RegisterMenu.BUS_OUT_FACE,
                register == null ? Direction.SOUTH : register.busOutFace(), mouseX, mouseY);
        faceButton(graphics, hits, x + 8 + COLUMN_WIDTH + 4, y + buttonY + 18, (COLUMN_WIDTH - 4) / 2,
                "gui.logicblock.register_bus_in", RegisterMenu.BUS_IN_FACE,
                register == null ? Direction.NORTH : register.busInFace(), mouseX, mouseY);
        EditorUi.button(graphics, font, hits, x + 8 + COLUMN_WIDTH + 4 + (COLUMN_WIDTH - 4) / 2 + 3,
                y + buttonY + 18, (COLUMN_WIDTH - 4) / 2 - 3, 16,
                Component.translatable("gui.logicblock.register_halt").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(RegisterMenu.HALT));

        graphics.drawString(font, Component.translatable("gui.logicblock.register_hint"),
                x + 8, y + HEIGHT - 22, EditorUi.TEXT_FAINT, false);
        graphics.drawString(font, Component.translatable("gui.logicblock.register_timing"),
                x + 8, y + HEIGHT - 12, EditorUi.TEXT_FAINT, false);
    }

    private void faceButton(GuiGraphics graphics, List<EditorUi.Hit> hits, int x, int y, int width,
            String key, int action, Direction face, int mouseX, int mouseY) {
        EditorUi.button(graphics, font, hits, x, y, width, 16,
                Component.translatable(key, faceName(face.ordinal())).getString(),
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
        return Component.translatable("gui.logicblock.face." + Direction.values()[face].getName()).getString();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && EditorUi.click(hits, mouseX, mouseY)) {
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
