package com.logicblock;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;

/**
 * Cable box panel. It reuses {@link EditorUi} (the same chrome, buttons and hit testing as
 * the circuit editor) and adds a lane map so the slice each face owns is visible at a glance.
 */
public class CableBoxScreen extends Screen implements MenuAccess<CableBoxMenu> {
    /**
     * Opening a panel does not stop the world. Vanilla pauses in single player for its own
     * inventories only when the screen says so, and a circuit editor that freezes the tick would
     * freeze the very signals the player is watching.
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final int WIDTH = 200;
    private static final int HEIGHT = 176;
    private static final int ROW_HEIGHT = 18;
    private static final int LANE_CELLS = 16;

    private final CableBoxMenu menu;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private int leftPos;
    private int topPos;

    public CableBoxScreen(CableBoxMenu menu) {
        super(EditorUi.text("container.logicblock.cable_box"));
        this.menu = menu;
    }

    @Override
    public CableBoxMenu getMenu() {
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

        CableBoxBlockEntity box = box();

        // Lane map: one cell per 8 bits of the internal bus.
        int mapY = y + 18;
        graphics.drawString(font, EditorUi.text("gui.logicblock.box_lanes"), x + 8, mapY, EditorUi.TEXT_DIM, false);
        int cellWidth = (WIDTH - 16) / LANE_CELLS;
        int mapRowY = mapY + 11;
        graphics.fill(x + 8, mapRowY, x + 8 + cellWidth * LANE_CELLS, mapRowY + 10, EditorUi.ITEM_BG);
        for (int face = 0; face < CableBoxBlockEntity.FACES; face++) {
            if (box == null || box.getRole(face) == CableBoxBlockEntity.ROLE_OFF) {
                continue;
            }
            int color = box.getColor(face);
            if (color < 0) {
                continue;
            }
            int firstCell = box.getOffset(face) / 8;
            int cells = Math.max(1, (box.getWidth(face) + 7) / 8);
            int fill = 0xFF000000 | CircuitColors.rgb(color);
            for (int i = 0; i < cells && firstCell + i < LANE_CELLS; i++) {
                int cx = x + 8 + (firstCell + i) * cellWidth;
                graphics.fill(cx, mapRowY + 1, cx + cellWidth, mapRowY + 9, fill);
            }
        }
        for (int i = 1; i < LANE_CELLS; i++) {
            graphics.fill(x + 8 + i * cellWidth, mapRowY, x + 9 + i * cellWidth, mapRowY + 10, EditorUi.LINE);
        }

        int headerY = mapRowY + 16;
        graphics.drawString(font, EditorUi.text("gui.logicblock.box_role"), x + 46, headerY, EditorUi.TEXT_DIM, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.box_color"), x + 78, headerY, EditorUi.TEXT_DIM, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.box_width"), x + 112, headerY, EditorUi.TEXT_DIM, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.box_offset"), x + 150, headerY, EditorUi.TEXT_DIM, false);

        int rowsY = headerY + 12;
        for (int face = 0; face < CableBoxBlockEntity.FACES; face++) {
            int rowY = rowsY + face * ROW_HEIGHT;
            graphics.drawString(font, faceName(face), x + 8, rowY + 4, EditorUi.TEXT, false);
            button(graphics, x + 46, rowY, 28, 14, roleText(box, face), face, mouseX, mouseY);
            button(graphics, x + 78, rowY, 28, 14, colorText(box, face), CableBoxMenu.COLOR_BASE + face, mouseX, mouseY);
            button(graphics, x + 112, rowY, 32, 14, widthText(box, face), CableBoxMenu.WIDTH_BASE + face, mouseX, mouseY);
            button(graphics, x + 150, rowY, 30, 14, offsetText(box, face), CableBoxMenu.OFFSET_BASE + face, mouseX, mouseY);
        }

        String bus = box == null ? "-" : toHex(box.busValue());
        graphics.drawString(font, EditorUi.text("gui.logicblock.box_bus", bus),
                x + 8, y + HEIGHT - 24, EditorUi.TEXT_DIM, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.box_hint"),
                x + 8, y + HEIGHT - 12, EditorUi.TEXT_FAINT, false);
    }

    private void button(GuiGraphics graphics, int x, int y, int w, int h, String label, int action,
            int mouseX, int mouseY) {
        EditorUi.button(graphics, font, hits, x, y, w, h, label, EditorUi.BUTTON, mouseX, mouseY, () -> act(action));
    }

    /** Apply locally for instant feedback, then let the server confirm through the menu. */
    private void act(int action) {
        CableBoxBlockEntity box = box();
        int face = action % 10;
        if (box != null) {
            if (action < CableBoxMenu.COLOR_BASE) {
                box.cycleRole(face);
            } else if (action < CableBoxMenu.WIDTH_BASE) {
                box.cycleColor(face);
            } else if (action < CableBoxMenu.OFFSET_BASE) {
                box.cycleWidth(face);
            } else {
                box.cycleOffset(face);
            }
        }
        var gameMode = Minecraft.getInstance().gameMode;
        if (gameMode != null) {
            gameMode.handleInventoryButtonClick(menu.containerId, action);
        }
    }

    private CableBoxBlockEntity box() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockEntity(menu.getPos()) instanceof CableBoxBlockEntity box ? box : null;
    }

    private static String faceName(int face) {
        return EditorUi.text("gui.logicblock.face." + Direction.values()[face].getName()).getString();
    }

    private static String roleText(CableBoxBlockEntity box, int face) {
        int role = box == null ? CableBoxBlockEntity.ROLE_OFF : box.getRole(face);
        return switch (role) {
            case CableBoxBlockEntity.ROLE_IN -> EditorUi.text("gui.logicblock.box_role.in").getString();
            case CableBoxBlockEntity.ROLE_OUT -> EditorUi.text("gui.logicblock.box_role.out").getString();
            default -> EditorUi.text("gui.logicblock.box_role.off").getString();
        };
    }

    private static String colorText(CableBoxBlockEntity box, int face) {
        int color = box == null ? -1 : box.getColor(face);
        return color < 0 ? "-" : EditorUi.text("color.logicblock." + CircuitColors.NAMES[color]).getString();
    }

    private static String widthText(CableBoxBlockEntity box, int face) {
        return (box == null ? 8 : box.getWidth(face)) + "b";
    }

    private static String offsetText(CableBoxBlockEntity box, int face) {
        return "@" + (box == null ? 0 : box.getOffset(face));
    }

    private static String toHex(BigInteger value) {
        if (value == null || value.signum() == 0) {
            return "0";
        }
        return "0x" + value.toString(16);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && EditorUi.click(hits, mouseX, mouseY)) {
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
