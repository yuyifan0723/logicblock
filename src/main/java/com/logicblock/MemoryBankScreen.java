package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Memory bank panel: installed sticks, the image as a hex dump, the bus faces and the clock.
 * The window is loaded on the server a page at a time, which is what keeps a 64 KB bank from
 * being copied wholesale into a client packet.
 */
public class MemoryBankScreen extends Screen implements MenuAccess<MemoryBankMenu> {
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
    private static final int HEIGHT = 272;
    private static final int HEX_TOP = 44;

    private final MemoryBankMenu menu;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private int leftPos;
    private int topPos;
    private int hoverByte = -1;

    public MemoryBankScreen(MemoryBankMenu menu) {
        super(EditorUi.text("container.logicblock.memory_bank"));
        this.menu = menu;
    }

    @Override
    public MemoryBankMenu getMenu() {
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

        MemoryBankBlockEntity bank = bank();
        long capacity = bank == null ? 0 : bank.capacityBytes();
        graphics.drawString(font, EditorUi.text("gui.logicblock.bank_capacity", EditorUi.bytes(capacity)),
                x + 8, y + 18, EditorUi.TEXT_DIM, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.bank_sticks", stickLine(bank)),
                x + 8, y + 29, EditorUi.TEXT, false);

        int base = bank == null ? 0 : bank.viewOffset();
        byte[] window = bank == null ? new byte[0] : bank.viewBytes();
        HexView.draw(graphics, font, x + 10, y + HEX_TOP, window, base, hoverByte,
                EditorUi.TEXT, EditorUi.TEXT_FAINT, EditorUi.WARN);

        int rowY = y + HEIGHT - 96;
        int cx = x + 8;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 54, 16,
                EditorUi.text("gui.logicblock.bank_prev").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.PAGE_BACK)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 54, 16,
                EditorUi.text("gui.logicblock.bank_next").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.PAGE_FORWARD)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 46, 16,
                EditorUi.text("gui.logicblock.clock_slower").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.CLOCK_SLOWER)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 46, 16,
                EditorUi.text("gui.logicblock.clock_faster").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.CLOCK_FASTER)) + 3;
        boolean paused = bank != null && bank.clock().paused();
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 52, 16,
                EditorUi.text(paused ? "gui.logicblock.clock_run" : "gui.logicblock.clock_pause").getString(),
                paused ? EditorUi.BUTTON_ACTIVE : EditorUi.BUTTON, mouseX, mouseY,
                () -> act(MemoryBankMenu.CLOCK_PAUSE)) + 3;
        EditorUi.button(graphics, font, hits, cx, rowY, 40, 16,
                EditorUi.text("gui.logicblock.clock_step").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.CLOCK_STEP));
        int clockDivider = bank == null
                ? MemoryBankBlockEntity.MIN_TICKS_BETWEEN_CYCLES : bank.clock().divider();
        graphics.drawString(font, EditorUi.text("gui.logicblock.clock_rate", clockDivider),
                x + WIDTH - 112, rowY + 4, EditorUi.TEXT_DIM, false);

        int faceY = y + HEIGHT - 76;
        EditorUi.button(graphics, font, hits, x + 8, faceY, 96, 16,
                EditorUi.text("gui.logicblock.bank_input",
                        faceName(bank == null ? 4 : bank.getInputFace())).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.INPUT_FACE_BASE));
        EditorUi.button(graphics, font, hits, x + 108, faceY, 96, 16,
                EditorUi.text("gui.logicblock.bank_output",
                        faceName(bank == null ? 5 : bank.getOutputFace())).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.OUTPUT_FACE_BASE));
        EditorUi.button(graphics, font, hits, x + WIDTH - 42, faceY, 34, 16,
                EditorUi.text("gui.logicblock.bank_eject").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.EJECT_STICK));

        // The program is what makes this bus word mean something other than the raw command layout.
        int progY = y + HEIGHT - 56;
        EditorUi.button(graphics, font, hits, x + 8, progY, 154, 16,
                EditorUi.text("gui.logicblock.machine_program",
                        bank == null ? "raw" : bank.programLabel()).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.INSTALL_PROGRAM));
        EditorUi.button(graphics, font, hits, x + 166, progY, 60, 16,
                EditorUi.text("gui.logicblock.machine_program_clear").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.CLEAR_PROGRAM));
        graphics.drawString(font, EditorUi.text("gui.logicblock.machine_program_hint"),
                x + 230, progY + 4, EditorUi.TEXT_FAINT, false);

        int stick = bank == null ? -1 : bank.stickAt(Math.max(0, hoverByte));
        graphics.drawString(font, EditorUi.text("gui.logicblock.bank_last",
                        bank == null ? "-" : String.valueOf(bank.lastAddress()),
                        bank == null ? 0 : bank.operationsPerformed()),
                x + 8, y + HEIGHT - 32, EditorUi.TEXT_DIM, false);
        if (bank != null && hoverByte >= 0) {
            graphics.drawString(font, EditorUi.text("gui.logicblock.bank_probe",
                            hoverByte, stick >= 0 ? stick + 1 : "-",
                            stick >= 0 ? hoverByte - stickBase(bank, stick) : 0),
                    x + 160, y + HEIGHT - 32, EditorUi.TEXT_DIM, false);
        }
        graphics.drawString(font, EditorUi.text("gui.logicblock.bank_hint"),
                x + 8, y + HEIGHT - 22, EditorUi.TEXT_FAINT, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.bank_timing"),
                x + 8, y + HEIGHT - 12, EditorUi.TEXT_FAINT, false);
    }

    private String stickLine(MemoryBankBlockEntity bank) {
        if (bank == null) {
            return "";
        }
        StringBuilder line = new StringBuilder();
        List<ItemStack> sticks = bank.sticks();
        for (int i = 0; i < MemoryBankBlockEntity.MAX_STICKS; i++) {
            if (i > 0) {
                line.append("  ");
            }
            line.append(i + 1).append(':').append(i < sticks.size()
                    ? EditorUi.bytes(MemoryStickItem.getSizeBytes(sticks.get(i))) : "--");
        }
        return line.toString();
    }

    private static int stickBase(MemoryBankBlockEntity bank, int stick) {
        int base = 0;
        List<ItemStack> sticks = bank.sticks();
        for (int i = 0; i < stick && i < sticks.size(); i++) {
            base += MemoryStickItem.getSizeBytes(sticks.get(i));
        }
        return base;
    }

    private void act(int action) {
        MemoryBankBlockEntity bank = bank();
        if (bank != null) {
            if (action == MemoryBankMenu.INPUT_FACE_BASE) {
                bank.cycleInputFace();
            } else if (action == MemoryBankMenu.OUTPUT_FACE_BASE) {
                bank.cycleOutputFace();
            } else {
                bank.ejectStick();
            }
        }
        var gameMode = Minecraft.getInstance().gameMode;
        if (gameMode != null) {
            gameMode.handleInventoryButtonClick(menu.containerId, action);
        }
    }

    private MemoryBankBlockEntity bank() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockEntity(menu.getPos()) instanceof MemoryBankBlockEntity bank ? bank : null;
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
        MemoryBankBlockEntity bank = bank();
        if (bank == null) {
            hoverByte = -1;
            return;
        }
        int probe = HexView.hoverOffset(leftPos + 10, topPos + HEX_TOP, mouseX, mouseY, bank.viewOffset());
        hoverByte = probe >= 0 && probe < bank.capacityBytes() ? probe : -1;
    }
}
