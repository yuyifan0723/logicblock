package com.logicblock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Choosing what a wall of screens shows.
 *
 * The list on the left is what the controller found when its panel was opened, so nothing here asks
 * the operator to type an identifier. Memory and registers are boxed by address: click a byte for the
 * start, click another for the end, and the ordering switch says which way the device packed them. A
 * disk offers pages and nothing else, which is the whole point of the split.
 *
 * The preview is fetched a window at a time. That is not laziness: the bytes live in server side files
 * and in block entities, and the client has no business holding a sixteen megabyte image.
 */
public class ResourcePickerScreen extends Screen {
    private static final int LIST_ROWS = 10;
    private static final int LIST_WIDTH = 108;
    private static final int WIDTH = LIST_WIDTH + HexView.width() + 30;
    private static final int HEIGHT = 210;
    private static final int HEX_LEFT = 12 + LIST_WIDTH + 10;
    private static final int HEX_TOP = 34;
    /** Room kept for the dump even when nothing has arrived yet, so nothing below it moves. */
    private static final int HEX_RESERVE = 96;

    private final BlockPos pos;
    private final int containerId;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private final Map<String, byte[]> windows = new HashMap<>();
    private int listPage;
    @Nullable
    private ResourceSource picked;
    private long windowStart;
    private long selectFrom = -1L;
    private long selectTo = -1L;
    private int order = ResourceSource.ORDER_LITTLE;
    private int leftPos;
    private int topPos;

    public ResourcePickerScreen(BlockPos pos, int containerId) {
        super(EditorUi.text("container.logicblock.resource_picker"));
        this.pos = pos;
        this.containerId = containerId;
    }

    @Override
    protected void init() {
        leftPos = (width - WIDTH) / 2;
        topPos = (height - HEIGHT) / 2;
    }

    @Nullable
    private OutputControllerBlockEntity controller() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockEntity(pos) instanceof OutputControllerBlockEntity output
                ? output
                : null;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        hits.clear();

        OutputControllerBlockEntity output = controller();
        List<ResourceSource> sources = output == null ? List.of() : output.availableSources();
        int x = leftPos;
        int y = topPos;
        EditorUi.panel(graphics, x, y, WIDTH, HEIGHT);
        graphics.drawString(font, title, x + 8, y + 6, EditorUi.TEXT, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.picker_summary",
                        sources.size(), output == null ? "?" : output.sourceSummary()),
                x + 8, y + 20, EditorUi.TEXT_DIM, false);

        int first = listPage * LIST_ROWS;
        for (int row = 0; row < LIST_ROWS && first + row < sources.size(); row++) {
            ResourceSource source = sources.get(first + row);
            int rowY = y + HEX_TOP + row * 12;
            boolean chosen = picked != null && picked.describe().equals(source.describe());
            EditorUi.button(graphics, font, hits, x + 8, rowY, LIST_WIDTH, 11,
                    font.plainSubstrByWidth(source.label(), LIST_WIDTH - 4),
                    chosen ? EditorUi.BUTTON_ACTIVE : EditorUi.BUTTON, mouseX, mouseY,
                    () -> pick(source));
        }
        int pagerY = y + HEIGHT - 60;
        EditorUi.button(graphics, font, hits, x + 8, pagerY, 50, 14,
                EditorUi.text("gui.logicblock.picker_back").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> listPage = Math.max(0, listPage - 1));
        EditorUi.button(graphics, font, hits, x + 62, pagerY, 50, 14,
                EditorUi.text("gui.logicblock.picker_onward").getString(),
                EditorUi.BUTTON, mouseX, mouseY,
                () -> listPage = Math.min(Math.max(0, (sources.size() - 1) / LIST_ROWS), listPage + 1));

        int hexX = x + HEX_LEFT;
        graphics.drawString(font, picked == null
                        ? EditorUi.text("gui.logicblock.picker_none").getString()
                        : EditorUi.text("gui.logicblock.picker_boxed",
                                selectFrom, selectTo < 0 ? selectFrom : selectTo,
                                order == ResourceSource.ORDER_BIG ? "BE" : "LE").getString(),
                hexX, y + 20, EditorUi.TEXT_FAINT, false);

        byte[] window = picked == null ? new byte[0] : windows.getOrDefault(key(picked, windowStart), new byte[0]);
        HexView.draw(graphics, font, hexX, y + HEX_TOP, window, (int) windowStart,
                (int) selectFrom, (int) selectTo, EditorUi.TEXT, EditorUi.TEXT_FAINT, EditorUi.WARN);
        if (picked != null && window.length == 0) {
            graphics.drawString(font, EditorUi.text("gui.logicblock.picker_waiting"),
                    hexX + 40, y + HEX_TOP + 40, EditorUi.TEXT_FAINT, false);
        }
        OutputControllerBlockEntity owner = controller();
        // Anchored to a reserved height rather than to the dump's own, so an empty window cannot pull
        // these lines up onto the control row below them.
        int hexBottom = y + HEX_TOP + Math.max(HexView.height(), HEX_RESERVE);
        graphics.drawString(font, EditorUi.text("gui.logicblock.picker_kind",
                        EditorUi.text(MediaFormat.keyFor(MediaFormat.detect(window).kind())).getString(),
                        EditorUi.text(MediaFormat.keyFor(owner == null
                                ? MediaFormat.Kind.UNKNOWN : owner.shownKind())).getString()),
                hexX, hexBottom + 6, EditorUi.TEXT_DIM, false);
        int typeY = hexBottom + 18;
        EditorUi.button(graphics, font, hits, hexX, typeY, 84, 14,
                EditorUi.text("gui.logicblock.picker_type", owner == null ? "-"
                        : EditorUi.text(MediaFormat.keyFor(owner.kindOverride() == null
                                ? MediaFormat.Kind.UNKNOWN : owner.kindOverride())).getString()).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(ControllerMenu.CYCLE_MEDIA));
        EditorUi.button(graphics, font, hits, hexX + 91, typeY, 74, 14,
                EditorUi.text("gui.logicblock.picker_encoding", owner != null
                        && owner.textUtf8() ? "UTF-8" : "1 byte").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(ControllerMenu.TOGGLE_ENCODING));
        EditorUi.button(graphics, font, hits, hexX + 169, typeY, 78, 14,
                EditorUi.text("gui.logicblock.picker_pixels", owner == null || owner.pixelFormat() == null
                        ? "auto" : owner.pixelFormat().name()).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(ControllerMenu.CYCLE_PIXEL_FORMAT));

        int rowY = y + HEIGHT - 38;
        int cx = x + 8;

        cx = EditorUi.button(graphics, font, hits, cx, rowY, 56, 16,
                EditorUi.text("gui.logicblock.picker_prev").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> slide(-1)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 56, 16,
                EditorUi.text("gui.logicblock.picker_next").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> slide(1)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 46, 16,
                EditorUi.text("gui.logicblock.picker_order",
                        order == ResourceSource.ORDER_BIG ? "BE" : "LE").getString(),
                EditorUi.BUTTON, mouseX, mouseY,
                () -> order = order == ResourceSource.ORDER_BIG
                        ? ResourceSource.ORDER_LITTLE : ResourceSource.ORDER_BIG) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 52, 16,
                EditorUi.text("gui.logicblock.picker_clear").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> {
                    selectFrom = -1L;
                    selectTo = -1L;
                }) + 3;
        EditorUi.button(graphics, font, hits, cx, rowY, 78, 16,
                EditorUi.text("gui.logicblock.picker_bind").getString(),
                picked == null ? EditorUi.LINE : EditorUi.ACCENT, mouseX, mouseY, this::commit);
        graphics.drawString(font, EditorUi.text("gui.logicblock.picker_hint"),
                x + 8, y + HEIGHT - 16, EditorUi.TEXT_FAINT, false);
    }

    private void act(int action) {
        var gameMode = Minecraft.getInstance().gameMode;
        if (gameMode != null) {
            gameMode.handleInventoryButtonClick(containerId, action);
        }
    }

    private void pick(ResourceSource source) {
        picked = source;
        selectFrom = -1L;
        selectTo = -1L;
        order = source.order();
        windowStart = source.isDisk() ? 0L : source.start();
        request();
    }

    private void slide(int direction) {
        if (picked == null) {
            return;
        }
        long floor = picked.isDisk() ? 0L : picked.start();
        long ceil = Math.max(floor, picked.end() - HexView.PAGE_BYTES);
        windowStart = Math.max(floor, Math.min(ceil, windowStart + direction * (long) HexView.PAGE_BYTES));
        request();
    }

    private void request() {
        OutputControllerBlockEntity output = controller();
        var connection = Minecraft.getInstance().getConnection();
        if (output == null || picked == null || connection == null
                || windows.containsKey(key(picked, windowStart))) {
            return;
        }
        connection.send(new ModNetwork.SourcePeekRequestPayload(pos, picked.describe(), windowStart));
    }

    /** Filled in by the server's reply. */
    public void showWindow(String source, long at, byte[] data) {
        windows.put(source + "@" + at, data.clone());
    }

    private static String key(ResourceSource source, long at) {
        return source.describe() + "@" + at;
    }

    private void commit() {
        if (picked == null) {
            return;
        }
        ResourceSource chosen = picked.isDisk()
                ? ResourceSource.diskPage(picked.deviceId(), picked.page())
                : ResourceSource.range(picked.kind(), picked.deviceId(),
                        selectFrom < 0 ? picked.start() : selectFrom,
                        selectTo < 0 ? (selectFrom < 0 ? picked.end() : selectFrom + 1) : selectTo + 1,
                        order);
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            connection.send(new ModNetwork.BindSourcePayload(pos, chosen.describe()));
        }
        onClose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (EditorUi.click(hits, mouseX, mouseY)) {
            return true;
        }
        if (picked != null && !picked.isDisk() && button == 0) {
            int at = HexView.hoverOffset(leftPos + HEX_LEFT, topPos + HEX_TOP, mouseX, mouseY,
                    (int) windowStart);
            if (at >= 0) {
                if (selectFrom < 0 || (selectFrom >= 0 && selectTo >= 0)) {
                    selectFrom = at;
                    selectTo = -1L;
                } else {
                    selectTo = at;
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
