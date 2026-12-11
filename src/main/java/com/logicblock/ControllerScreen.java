package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Controller panel: what is bound, how far away it is, and the buttons to bind or release. The two
 * roles share one screen because they are the same machine pointed in opposite directions.
 */
public class ControllerScreen extends Screen implements MenuAccess<ControllerMenu> {
    /**
     * Opening a panel does not stop the world. Vanilla pauses in single player for its own
     * inventories only when the screen says so, and a circuit editor that freezes the tick would
     * freeze the very signals the player is watching.
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final int WIDTH = 210;
    private static final int HEIGHT = 118;
    /** The input half carries one more row: which source the word comes from. */
    private static final int INPUT_HEIGHT = 192;

    private final ControllerMenu menu;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private int leftPos;
    private int topPos;

    public ControllerScreen(ControllerMenu menu) {
        super(EditorUi.text(menu.role() == ControllerMenu.Role.OUTPUT
                ? "container.logicblock.output_controller" : "container.logicblock.input_controller"));
        this.menu = menu;
    }

    @Override
    public ControllerMenu getMenu() {
        return menu;
    }

    @Override
    protected void init() {
        leftPos = (width - WIDTH) / 2;
        topPos = (height - panelHeight()) / 2;
    }

    private int panelHeight() {
        return menu.role() == ControllerMenu.Role.INPUT ? INPUT_HEIGHT : HEIGHT;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        hits.clear();

        int x = leftPos;
        int y = topPos;
        EditorUi.panel(graphics, x, y, WIDTH, panelHeight());
        graphics.drawString(font, title, x + 8, y + 8, EditorUi.TEXT, false);

        String bound = boundDescription();
        graphics.drawString(font, EditorUi.text("gui.logicblock.controller_status", bound),
                x + 8, y + 26, EditorUi.TEXT_DIM, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.controller_hint"),
                x + 8, y + 40, EditorUi.TEXT_FAINT, false);

        EditorUi.button(graphics, font, hits, x + 8, y + 62, 92, 18,
                EditorUi.text("gui.logicblock.controller_bind").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(ControllerMenu.BIND_NEAREST));
        EditorUi.button(graphics, font, hits, x + 106, y + 62, 92, 18,
                EditorUi.text("gui.logicblock.controller_clear").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(ControllerMenu.CLEAR_BINDING));
        if (menu.role() == ControllerMenu.Role.INPUT) {
            EditorUi.button(graphics, font, hits, x + 8, y + 86, 96, 18,
                    EditorUi.text("gui.logicblock.controller_face", inputFaceName()).getString(),
                    EditorUi.BUTTON, mouseX, mouseY, () -> act(ControllerMenu.CYCLE_INPUT_FACE));
            EditorUi.button(graphics, font, hits, x + 106, y + 86, 96, 18,
                    EditorUi.text("gui.logicblock.controller_capture", captureName()).getString(),
                    EditorUi.BUTTON, mouseX, mouseY, () -> act(ControllerMenu.CYCLE_CAPTURE));
            EditorUi.button(graphics, font, hits, x + 8, y + 110, 194, 18,
                    EditorUi.text("gui.logicblock.controller_source", sourceName()).getString(),
                    EditorUi.BUTTON, mouseX, mouseY, () -> act(ControllerMenu.CYCLE_SOURCE));
            // The binding page: what this controller gathers from, named by block and position, because a
            // controller that quietly reads three racks is indistinguishable from one that reads one.
            graphics.drawString(font, EditorUi.text("gui.logicblock.controller_bindings",
                            bindingNames()).getString(),
                    x + 8, y + 134, EditorUi.TEXT_DIM, false);
            // The output page: the design in hand becomes the transform applied to the gathered word.
            graphics.drawString(font, EditorUi.text("gui.logicblock.machine_program",
                            programLabel()).getString(),
                    x + 8, y + 148, EditorUi.TEXT_FAINT, false);
            EditorUi.button(graphics, font, hits, x + 8, y + 162, 96, 18,
                    EditorUi.text("gui.logicblock.machine_program_install").getString(),
                    EditorUi.BUTTON, mouseX, mouseY, () -> act(ControllerMenu.INSTALL_PROGRAM));
            EditorUi.button(graphics, font, hits, x + 106, y + 162, 96, 18,
                    EditorUi.text("gui.logicblock.machine_program_clear").getString(),
                    EditorUi.BUTTON, mouseX, mouseY, () -> act(ControllerMenu.CLEAR_PROGRAM));
        } else {
            EditorUi.button(graphics, font, hits, x + 8, y + 86, 190, 18,
                    EditorUi.text("gui.logicblock.controller_sources").getString(),
                    EditorUi.BUTTON, mouseX, mouseY, this::openPicker);
        }
    }

    /** Every machine this controller was linked to, as one readable line. */
    private String bindingNames() {
        var level = Minecraft.getInstance().level;
        if (level == null
                || !(level.getBlockEntity(menu.getPos()) instanceof ControllerBlockEntity controller)) {
            return "-";
        }
        var bound = controller.bindings();
        if (bound.isEmpty()) {
            return EditorUi.text("gui.logicblock.controller_unbound").getString();
        }
        StringBuilder line = new StringBuilder();
        for (BlockPos at : bound) {
            if (line.length() > 0) {
                line.append(", ");
            }
            line.append(level.getBlockState(at).getBlock().getName().getString())
                    .append(" ").append(at.getX()).append(",")
                    .append(at.getY()).append(",")
                    .append(at.getZ());
        }
        return line.toString();
    }

    private String programLabel() {
        var level = Minecraft.getInstance().level;
        if (level == null
                || !(level.getBlockEntity(menu.getPos()) instanceof InputControllerBlockEntity input)) {
            return "raw";
        }
        return input.programLabel();
    }

    /** The range picker is a screen of its own: box the bytes there, then hand the choice back. */
    private void openPicker() {
        Minecraft.getInstance().setScreen(new ResourcePickerScreen(menu.getPos(), menu.containerId));
    }

    private String boundDescription() {
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getBlockEntity(menu.getPos()) instanceof ControllerBlockEntity controller)
                || !controller.isBound()) {
            return EditorUi.text("gui.logicblock.controller_unbound").getString();
        }
        return String.format("%d, %d, %d  (%.1f)", controller.bound().getX(), controller.bound().getY(),
                controller.bound().getZ(), Math.sqrt(controller.boundDistance()));
    }

    private String inputFaceName() {
        var level = Minecraft.getInstance().level;
        Direction face = Direction.WEST;
        if (level != null && level.getBlockEntity(menu.getPos()) instanceof InputControllerBlockEntity input) {
            face = input.inputFace();
        }
        return EditorUi.text("gui.logicblock.face." + face.getName()).getString();
    }

    private String captureName() {
        var level = Minecraft.getInstance().level;
        if (level != null && level.getBlockEntity(menu.getPos())
                instanceof InputControllerBlockEntity input) {
            return input.captureLabel();
        }
        return "off";
    }

    private String sourceName() {
        var level = Minecraft.getInstance().level;
        if (level != null && level.getBlockEntity(menu.getPos())
                instanceof InputControllerBlockEntity input) {
            return input.sourceLabel(level);
        }
        return "bus";
    }

    private void act(int action) {
        var gameMode = Minecraft.getInstance().gameMode;
        if (gameMode != null) {
            gameMode.handleInventoryButtonClick(menu.containerId, action);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && EditorUi.click(hits, mouseX, mouseY)) {
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
