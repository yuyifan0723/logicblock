package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * A read only picture of a saved design, which is what {@code /logicblock chip view} opens.
 *
 * The design document asks for the circuit to be shown rather than edited, so this deliberately has
 * no palette, no selection and no delete: it draws nodes, routes their wires around them and allows
 * pan and zoom, and nothing else. Reusing the editor widget set keeps it looking like the same
 * program, and reusing the router keeps the wiring legible on an old design nobody has tidied.
 */
public class CircuitViewScreen extends Screen {
    private static final double MIN_ZOOM = 0.25D;
    private static final double MAX_ZOOM = 2.5D;

    private final String uuid;
    private final CircuitDef circuit;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private double panX;
    private double panY;
    private double zoom = 1.0D;
    private boolean dragging;
    private double lastMouseX;
    private double lastMouseY;

    public CircuitViewScreen(String uuid, String json) {
        super(Component.translatable("container.logicblock.circuit_view"));
        this.uuid = uuid;
        CircuitDef parsed;
        try {
            parsed = CircuitDef.fromJson(json);
        } catch (RuntimeException e) {
            parsed = CircuitDef.blank("unreadable");
        }
        this.circuit = parsed;
    }

    @Override
    protected void init() {
        fitView();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        hits.clear();

        int panelTop = 24;
                graphics.fill(0, 0, width, panelTop, EditorUi.PANEL);
        graphics.drawString(font, title, 8, 8, EditorUi.TEXT, false);
        graphics.drawString(font, Component.translatable("gui.logicblock.circuit_view_title",
                        circuit.name, uuid, circuit.nodes.size(), circuit.wires.size()),
                width - font.width(Component.translatable("gui.logicblock.circuit_view_title",
                        circuit.name, uuid, circuit.nodes.size(), circuit.wires.size())) - 8, 8,
                EditorUi.TEXT_DIM, false);

        for (CircuitDef.Wire wire : circuit.wires) {
            double[] from = pinPosition(wire.from, true);
            double[] to = pinPosition(wire.to, false);
            if (from == null || to == null) {
                continue;
            }
            drawWire(graphics, wire, from, to);
        }
        for (CircuitDef.Node node : circuit.nodes) {
            drawNode(graphics, node);
        }

        String recognised = CircuitSignature.match(circuit);
        graphics.drawString(font, Component.translatable("gui.logicblock.circuit_view_hint",
                        String.format("%.2f", zoom),
                        recognised == null ? "unknown" : recognised),
                8, height - 14, EditorUi.TEXT_FAINT, false);
    }

    private void drawWire(GuiGraphics graphics, CircuitDef.Wire wire, double[] from, double[] to) {
        List<WireRouter.Rect> obstacles = new ArrayList<>();
        for (CircuitDef.Node node : circuit.nodes) {
            obstacles.add(new WireRouter.Rect((int) node.x, (int) node.y,
                    (int) (node.x + 60), (int) (node.y + 40)));
        }
        List<int[]> route = WireRouter.route((int) from[0], (int) from[1], (int) to[0], (int) to[1],
                obstacles);
        List<double[]> path = new ArrayList<>();
        if (route == null || route.isEmpty()) {
            path.add(from);
            path.add(to);
        } else {
            for (int[] point : route) {
                path.add(new double[] {point[0], point[1]});
            }
        }
        int color = CircuitColors.rgb(CircuitColors.indexOf(colorOf(wire)));
        for (int index = 1; index < path.size(); index++) {
            double[] a = path.get(index - 1);
            double[] b = path.get(index);
            graphics.fill((int) Math.min(a[0], b[0]), (int) Math.min(a[1], b[1]),
                    (int) Math.max(a[0], b[0]) + 1, (int) Math.max(a[1], b[1]) + 1, color);
        }
    }

    private String colorOf(CircuitDef.Wire wire) {
        CircuitDef.Node node = circuit.findNode(wire.from.node);
        return node == null ? CircuitColors.HEX[0] : node.color;
    }

    private void drawNode(GuiGraphics graphics, CircuitDef.Node node) {
        int x = (int) (width / 2D + panX + node.x * zoom);
        int y = (int) (height / 2D + panY + node.y * zoom);
        int w = (int) (64 * zoom);
        int h = (int) (40 * zoom);
        graphics.fill(x, y, x + w, y + h, EditorUi.ITEM_BG);
        graphics.renderOutline(x, y, w, h, CircuitColors.rgb(CircuitColors.indexOf(node.color)));
        String label = font.plainSubstrByWidth(node.label, w - 4);
        graphics.drawString(font, label, x + 2, y + 2, EditorUi.TEXT, false);
        graphics.drawString(font, node.type, x + 2, y + h - 11, EditorUi.TEXT_FAINT, false);
    }

    private double[] pinPosition(CircuitDef.End end, boolean output) {
        CircuitDef.Node node = circuit.findNode(end.node);
        if (node == null) {
            return null;
        }
        int x = (int) (width / 2D + panX + node.x * zoom);
        int y = (int) (height / 2D + panY + node.y * zoom);
        int w = (int) (64 * zoom);
        int index = Math.max(0, end.idx);
        int step = Math.max(1, (int) (30 * zoom) / 4);
        int py = y + 10 + (index % 4) * step;
        return new double[] {output ? x + w : x, py};
    }

    private void fitView() {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        for (CircuitDef.Node node : circuit.nodes) {
            minX = Math.min(minX, node.x);
            maxX = Math.max(maxX, node.x);
        }
        if (minX > maxX) {
            return;
        }
        int span = Math.max(120, maxX - minX + 120);
        zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, (width - 40) / (double) span));
        panX = -(minX + (maxX - minX) / 2D) * zoom;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 || button == 1) {
            panX += mouseX - lastMouseX;
            panY += mouseY - lastMouseY;
        }
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        dragging = true;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom * (scrollY > 0 ? 1.1D : 1 / 1.1D)));
        return true;
    }

    /** There is nothing to save, which is the whole point of a read only view. */
    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
