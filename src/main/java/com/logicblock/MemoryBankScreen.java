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

/** Memory bank panel: capacity, installed sticks, bus faces and the last operation. */
public class MemoryBankScreen extends Screen implements MenuAccess<MemoryBankMenu> {
    private static final int WIDTH = 178;
    private static final int HEIGHT = 132;

    private final MemoryBankMenu menu;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private int leftPos;
    private int topPos;

    public MemoryBankScreen(MemoryBankMenu menu) {
        super(Component.translatable("container.logicblock.memory_bank"));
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
        int capacityKb = bank == null ? 0 : bank.capacityBytes() / 1024;
        graphics.drawString(font, Component.translatable("gui.logicblock.bank_capacity", capacityKb),
                x + 8, y + 22, EditorUi.TEXT_DIM, false);

        int rowY = y + 36;
        if (bank != null) {
            List<ItemStack> sticks = bank.sticks();
            for (int i = 0; i < MemoryBankBlockEntity.MAX_STICKS; i++) {
                String label;
                if (i < sticks.size()) {
                    label = Component.translatable("gui.logicblock.bank_slot_used",
                            i + 1, MemoryStickItem.getSizeBytes(sticks.get(i)) / 1024).getString();
                } else {
                    label = Component.translatable("gui.logicblock.bank_slot_empty", i + 1).getString();
                }
                graphics.drawString(font, label, x + 8, rowY, EditorUi.TEXT, false);
                rowY += 11;
            }
        }

        graphics.drawString(font, Component.translatable("gui.logicblock.bank_last",
                        bank == null ? "-" : String.valueOf(bank.lastAddress()),
                        bank == null ? 0 : bank.operationsPerformed()),
                x + 8, rowY + 3, EditorUi.TEXT_DIM, false);

        int buttonY = HEIGHT - 34;
        EditorUi.button(graphics, font, hits, x + 8, y + buttonY, 60, 16,
                Component.translatable("gui.logicblock.bank_input", faceName(bank == null ? 4 : bank.getInputFace())).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.INPUT_FACE_BASE));
        EditorUi.button(graphics, font, hits, x + 72, y + buttonY, 60, 16,
                Component.translatable("gui.logicblock.bank_output", faceName(bank == null ? 5 : bank.getOutputFace())).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.OUTPUT_FACE_BASE));
        EditorUi.button(graphics, font, hits, x + 136, y + buttonY, 34, 16,
                Component.translatable("gui.logicblock.bank_eject").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(MemoryBankMenu.EJECT_STICK));

        graphics.drawString(font, Component.translatable("gui.logicblock.bank_hint"),
                x + 8, y + HEIGHT - 22, EditorUi.TEXT_FAINT, false);
        graphics.drawString(font, Component.translatable("gui.logicblock.bank_timing"),
                x + 8, y + HEIGHT - 12, EditorUi.TEXT_FAINT, false);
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
