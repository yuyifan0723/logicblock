package com.logicblock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public class ChipTableScreen extends Screen implements MenuAccess<ChipTableMenu> {
    /**
     * Opening a panel does not stop the world. Vanilla pauses in single player for its own
     * inventories only when the screen says so, and a circuit editor that freezes the tick would
     * freeze the very signals the player is watching.
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final int PALETTE_W = 96;
    /** How many chip rows the wheel has moved the left list down, since the list no longer fits on screen. */
    private int chipScroll;
    private static final int DEBUG_W = 124;
    private static final int TOOLBAR_H = 26;
    private static final int NODE_W = 64;
    private static final int PIN_SPACING = 8;

    private static final int BG = EditorUi.BG;
    private static final int PANEL = EditorUi.PANEL;
    private static final int LINE = EditorUi.LINE;
    private static final int BUTTON = EditorUi.BUTTON;
    private static final int BUTTON_HOVER = EditorUi.BUTTON_HOVER;
    private static final int TEXT = EditorUi.TEXT;
    private static final int TEXT_DIM = EditorUi.TEXT_DIM;
    private static final int ACCENT = EditorUi.ACCENT;
    private static final int OK = EditorUi.OK;

    private static final String[] GATE_TYPES = {
            "AND", "OR", "NOT", "NAND", "NOR", "XOR", "XNOR"
    };

    private final ChipTableMenu menu;
    private final CircuitDef initialCircuit;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private final List<Pin> pins = new ArrayList<>();
    private final Map<Integer, List<double[]>> wirePaths = new HashMap<>();
    private final Map<CircuitDef.Wire, CachedRoute> routeCache = new HashMap<>();
    private long layoutRevision = 1;

    private CircuitDef circuit;
    private EditBox nameBox;
    private EditBox labelBox;
    private CircuitDef.Node selectedNode;
    private CircuitDef.Wire selectedWire;
    private int selectedWireIndex = -1;
    private Map<Integer, Map<String, int[]>> sim = Map.of();

    private double panX;
    private double panY;
    private double zoom = 1.0;

    private int canvasLeft;
    private int canvasTop;
    private int canvasRight;
    private int canvasBottom;

    private Mode mode = Mode.NONE;
    /** Pins picked for a bus: outputs on one side, inputs on the other, wired in click order. */
    private final List<CircuitDef.End> busFrom = new ArrayList<>();
    private final List<CircuitDef.End> busTo = new ArrayList<>();
    private double dragOffX;
    private double dragOffY;
    private CircuitDef.End wireFrom;
    private double wireX;
    private double wireY;
    private double panStartX;
    private double panStartY;
    private double panStartPanX;
    private double panStartPanY;

    private String status = "";
    private int statusTicks;

    private boolean fileOverlay;
    private List<Path> files = List.of();
    private String pendingChipName;

    public ChipTableScreen(ChipTableMenu menu) {
        this(menu, null);
    }

    /** Development-only entry point used to preview the editor without a block. */
    public ChipTableScreen(ChipTableMenu menu, CircuitDef initialCircuit) {
        super(EditorUi.text("container.logicblock.chip_table"));
        this.menu = menu;
        this.initialCircuit = initialCircuit;
    }

    @Override
    public ChipTableMenu getMenu() {
        return menu;
    }

    private enum Mode {
        NONE, PAN, NODE, WIRE
    }

    @Override
    protected void init() {
        canvasLeft = PALETTE_W;
        canvasTop = TOOLBAR_H;
        canvasRight = width - DEBUG_W;
        canvasBottom = height;

        ItemStack stack = heldStack();
        if (initialCircuit != null) {
            circuit = initialCircuit;
        } else {
            circuit = stack.getItem() instanceof CircuitItem ? CircuitItem.getCircuit(stack) : CircuitDef.blank("Circuit");
        }
        selectedNode = null;
        selectedWire = null;
        selectedWireIndex = -1;
        panX = 30;
        panY = 30;

        nameBox = new EditBox(font, 6, height - 42, PALETTE_W - 12, 16, Component.empty());
        nameBox.setValue(circuit.name);
        nameBox.setMaxLength(48);
        addRenderableWidget(nameBox);

        labelBox = new EditBox(font, 0, 0, DEBUG_W - 16, 16, Component.empty());
        labelBox.setMaxLength(24);
        labelBox.setVisible(false);
        labelBox.setResponder(value -> {
            if (selectedNode != null) {
                selectedNode.label = value.isBlank() ? selectedNode.type : value;
                layoutRevision++;
            }
        });
        addRenderableWidget(labelBox);

        recompute();
        if (!circuit.nodes.isEmpty()) {
            fitView();
        }
    }

    private ItemStack heldStack() {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return ItemStack.EMPTY;
        }
        int slot = menu.getSlot();
        if (slot < 0 || slot >= player.getInventory().getContainerSize()) {
            return ItemStack.EMPTY;
        }
        return player.getInventory().getItem(slot);
    }

    private void recompute() {
        layoutRevision++;
        for (CircuitDef.Node node : circuit.nodes) {
            node.debugValues();
        }
        // INPUT nodes use the debug toggles as their sources.
        Map<Integer, int[]> inputs = new HashMap<>();
        for (CircuitDef.Node node : circuit.nodes) {
            if ("INPUT".equals(node.type)) {
                inputs.put(node.id, CircuitSimulator.pad(node.debugValues(), node.bits));
            }
        }
        sim = CircuitSimulator.evaluate(circuit, inputs);
    }

    private int[] sourceValue(CircuitDef.End end) {
        Map<String, int[]> ports = sim.get(end.node);
        if (ports == null) {
            return null;
        }
        return ports.get(end.port);
    }

    private int bitAt(CircuitDef.End end) {
        int[] arr = sourceValue(end);
        if (arr == null || end.idx < 0 || end.idx >= arr.length) {
            return 0;
        }
        return arr[end.idx] != 0 ? 1 : 0;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        hits.clear();
        pins.clear();

        graphics.fill(0, 0, PALETTE_W, height, PANEL);
        graphics.fill(canvasRight, 0, width, height, PANEL);
        graphics.fill(PALETTE_W, 0, canvasRight, TOOLBAR_H, 0xF0142032);
        graphics.fill(PALETTE_W, TOOLBAR_H - 1, canvasRight, TOOLBAR_H, LINE);

        graphics.enableScissor(canvasLeft, canvasTop, canvasRight, canvasBottom);
        drawCanvas(graphics);
        graphics.disableScissor();
        drawToolbar(graphics, mouseX, mouseY);
        drawPalette(graphics, mouseX, mouseY);
        drawDebug(graphics, mouseX, mouseY);

        graphics.drawString(font, EditorUi.text("gui.logicblock.editor_hint"),
                PALETTE_W + 6, height - 12, 0xFF516A8A, false);

        if (statusTicks > 0 && !status.isEmpty()) {
            int tw = font.width(status);
            int sx = (canvasLeft + canvasRight) / 2 - tw / 2;
            graphics.fill(sx - 4, canvasBottom - 34, sx + tw + 4, canvasBottom - 20, 0xE0202A38);
            graphics.drawString(font, status, sx, canvasBottom - 30, 0xFFFFD166, false);
        }

        if (fileOverlay) {
            drawFileOverlay(graphics, mouseX, mouseY);
        } else {
            for (var renderable : renderables) {
                renderable.render(graphics, mouseX, mouseY, partialTick);
            }
        }
    }

    private void drawCanvas(GuiGraphics graphics) {
        graphics.fill(canvasLeft, canvasTop, canvasRight, canvasBottom, BG);

        int step = (int) Math.max(10, 32 * zoom);
        for (int x = canvasLeft + (int) (panX % step); x < canvasRight; x += step) {
            graphics.fill(x, canvasTop, x + 1, canvasBottom, 0xFF101B2C);
        }
        for (int y = canvasTop + (int) (panY % step); y < canvasBottom; y += step) {
            graphics.fill(canvasLeft, y, canvasRight, y + 1, 0xFF101B2C);
        }

        wirePaths.clear();
        for (int i = 0; i < circuit.wires.size(); i++) {
            CircuitDef.Wire wire = circuit.wires.get(i);
            if (wire == null || wire.from == null || wire.to == null) {
                continue;
            }
            double[] from = pinPosition(wire.from);
            double[] to = pinPosition(wire.to);
            if (from == null || to == null) {
                continue;
            }
            int color = i == selectedWireIndex ? 0xFFF59E0B : (bitAt(wire.from) != 0 ? OK : 0xFF40536E);
            List<double[]> path = routedPath(wire, from, to);
            wirePaths.put(i, path);
            strokePath(graphics, path, color, false);
        }
        if (mode == Mode.WIRE && wireFrom != null) {
            double[] from = pinPosition(wireFrom);
            if (from != null) {
                strokePath(graphics, livePath(from, wireX, wireY), 0xFFF59E0B, true);
            }
        }

        for (CircuitDef.Node node : circuit.nodes) {
            drawNode(graphics, node);
        }

        for (CircuitDef.End end : busFrom) {
            markPin(graphics, end, 0xFFFFB020);
        }
        for (CircuitDef.End end : busTo) {
            markPin(graphics, end, 0xFF34D399);
        }
        if (!busFrom.isEmpty() || !busTo.isEmpty()) {
            graphics.drawString(font, EditorUi.text("gui.logicblock.status.bus_pending",
                            busFrom.size(), busTo.size()).getString(),
                    canvasLeft + 6, canvasBottom - 14, EditorUi.WARN, false);
        } else {
            graphics.drawString(font, EditorUi.text("gui.logicblock.bus_hint").getString(),
                    canvasLeft + 6, canvasBottom - 25, EditorUi.TEXT_FAINT, false);
        }
    }

    private void markPin(GuiGraphics graphics, CircuitDef.End end, int color) {
        double[] at = pinPosition(end);
        if (at != null) {
            graphics.fill((int) at[0] - 4, (int) at[1] - 4, (int) at[0] + 4, (int) at[1] + 4, color);
        }
    }

    /** Screen polyline for a stored wire, cached in circuit space until the layout changes. */
    private List<double[]> routedPath(CircuitDef.Wire wire, double[] start, double[] end) {
        CachedRoute cached = routeCache.get(wire);
        if (cached != null && cached.revision() == layoutRevision) {
            return toScreen(cached.points());
        }
        List<WireRouter.Rect> obstacles = obstaclesExcept(wire.from.node, wire.to.node);
        List<int[]> points = WireRouter.route(
                (int) Math.round(toCircuitX(start[0])), (int) Math.round(toCircuitY(start[1])),
                (int) Math.round(toCircuitX(end[0])), (int) Math.round(toCircuitY(end[1])), obstacles);
        if (points == null) {
            points = fallbackPoints((int) toCircuitX(start[0]), (int) toCircuitY(start[1]),
                    (int) toCircuitX(end[0]), (int) toCircuitY(end[1]));
        }
        routeCache.put(wire, new CachedRoute(layoutRevision, points));
        return toScreen(points);
    }

    /** Live routing while a wire is being dragged; not cached because the cursor moves. */
    private List<double[]> livePath(double[] start, double endX, double endY) {
        List<WireRouter.Rect> obstacles = obstaclesExcept(wireFrom == null ? -1 : wireFrom.node, -1);
        List<int[]> points = WireRouter.route(
                (int) Math.round(toCircuitX(start[0])), (int) Math.round(toCircuitY(start[1])),
                (int) Math.round(toCircuitX(endX)), (int) Math.round(toCircuitY(endY)), obstacles);
        if (points == null) {
            points = fallbackPoints((int) toCircuitX(start[0]), (int) toCircuitY(start[1]),
                    (int) toCircuitX(endX), (int) toCircuitY(endY));
        }
        return toScreen(points);
    }

    private List<WireRouter.Rect> obstaclesExcept(int keepNodeA, int keepNodeB) {
        List<WireRouter.Rect> obstacles = new ArrayList<>();
        for (CircuitDef.Node node : circuit.nodes) {
            if (node.id == keepNodeA || node.id == keepNodeB) {
                continue;
            }
            obstacles.add(new WireRouter.Rect(node.x - 2, node.y - 2,
                    node.x + nodeWidth(node) + 2, node.y + layout(node).height() + 2));
        }
        return obstacles;
    }

    private static List<int[]> fallbackPoints(int x1, int y1, int x2, int y2) {
        List<int[]> points = new ArrayList<>();
        int mid = (x1 + x2) / 2;
        points.add(new int[] {x1, y1});
        points.add(new int[] {mid, y1});
        points.add(new int[] {mid, y2});
        points.add(new int[] {x2, y2});
        return WireRouter.simplify(points);
    }

    private List<double[]> toScreen(List<int[]> points) {
        List<double[]> result = new ArrayList<>(points.size());
        for (int[] point : points) {
            result.add(new double[] {canvasLeft + panX + point[0] * zoom, canvasTop + panY + point[1] * zoom});
        }
        return result;
    }

    private void strokePath(GuiGraphics graphics, List<double[]> path, int color, boolean dashed) {
        for (int i = 1; i < path.size(); i++) {
            double[] a = path.get(i - 1);
            double[] b = path.get(i);
            if (dashed) {
                dashedLine(graphics, (int) a[0], (int) a[1], (int) b[0], (int) b[1], color);
            } else {
                graphics.fill(Math.min((int) a[0], (int) b[0]), Math.min((int) a[1], (int) b[1]),
                        Math.max((int) a[0], (int) b[0]) + 1, Math.max((int) a[1], (int) b[1]) + 2, color);
            }
        }
    }

    private record CachedRoute(long revision, List<int[]> points) {
    }



    private void dashedLine(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
        int dx = Integer.signum(x2 - x1);
        int dy = Integer.signum(y2 - y1);
        int x = x1;
        int y = y1;
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        for (int i = 0; i < steps; i++) {
            if ((i / 3) % 2 == 0) {
                graphics.fill(x, y, x + 2, y + 2, color);
            }
            x += dx;
            y += dy;
        }
    }

    private void drawNode(GuiGraphics graphics, CircuitDef.Node node) {
        double sx = canvasLeft + panX + node.x * zoom;
        double sy = canvasTop + panY + node.y * zoom;
        Layout layout = layout(node);
        int nodeWidth = nodeWidth(node);

        graphics.pose().pushPose();
        graphics.pose().translate((float) sx, (float) sy, 0);
        graphics.pose().scale((float) zoom, (float) zoom, 1);

        int colorIndex = CircuitColors.indexOf(node.color);
        int fill = 0xFF000000 | CircuitColors.scaleRgb(colorIndex, 0.55f);
        graphics.fill(0, 0, nodeWidth, layout.height(), fill);
        int border = node == selectedNode ? 0xFFFBBF24 : 0x66FFFFFF;
        graphics.fill(0, 0, nodeWidth, 1, border);
        graphics.fill(0, layout.height() - 1, nodeWidth, layout.height(), border);
        graphics.fill(0, 0, 1, layout.height(), border);
        graphics.fill(nodeWidth - 1, 0, nodeWidth, layout.height(), border);

        String clipped = font.plainSubstrByWidth(node.label, nodeWidth - 8);
        graphics.drawString(font, clipped, (nodeWidth - font.width(clipped)) / 2,
                (layout.height() - 8) / 2, TEXT, false);

        CircuitDef.Ports ports = CircuitDef.ports(node);
        boolean ioNode = "INPUT".equals(node.type) || "OUTPUT".equals(node.type);
        for (Pin pin : pinList(node, sx, sy, layout)) {
            float localX = (float) ((pin.x - sx) / zoom);
            float localY = (float) ((pin.y - sy) / zoom);
            graphics.fill((int) localX - 2, (int) localY - 2, (int) localX + 2, (int) localY + 2,
                    "in".equals(pin.dir) ? 0xFF60A5FA : 0xFF34D399);

            int portBits = Math.max(1, ports.bits().getOrDefault(pin.port, 1));
            String text;
            if (portBits == 1) {
                text = ioNode ? "" : pin.port;
            } else if (pin.idx == portBits - 1) {
                text = (ioNode ? node.label : pin.port) + " " + pin.idx;
            } else {
                text = String.valueOf(pin.idx);
            }
            if (!text.isEmpty()) {
                String label = font.plainSubstrByWidth(text, nodeWidth / 2 - 6);
                if ("in".equals(pin.dir)) {
                    graphics.drawString(font, label, (int) localX + 5, (int) localY - 3, 0xB0DCE6F2, false);
                } else {
                    graphics.drawString(font, label, (int) localX - 5 - font.width(label), (int) localY - 3, 0xB0DCE6F2, false);
                }
            }
            pins.add(pin);
        }

        graphics.pose().popPose();
    }

    /** Chips need a wider body so the name and the port labels do not collide. */
    private int nodeWidth(CircuitDef.Node node) {
        CircuitDef.Ports ports = CircuitDef.ports(node);
        int left = 0;
        int right = 0;
        for (String port : ports.ins()) {
            left = Math.max(left, font.width(port));
        }
        for (String port : ports.outs()) {
            right = Math.max(right, font.width(port));
        }
        return Math.max(NODE_W, left + right + font.width(node.label) + 30);
    }

    private record Layout(int height, int insTotal, int outsTotal) {
    }

    private record Pin(int nodeId, String port, int idx, String dir, double x, double y) {
    }

    private Layout layout(CircuitDef.Node node) {
        CircuitDef.Ports ports = CircuitDef.ports(node);
        int ins = 0;
        int outs = 0;
        for (String port : ports.ins()) {
            ins += Math.max(1, ports.bits().getOrDefault(port, 1));
        }
        for (String port : ports.outs()) {
            outs += Math.max(1, ports.bits().getOrDefault(port, 1));
        }
        int height = Math.max(26, Math.max(ins, outs) * PIN_SPACING + 10);
        return new Layout(height, ins, outs);
    }

    private List<Pin> pinList(CircuitDef.Node node, double sx, double sy, Layout layout) {
        List<Pin> result = new ArrayList<>();
        CircuitDef.Ports ports = CircuitDef.ports(node);
        double w = nodeWidth(node) * zoom;
        double h = layout.height() * zoom;

        double y = sy + (h - layout.insTotal() * PIN_SPACING * zoom) / 2 + PIN_SPACING * zoom / 2;
        for (String port : ports.ins()) {
            int bits = Math.max(1, ports.bits().getOrDefault(port, 1));
            // Highest bit on top so the canvas reads like the debug panel (left/top = MSB).
            for (int i = bits - 1; i >= 0; i--) {
                result.add(new Pin(node.id, port, i, "in", sx, y));
                y += PIN_SPACING * zoom;
            }
        }
        y = sy + (h - layout.outsTotal() * PIN_SPACING * zoom) / 2 + PIN_SPACING * zoom / 2;
        for (String port : ports.outs()) {
            int bits = Math.max(1, ports.bits().getOrDefault(port, 1));
            for (int i = bits - 1; i >= 0; i--) {
                result.add(new Pin(node.id, port, i, "out", sx + w, y));
                y += PIN_SPACING * zoom;
            }
        }
        return result;
    }

    private double[] pinPosition(CircuitDef.End end) {
        CircuitDef.Node node = circuit.findNode(end.node);
        if (node == null) {
            return null;
        }
        double sx = canvasLeft + panX + node.x * zoom;
        double sy = canvasTop + panY + node.y * zoom;
        for (Pin pin : pinList(node, sx, sy, layout(node))) {
            if (pin.port.equals(end.port) && pin.idx == end.idx) {
                return new double[] {pin.x, pin.y};
            }
        }
        return null;
    }

    private void drawToolbar(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = canvasLeft + 4;
        int y = 4;
        x = button(graphics, x, y, 34, 16, "+", mouseX, mouseY, () -> setZoom(zoom * 1.15));
        x = button(graphics, x + 3, y, 34, 16, "-", mouseX, mouseY, () -> setZoom(zoom / 1.15));
        x = button(graphics, x + 3, y, 30, 16, "Fit", mouseX, mouseY, this::fitView);
        x = button(graphics, x + 3, y, 34, 16, EditorUi.text("gui.logicblock.save").getString(), mouseX, mouseY, this::saveToItem);
        x = button(graphics, x + 3, y, 34, 16, EditorUi.text("gui.logicblock.package").getString(), mouseX, mouseY, this::packageChip);
        x = button(graphics, x + 3, y, 34, 16, EditorUi.text("gui.logicblock.files").getString(), mouseX, mouseY, this::refreshFiles);
        x = button(graphics, x + 3, y, 34, 16, EditorUi.text("gui.logicblock.clear").getString(), mouseX, mouseY, this::clearCircuit);
        button(graphics, x + 3, y, 16, 16, "x", mouseX, mouseY, this::onClose);
    }

    private int button(GuiGraphics graphics, int x, int y, int w, int h, String label, int mouseX, int mouseY, Runnable action) {
        return EditorUi.button(graphics, font, hits, x, y, w, h, label, EditorUi.BUTTON, mouseX, mouseY, action);
    }

    private void drawPalette(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = 4;
        int y = 8;
        graphics.drawString(font, EditorUi.text("gui.logicblock.palette"), x, y, TEXT, false);
        y += 14;

        int col = 0;
        for (String type : GATE_TYPES) {
            int bx = x + col * 45;
            button(graphics, bx, y, 42, 14, shortGateName(type), mouseX, mouseY, () -> addNode(type));
            col++;
            if (col == 2) {
                col = 0;
                y += 17;
            }
        }
        if (col != 0) {
            y += 17;
        }

        graphics.drawString(font, EditorUi.text("gui.logicblock.io"), x, y, TEXT_DIM, false);
        y += 12;
        int bx = button(graphics, x, y, 42, 14, "IN", mouseX, mouseY, () -> addNode("INPUT"));
        button(graphics, bx + 3, y, 42, 14, "OUT", mouseX, mouseY, () -> addNode("OUTPUT"));
        y += 20;

        graphics.drawString(font, EditorUi.text("gui.logicblock.chips"), x, y, TEXT_DIM, false);
        y += 12;
        // Presets plus whatever circuits the player is carrying, which is more than the panel holds once a
        // project grows, so the list is clipped to the space above the name field and the wheel moves it.
        java.util.List<CircuitDef> choices = chipChoices();
        int listTop = y;
        int rows = Math.max(1, (height - 62 - listTop) / 17);
        chipScroll = Math.max(0, Math.min(chipScroll, Math.max(0, choices.size() - rows)));
        int drawn = 0;
        for (int index = chipScroll; index < choices.size() && drawn < rows; index++, drawn++) {
            CircuitDef chip = choices.get(index);
            button(graphics, x, listTop + drawn * 17, 88, 14, chip.name, mouseX, mouseY, () -> addChipNode(chip));
        }
        if (choices.size() > rows) {
            graphics.drawString(font, (chipScroll + 1) + "-" + Math.min(choices.size(), chipScroll + rows)
                    + " / " + choices.size(), x + 52, height - 60, EditorUi.TEXT_FAINT, false);
        }

        graphics.drawString(font, EditorUi.text("gui.logicblock.circuit_name"), x, height - 58, TEXT_DIM, false);
        String held = heldStack().getItem() instanceof CircuitItem
                ? EditorUi.text("gui.logicblock.held_yes").getString()
                : EditorUi.text("gui.logicblock.held_no").getString();
        graphics.drawString(font, held, x, height - 22, 0xFF6B7F9C, false);
    }

    /** The chips the list offers: the built in presets, then the circuits in the player's inventory. */
    private java.util.List<CircuitDef> chipChoices() {
        java.util.List<CircuitDef> choices = new java.util.ArrayList<>(CircuitPresets.all().values());
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inventoryCircuit(i);
            if (stack != null) {
                choices.add(CircuitItem.getCircuit(stack));
            }
        }
        return choices;
    }

    private ItemStack inventoryCircuit(int skip) {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return null;
        }
        int seen = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.getItem() instanceof CircuitItem && i != menu.getSlot()) {
                if (seen == skip) {
                    return stack;
                }
                seen++;
            }
        }
        return null;
    }

    private void drawDebug(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = width - DEBUG_W + 6;
        int y = 8;
        graphics.drawString(font, EditorUi.text("gui.logicblock.debug"), x, y, TEXT, false);
        y += 14;

        graphics.drawString(font, EditorUi.text("gui.logicblock.legend"), x, y, TEXT_DIM, false);
        y += 12;

        for (CircuitDef.Node node : circuit.nodes) {
            if (!"INPUT".equals(node.type)) {
                continue;
            }
            int[] values = node.debugValues();
            int bits = values.length;
            graphics.fill(x, y, width - 4, y + 30, 0xFF17202F);
            graphics.drawString(font, bits > 1 ? node.label + " " + (bits - 1) + "→0" : node.label,
                    x + 3, y + 4, TEXT, false);
            for (int col = 0; col < bits; col++) {
                final int bit = bits - 1 - col;
                int bx = x + 3 + col * 18;
                int on = values[bit];
                boolean hovered = mouseX >= bx && mouseX < bx + 15 && mouseY >= y + 14 && mouseY < y + 28;
                graphics.fill(bx, y + 14, bx + 15, y + 28, on != 0 ? 0xFF14532D : (hovered ? BUTTON_HOVER : BUTTON));
                graphics.drawString(font, String.valueOf(on), bx + 5, y + 18, on != 0 ? 0xFF86EFAC : TEXT_DIM, false);
                hits.add(new EditorUi.Hit(bx, y + 14, 15, 14, () -> {
                    values[bit] = values[bit] != 0 ? 0 : 1;
                    recompute();
                }));
            }
            graphics.drawString(font, "= " + CircuitSimulator.bitsToValue(values),
                    x + 6 + bits * 18, y + 18, TEXT_DIM, false);
            y += 33;
        }

        y += 4;
        for (CircuitDef.Node node : circuit.nodes) {
            if (!"OUTPUT".equals(node.type)) {
                continue;
            }
            int bits = Math.max(1, node.bits);
            int[] arr = sim.getOrDefault(node.id, Map.of()).getOrDefault("a", new int[bits]);
            StringBuilder binary = new StringBuilder();
            for (int i = arr.length - 1; i >= 0; i--) {
                binary.append(arr[i] != 0 ? '1' : '0');
            }
            int value = CircuitSimulator.bitsToValue(arr);
            int strength = CircuitSimulator.valueToRaw(value, bits);
            graphics.drawString(font, (bits > 1 ? node.label + " " + (bits - 1) + "→0 " : node.label + ": ")
                    + binary + " =" + value + " →" + strength, x, y, 0xFF7DD3FC, false);
            y += 11;
        }

        // A design with a dozen inputs pushes the panel past the bottom of the screen, and the identity is the
        // one line a player always needs, so it is pinned to the last visible row instead of wherever y landed.
        int identityY = Math.min(y, height - 12);
        graphics.drawString(font, EditorUi.text("gui.logicblock.design_identity",
                circuit.identity()), x, identityY, EditorUi.TEXT_FAINT, false);
        y = identityY + 11;
        String recognised = CircuitSignature.match(circuit);
        if (recognised != null) {
            graphics.drawString(font, EditorUi.text("gui.logicblock.recognised", recognised),
                    x, y, EditorUi.OK, false);
            y += 11;
        }

        y += 6;
        if (selectedNode != null) {
            graphics.drawString(font, EditorUi.text("gui.logicblock.selected", selectedNode.type),
                    x, y, TEXT_DIM, false);
            y += 11;
            y += 12;
            labelBox.setX(x);
            labelBox.setY(y);
            labelBox.setVisible(true);
            if (!labelBox.getValue().equals(selectedNode.label) && !labelBox.isFocused()) {
                labelBox.setValue(selectedNode.label);
            }
            y += 20;

            // Color swatches
            for (int i = 0; i < CircuitColors.HEX.length; i++) {
                int swx = x + i * 19;
                int color = 0xFF000000 | CircuitColors.rgb(i);
                graphics.fill(swx, y, swx + 15, y + 15, color);
                if (selectedNode.color.equalsIgnoreCase(CircuitColors.HEX[i])) {
                    graphics.fill(swx, y, swx + 15, y + 1, 0xFFFFFFFF);
                    graphics.fill(swx, y + 14, swx + 15, y + 15, 0xFFFFFFFF);
                }
                int index = i;
                hits.add(new EditorUi.Hit(swx, y, 15, 15, () -> {
                    selectedNode.color = CircuitColors.HEX[index];
                    recompute();
                }));
            }
            y += 20;

            if ("INPUT".equals(selectedNode.type) || "OUTPUT".equals(selectedNode.type)) {
                int next = selectedNode.bits == 1 ? 2 : selectedNode.bits == 2 ? 4 : 1;
                button(graphics, x, y, 48, 14, "bits: " + selectedNode.bits, mouseX, mouseY, () -> {
                    selectedNode.bits = next;
                    selectedNode.debugValues = null;
                    circuit.removeWiresBeyondBits(selectedNode.id);
                    recompute();
                });
                y += 18;
            } else if (!"CHIP".equals(selectedNode.type)) {
                CircuitDef.Node node = selectedNode;
                button(graphics, x, y, 66, 14, EditorUi.text("gui.logicblock.cycle_type").getString(),
                        mouseX, mouseY, () -> {
                            node.type = nextGateType(node.type);
                            node.label = node.type;
                            recompute();
                        });
                y += 18;
            }
        } else {
            labelBox.setVisible(false);
        }
    }

    private static String nextGateType(String type) {
        for (int i = 0; i < GATE_TYPES.length; i++) {
            if (GATE_TYPES[i].equals(type)) {
                return GATE_TYPES[(i + 1) % GATE_TYPES.length];
            }
        }
        return GATE_TYPES[0];
    }

    private static String shortGateName(String type) {
        return type;
    }

    private void drawFileOverlay(GuiGraphics graphics, int mouseX, int mouseY) {
        hits.clear();
        graphics.fill(0, 0, width, height, 0xB0000000);
        int x = canvasLeft + 20;
        int y = 30;
        int w = canvasRight - canvasLeft - 40;
        graphics.fill(x - 6, y - 6, x + w + 6, height - 30, 0xF0182233);
        graphics.drawString(font, EditorUi.text("gui.logicblock.files_title"), x, y, TEXT, false);
        y += 16;
        int saveW = 60;
        button(graphics, x, y, saveW, 16, EditorUi.text("gui.logicblock.save_file").getString(), mouseX, mouseY, this::saveFile);
        button(graphics, x + saveW + 4, y, 60, 16, EditorUi.text("gui.logicblock.close").getString(), mouseX, mouseY, () -> fileOverlay = false);
        y += 22;
        for (Path file : files) {
            String fileName = file.getFileName().toString();
            button(graphics, x, y, w, 14, fileName, mouseX, mouseY, () -> loadFile(file));
            y += 17;
        }
        if (files.isEmpty()) {
            graphics.drawString(font, EditorUi.text("gui.logicblock.no_files"), x, y, TEXT_DIM, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (fileOverlay) {
            if (button == 0) {
                for (EditorUi.Hit hit : List.copyOf(hits)) {
                    if (hit.contains(mouseX, mouseY)) {
                        hit.action().run();
                        return true;
                    }
                }
            }
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        // Clicking anywhere outside a text field releases the keyboard, so Delete works
        // on nodes again after typing a name.
        setFocused(null);
        if (button == 0) {
            for (EditorUi.Hit hit : List.copyOf(hits)) {
                if (hit.contains(mouseX, mouseY)) {
                    hit.action().run();
                    return true;
                }
            }
        }
        if (fileOverlay || mouseX < canvasLeft || mouseX >= canvasRight || mouseY < canvasTop) {
            return false;
        }
        if (button == 1) {
            return busPick(mouseX, mouseY);
        }

        Pin pin = pinAt(mouseX, mouseY);
        if (pin != null) {
            mode = Mode.WIRE;
            wireFrom = CircuitDef.End.of(pin.nodeId, pin.port, pin.idx);
            wireX = mouseX;
            wireY = mouseY;
            return true;
        }

        CircuitDef.Node node = nodeAt(mouseX, mouseY);
        if (node != null) {
            selectedNode = node;
            selectedWire = null;
            selectedWireIndex = -1;
            mode = Mode.NODE;
            dragOffX = toCircuitX(mouseX) - node.x;
            dragOffY = toCircuitY(mouseY) - node.y;
            return true;
        }

        int wireIndex = wireAt(mouseX, mouseY);
        if (wireIndex >= 0) {
            selectedWireIndex = wireIndex;
            selectedWire = circuit.wires.get(wireIndex);
            selectedNode = null;
            labelBox.setVisible(false);
            return true;
        }

        selectedNode = null;
        selectedWire = null;
        selectedWireIndex = -1;
        labelBox.setVisible(false);
        mode = Mode.PAN;
        panStartX = mouseX;
        panStartY = mouseY;
        panStartPanX = panX;
        panStartPanY = panY;
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        switch (mode) {
            case PAN -> {
                panX = panStartPanX + (mouseX - panStartX);
                panY = panStartPanY + (mouseY - panStartY);
            }
            case NODE -> {
                if (selectedNode != null) {
                    selectedNode.x = (int) Math.round(toCircuitX(mouseX) - dragOffX);
                    selectedNode.y = (int) Math.round(toCircuitY(mouseY) - dragOffY);
                    layoutRevision++;
                }
            }
            case WIRE -> {
                wireX = mouseX;
                wireY = mouseY;
            }
            default -> {
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (mode == Mode.WIRE && wireFrom != null) {
            Pin pin = pinAt(mouseX, mouseY);
            if (pin != null && pin.nodeId != wireFrom.node) {
                String dir = pin.dir;
                boolean fromOut = pinIsOutput(wireFrom);
                if (fromOut && "in".equals(dir)) {
                    CircuitDef.End to = CircuitDef.End.of(pin.nodeId, pin.port, pin.idx);
                    circuit.connect(wireFrom, to);
                    recompute();
                } else if (!fromOut && "out".equals(dir)) {
                    CircuitDef.End to = CircuitDef.End.of(pin.nodeId, pin.port, pin.idx);
                    circuit.connect(to, wireFrom);
                    recompute();
                }
            }
        }
        mode = Mode.NONE;
        wireFrom = null;
        return true;
    }

    private boolean pinIsOutput(CircuitDef.End end) {
        CircuitDef.Node node = circuit.findNode(end.node);
        return node != null && CircuitDef.ports(node).outs().contains(end.port);
    }

    /**
     * Right click builds a bus. Pins picked first form one side; the opposite direction on another
     * component forms the other, and every pair is routed as soon as the counts match. Clicking a
     * component body instead of a pin pairs the whole waiting bus with that side in bit order, so
     * an eight bit bundle is two clicks rather than sixteen.
     */
    private boolean busPick(double mouseX, double mouseY) {
        Pin pin = pinAt(mouseX, mouseY);
        if (pin != null) {
            CircuitDef.End end = CircuitDef.End.of(pin.nodeId, pin.port, pin.idx);
            if (busFrom.isEmpty()) {
                busFrom.add(end);
                say(EditorUi.text("gui.logicblock.status.bus_start", 1).getString());
            } else if (pinDir(busFrom.get(0)).equals(pinDir(end)) && sameComponent(end, busFrom.get(0))) {
                busFrom.add(end);
                say(EditorUi.text("gui.logicblock.status.bus_start", busFrom.size()).getString());
            } else {
                busTo.add(end);
                commitBus();
            }
            return true;
        }
        CircuitDef.Node node = nodeAt(mouseX, mouseY);
        if (node != null && !busFrom.isEmpty()) {
            String wanted = pinDir(busFrom.get(0)).equals("out") ? "in" : "out";
            for (Pin candidate : pins) {
                if (candidate.nodeId == node.id && candidate.dir.equals(wanted) && busTo.size() < busFrom.size()) {
                    busTo.add(CircuitDef.End.of(candidate.nodeId, candidate.port, candidate.idx));
                }
            }
            commitBus();
            return true;
        }
        clearBus();
        return true;
    }

    private String pinDir(CircuitDef.End end) {
        return pinIsOutput(end) ? "out" : "in";
    }

    private boolean sameComponent(CircuitDef.End a, CircuitDef.End b) {
        return a.node == b.node;
    }

    private void commitBus() {
        if (busFrom.isEmpty() || busFrom.size() != busTo.size()) {
            if (!busFrom.isEmpty()) {
                say(EditorUi.text("gui.logicblock.status.bus_pending",
                        busFrom.size(), busTo.size()).getString());
            }
            return;
        }
        int wired = circuit.connectBus(busFrom, busTo);
        clearBus();
        recompute();
        say(EditorUi.text("gui.logicblock.status.bus_wired", wired).getString());
    }

    private void clearBus() {
        busFrom.clear();
        busTo.clear();
    }

    private void say(String message) {
        status = message;
        statusTicks = 100;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX < canvasLeft && !fileOverlay) {
            chipScroll += scrollY > 0 ? -1 : 1;
            return true;
        }
        if (mouseX >= canvasLeft && mouseX < canvasRight) {
            setZoom(zoom * (scrollY > 0 ? 1.1 : 1 / 1.1));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void setZoom(double value) {
        zoom = Math.max(0.3, Math.min(2.2, value));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && getFocused() instanceof EditBox) {
            // Enter commits the text and gives the keyboard back to the editor.
            setFocused(null);
            return true;
        }
        if (super.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DELETE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (getFocused() != null) {
                return false;
            }
            if (!busFrom.isEmpty() || !busTo.isEmpty()) {
                clearBus();
                say(EditorUi.text("gui.logicblock.status.bus_cleared").getString());
                return true;
            }
            if (selectedNode != null) {
                circuit.removeNode(selectedNode.id);
                selectedNode = null;
                labelBox.setVisible(false);
                recompute();
                return true;
            }
            if (selectedWireIndex >= 0 && selectedWireIndex < circuit.wires.size()) {
                circuit.wires.remove(selectedWireIndex);
                selectedWireIndex = -1;
                recompute();
                return true;
            }
        }
        return false;
    }

    @Override
    public void onClose() {
        saveToItem();
        super.onClose();
    }

    private void saveToItem() {
        circuit.name = nameBox.getValue().isBlank() ? "Circuit" : nameBox.getValue();
        ItemStack stack = heldStack();
        if (stack.getItem() instanceof CircuitItem) {
            CircuitItem.set(stack, circuit, CircuitItem.getFaces(stack));
            PacketDistributor.sendToServer(new ModNetwork.SaveCircuitPayload(menu.getSlot(), circuit.toJson()));
            status("saved");
        } else {
            status("no_circuit_item");
        }
    }

    private void packageChip() {
        circuit.name = nameBox.getValue().isBlank() ? "Chip" : nameBox.getValue();
        PacketDistributor.sendToServer(new ModNetwork.GiveCircuitPayload(circuit.toJson()));
        status("packaged");
    }

    private void status(String key) {
        status = EditorUi.text("gui.logicblock.status." + key).getString();
        statusTicks = 100;
    }

    private void addNode(String type) {
        CircuitDef.Node node;
        switch (type) {
            case "INPUT" -> {
                node = circuit.addNode("INPUT", uniqueLabel("IN"), (int) centerX(), (int) centerY(), 3, 1);
            }
            case "OUTPUT" -> {
                node = circuit.addNode("OUTPUT", uniqueLabel("OUT"), (int) centerX(), (int) centerY(), 2, 1);
            }
            default -> {
                node = circuit.addNode(type, type, (int) centerX(), (int) centerY(), 5, 1);
            }
        }
        selectedNode = node;
        selectedWire = null;
        selectedWireIndex = -1;
        recompute();
    }

    private void addChipNode(CircuitDef chip) {
        CircuitDef.Node node = circuit.addNode("CHIP", chip.name, (int) centerX(), (int) centerY(), 2, 1);
        node.chip = chip.copy();
        selectedNode = node;
        recompute();
    }

    private String uniqueLabel(String base) {
        int i = 1;
        outer:
        while (true) {
            String candidate = base + i;
            for (CircuitDef.Node node : circuit.nodes) {
                if (candidate.equals(node.label)) {
                    i++;
                    continue outer;
                }
            }
            return candidate;
        }
    }

    private double centerX() {
        return (canvasRight - canvasLeft) / 2.0 / zoom - panX / zoom;
    }

    private double centerY() {
        return (canvasBottom - canvasTop) / 2.0 / zoom - panY / zoom;
    }

    private void clearCircuit() {
        String name = nameBox.getValue();
        circuit = CircuitDef.blank(name.isBlank() ? "Circuit" : name);
        selectedNode = null;
        selectedWire = null;
        selectedWireIndex = -1;
        clearBus();
        recompute();
    }

    private void fitView() {
        if (circuit.nodes.isEmpty()) {
            panX = 30;
            panY = 30;
            zoom = 1;
            return;
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (CircuitDef.Node node : circuit.nodes) {
            Layout layout = layout(node);
            minX = Math.min(minX, node.x);
            minY = Math.min(minY, node.y);
            maxX = Math.max(maxX, node.x + nodeWidth(node));
            maxY = Math.max(maxY, node.y + layout.height());
        }
        double cw = canvasRight - canvasLeft;
        double ch = canvasBottom - canvasTop;
        zoom = Math.max(0.3, Math.min(1.6, Math.min(cw / (maxX - minX + 80.0), ch / (maxY - minY + 80.0))));
        panX = cw / 2 - (minX + maxX) / 2.0 * zoom;
        panY = ch / 2 - (minY + maxY) / 2.0 * zoom;
    }

    private double toCircuitX(double screenX) {
        return (screenX - canvasLeft - panX) / zoom;
    }

    private double toCircuitY(double screenY) {
        return (screenY - canvasTop - panY) / zoom;
    }

    private Pin pinAt(double mouseX, double mouseY) {
        Pin best = null;
        double bestDist = 36;
        for (Pin pin : pins) {
            double dx = pin.x - mouseX;
            double dy = pin.y - mouseY;
            double dist = dx * dx + dy * dy;
            if (dist < bestDist) {
                bestDist = dist;
                best = pin;
            }
        }
        return best;
    }

    private CircuitDef.Node nodeAt(double mouseX, double mouseY) {
        for (int i = circuit.nodes.size() - 1; i >= 0; i--) {
            CircuitDef.Node node = circuit.nodes.get(i);
            double sx = canvasLeft + panX + node.x * zoom;
            double sy = canvasTop + panY + node.y * zoom;
            Layout layout = layout(node);
            if (mouseX >= sx && mouseX < sx + nodeWidth(node) * zoom && mouseY >= sy && mouseY < sy + layout.height() * zoom) {
                return node;
            }
        }
        return null;
    }

    private int wireAt(double mouseX, double mouseY) {
        for (Map.Entry<Integer, List<double[]>> entry : wirePaths.entrySet()) {
            List<double[]> path = entry.getValue();
            for (int i = 1; i < path.size(); i++) {
                double[] a = path.get(i - 1);
                double[] b = path.get(i);
                if (nearSegment(mouseX, mouseY, a[0], a[1], b[0], b[1])) {
                    return entry.getKey();
                }
            }
        }
        return -1;
    }

    private boolean nearSegment(double px, double py, double x1, double y1, double x2, double y2) {
        if (Math.abs(x1 - x2) < 0.5) {
            return Math.abs(px - x1) <= 3 && py >= Math.min(y1, y2) - 2 && py <= Math.max(y1, y2) + 2;
        }
        if (Math.abs(y1 - y2) < 0.5) {
            return Math.abs(py - y1) <= 3 && px >= Math.min(x1, x2) - 2 && px <= Math.max(x1, x2) + 2;
        }
        return false;
    }

    private Path circuitDir() {
        return FMLPaths.GAMEDIR.get().resolve("config").resolve("logicblock").resolve("circuits");
    }

    private void refreshFiles() {
        fileOverlay = true;
        try {
            Files.createDirectories(circuitDir());
            try (Stream<Path> stream = Files.list(circuitDir())) {
                files = stream.filter(p -> p.getFileName().toString().endsWith(".logicblock"))
                        .sorted()
                        .toList();
            }
        } catch (IOException e) {
            files = List.of();
            status("io_error");
        }
    }

    private void saveFile() {
        circuit.name = nameBox.getValue().isBlank() ? "Circuit" : nameBox.getValue();
        String safe = circuit.name.replaceAll("[\\\\/:*?\"<>|]", "_");
        try {
            Files.createDirectories(circuitDir());
            Files.writeString(circuitDir().resolve(safe + ".logicblock"), circuit.toJson());
            status("file_saved");
            refreshFiles();
        } catch (IOException e) {
            status("io_error");
        }
    }

    private void loadFile(Path file) {
        try {
            CircuitDef loaded = CircuitDef.fromJson(Files.readString(file));
            circuit = loaded;
            nameBox.setValue(loaded.name);
            selectedNode = null;
            selectedWire = null;
            selectedWireIndex = -1;
            clearBus();
            fileOverlay = false;
            recompute();
            status("file_loaded");
        } catch (IOException | RuntimeException e) {
            status("file_error");
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (statusTicks > 0) {
            statusTicks--;
        }
        if (labelBox.isVisible() && selectedNode != null && !labelBox.isFocused()) {
            // keep the box in sync when the selection changes
        }
    }

}
