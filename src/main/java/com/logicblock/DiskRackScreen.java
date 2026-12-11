package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * Disk rack panel: the bays down the side and a hex editor over the selected disk. A byte is
 * picked with the cursor and then typed as two hexadecimal digits, which keeps the keyboard out
 * of everybody else's way and needs no text field that would swallow the delete key.
 */
public class DiskRackScreen extends Screen implements MenuAccess<DiskRackMenu> {
    /**
     * Opening a panel does not stop the world. Vanilla pauses in single player for its own
     * inventories only when the screen says so, and a circuit editor that freezes the tick would
     * freeze the very signals the player is watching.
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final int WIDTH = 396;
    private static final int HEIGHT = 236;
    private static final int BAY_WIDTH = 88;
    private static final int HEX_LEFT = 104;
    private static final int HEX_TOP = 30;

    private final DiskRackMenu menu;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private int leftPos;
    private int topPos;
    private int cursor = -1;
    private int typed = -1;

    public DiskRackScreen(DiskRackMenu menu) {
        super(EditorUi.text("container.logicblock.disk_rack"));
        this.menu = menu;
    }

    @Override
    public DiskRackMenu getMenu() {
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

        DiskRackBlockEntity rack = rack();
        for (int bay = 0; bay < DiskRackBlockEntity.MAX_DISKS; bay++) {
            final int slot = bay;
            ItemStack disk = rack == null || bay >= rack.disks().size()
                    ? ItemStack.EMPTY : rack.disks().get(bay);
            String label = disk.isEmpty()
                    ? EditorUi.text("gui.logicblock.rack_bay_empty", bay + 1).getString()
                    : EditorUi.text("gui.logicblock.rack_bay", bay + 1,
                            SolidStateDiskItem.getGrade(disk).serializedName.toUpperCase(),
                            SolidStateDiskItem.getSizeBytes(disk) / (1024 * 1024),
                            SolidStateDiskItem.getWrites(disk),
                            SolidStateDiskItem.damageMap(disk).size()).getString();
            EditorUi.button(graphics, font, hits, x + 6, y + 24 + bay * 18, BAY_WIDTH, 16, label,
                    rack != null && rack.selected() == bay ? EditorUi.BUTTON_ACTIVE : EditorUi.BUTTON,
                    mouseX, mouseY, () -> act(DiskRackMenu.SELECT_BASE + slot));
        }

        int buttonY = y + 24 + DiskRackBlockEntity.MAX_DISKS * 18 + 6;
        int cx = x + 6;
        cx = EditorUi.button(graphics, font, hits, cx, buttonY, 42, 16,
                EditorUi.text("gui.logicblock.rack_eject").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.EJECT)) + 3;
        EditorUi.button(graphics, font, hits, cx, buttonY, 42, 16,
                EditorUi.text("gui.logicblock.rack_format").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.FORMAT));

        byte[] window = rack == null ? new byte[0] : rack.viewBytes();
        int base = rack == null ? 0 : rack.viewOffset();
        int hexX = x + HEX_LEFT;
        HexView.draw(graphics, font, hexX, y + HEX_TOP, window, base, base + cursor,
                EditorUi.TEXT, EditorUi.TEXT_FAINT, EditorUi.WARN);

        int controlsY = y + HEX_TOP + HexView.height() + 6;
        cx = hexX;
        cx = EditorUi.button(graphics, font, hits, cx, controlsY, 54, 16,
                EditorUi.text("gui.logicblock.bank_prev").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.PAGE_BACK)) + 3;
        EditorUi.button(graphics, font, hits, cx, controlsY, 54, 16,
                EditorUi.text("gui.logicblock.bank_next").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.PAGE_FORWARD));
        graphics.drawString(font, EditorUi.text("gui.logicblock.rack_cursor",
                        cursor < 0 ? "-" : Integer.toHexString(base + cursor),
                        cursor < 0 || window.length <= cursor ? "-" : Integer.toHexString(window[cursor] & 0xFF),
                        typed < 0 ? "_" : Integer.toHexString(typed)),
                cx + 60, controlsY + 4, EditorUi.TEXT_DIM, false);

        // Shipping is what makes a disk usable as a picture source: the page goes to live memory and
        // the wall reads that, instead of the panel streaming off a drive every frame.
        int shipY = controlsY + 20;
        cx = hexX;
        cx = EditorUi.button(graphics, font, hits, cx, shipY, 54, 16,
                EditorUi.text("gui.logicblock.rack_ship").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.SHIP_NOW)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, shipY, 62, 16,
                EditorUi.text("gui.logicblock.rack_pump",
                        rack != null && rack.isPumping()
                                ? EditorUi.text("gui.logicblock.rack_pump_on").getString()
                                : EditorUi.text("gui.logicblock.rack_pump_off").getString()).getString(),
                rack != null && rack.isPumping() ? EditorUi.BUTTON_ACTIVE : EditorUi.BUTTON,
                mouseX, mouseY, () -> act(DiskRackMenu.TOGGLE_PUMP)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, shipY, 56, 16,
                EditorUi.text("gui.logicblock.rack_face", rack == null ? "up"
                        : EditorUi.text("gui.logicblock.face." + rack.shipFace().getName())
                                .getString()).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.CYCLE_SHIP_FACE)) + 3;
        EditorUi.button(graphics, font, hits, cx, shipY, 46, 16,
                EditorUi.text("gui.logicblock.rack_rate",
                        rack == null ? 4 : rack.pumpPeriod()).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.CYCLE_PERIOD));

        // A program is what lets a rack take a bus word as something other than a page number.
        int progY = shipY + 20;
        EditorUi.button(graphics, font, hits, hexX, progY, 154, 16,
                EditorUi.text("gui.logicblock.machine_program",
                        rack == null ? "raw" : rack.programLabel()).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.INSTALL_PROGRAM));
        EditorUi.button(graphics, font, hits, hexX + 158, progY, 60, 16,
                EditorUi.text("gui.logicblock.machine_program_clear").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.CLEAR_PROGRAM));
        cx = hexX + 222;
        EditorUi.button(graphics, font, hits, cx, progY, 40, 16,
                EditorUi.text("gui.logicblock.rack_in", rack == null ? "-"
                        : faceName(rack.inputFace())).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.CYCLE_INPUT_FACE));
        EditorUi.button(graphics, font, hits, cx + 44, progY, 40, 16,
                EditorUi.text("gui.logicblock.rack_out", rack == null ? "-"
                        : faceName(rack.outputFace())).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(DiskRackMenu.CYCLE_OUTPUT_FACE));

        List<String> files = rack == null ? List.of() : rack.files();
        int fileY = y + HEIGHT - 42;
        graphics.drawString(font, EditorUi.text("gui.logicblock.rack_files",
                files.isEmpty() ? "-" : String.join("  ", files)),
                x + 8, fileY, EditorUi.TEXT_FAINT, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.rack_hint"),
                x + 8, y + HEIGHT - 22, EditorUi.TEXT_FAINT, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.rack_wear"),
                x + 8, y + HEIGHT - 12, EditorUi.TEXT_FAINT, false);
    }

    private static String faceName(int face) {
        return EditorUi.text("gui.logicblock.face."
                + net.minecraft.core.Direction.values()[Math.abs(face)
                        % net.minecraft.core.Direction.values().length].getName()).getString();
    }

    private void act(int action) {
        var gameMode = Minecraft.getInstance().gameMode;
        if (gameMode != null) {
            gameMode.handleInventoryButtonClick(menu.containerId, action);
        }
    }

    private void sendEdit(int address, int value) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            connection.send(new ModNetwork.EditDiskPayload(address, value));
        }
    }

    private DiskRackBlockEntity rack() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockEntity(menu.getPos()) instanceof DiskRackBlockEntity rack ? rack : null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 1 && EditorUi.click(hits, mouseX, mouseY)) {
            return true;
        }
        int probe = HexView.hoverOffset(leftPos + HEX_LEFT, topPos + HEX_TOP, mouseX, mouseY, 0);
        DiskRackBlockEntity rack = rack();
        if (button == 0 && probe >= 0 && (rack == null || probe < rack.viewBytes().length)) {
            cursor = probe;
            typed = -1;
            return true;
        }
        if (button == 0 && EditorUi.click(hits, mouseX, mouseY)) {
            return true;
        }
        cursor = -1;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        int nibble = hexNibble(keyCode);
        if (cursor >= 0 && nibble >= 0) {
            if (typed < 0) {
                typed = nibble;
            } else {
                sendEdit(cursor, (typed << 4) | nibble);
                typed = -1;
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static int hexNibble(int keyCode) {
        if (keyCode >= GLFW.GLFW_KEY_0 && keyCode <= GLFW.GLFW_KEY_9) {
            return keyCode - GLFW.GLFW_KEY_0;
        }
        if (keyCode >= GLFW.GLFW_KEY_A && keyCode <= GLFW.GLFW_KEY_F) {
            return keyCode - GLFW.GLFW_KEY_A + 10;
        }
        return -1;
    }
}
