package com.logicblock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * A read only hex view of a disk image that the operator does not currently hold.
 *
 * Pages are fetched one at a time from the server, which only answers for images it granted through
 * the command. Nothing here can write: the point is to look at what is on a drive from a chat
 * listing, not to hand out an editor for somebody else's disk.
 */
public class DiskViewerScreen extends Screen {
    /**
     * Opening a panel does not stop the world. Vanilla pauses in single player for its own
     * inventories only when the screen says so, and a circuit editor that freezes the tick would
     * freeze the very signals the player is watching.
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final int WIDTH = HexView.width() + 24;
    private static final int HEIGHT = 176;

    private final String imageId;
    private final long sizeBytes;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private final Map<Integer, byte[]> pages = new HashMap<>();
    private int page;
    private int leftPos;
    private int topPos;
    private boolean requested;

    public DiskViewerScreen(String imageId, long sizeBytes) {
        super(EditorUi.text("container.logicblock.disk_viewer"));
        this.imageId = imageId;
        this.sizeBytes = sizeBytes;
    }

    @Override
    protected void init() {
        leftPos = (width - WIDTH) / 2;
        topPos = (height - HEIGHT) / 2;
        requestPage(page);
    }

    private void requestPage(int index) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            connection.send(new ModNetwork.DiskPageRequestPayload(imageId, index));
            requested = true;
        }
    }

    /** Filled in by the server's reply. */
    public void showPage(int index, byte[] data) {
        pages.put(index, data.clone());
        page = index;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        hits.clear();

        int x = leftPos;
        int y = topPos;
        EditorUi.panel(graphics, x, y, WIDTH, HEIGHT);
        graphics.drawString(font, EditorUi.text("container.logicblock.disk_viewer"),
                x + 8, y + 6, EditorUi.TEXT, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.disk_viewer_id", imageId, sizeBytes),
                x + 8, y + 20, EditorUi.TEXT_DIM, false);

        byte[] data = pages.get(page);
        int base = page * DiskStore.PAGE_SIZE;
        if (data == null) {
            graphics.drawString(font, EditorUi.text("gui.logicblock.disk_viewer_waiting"),
                    x + 10, y + 44, EditorUi.TEXT_FAINT, false);
            data = new byte[0];
        }
        // A page is 1024 bytes and the hex view shows 256, so four sub windows fit in one page.
        byte[] window = new byte[HexView.PAGE_BYTES];
        System.arraycopy(data, 0, window, 0, Math.min(window.length, data.length));
        HexView.draw(graphics, font, x + 12, y + 36, window, base, -1,
                EditorUi.TEXT, EditorUi.TEXT_FAINT, EditorUi.WARN);

        int rowY = y + HEIGHT - 36;
        int cx = x + 8;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 64, 18,
                EditorUi.text("gui.logicblock.disk_viewer_prev").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> turn(-1)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 64, 18,
                EditorUi.text("gui.logicblock.disk_viewer_next").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> turn(1)) + 3;
        EditorUi.button(graphics, font, hits, cx, rowY, 64, 18,
                EditorUi.text("gui.logicblock.disk_viewer_reload").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> requestPage(page));
        graphics.drawString(font, EditorUi.text("gui.logicblock.disk_viewer_page",
                        page, Math.max(1, (int) (sizeBytes / DiskStore.PAGE_SIZE))),
                cx + 72, rowY + 5, EditorUi.TEXT_DIM, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.disk_viewer_hint"),
                x + 8, y + HEIGHT - 14, EditorUi.TEXT_FAINT, false);
    }

    private void turn(int direction) {
        int pageCount = Math.max(1, (int) (sizeBytes / DiskStore.PAGE_SIZE));
        int next = Math.max(0, Math.min(pageCount - 1, page + direction));
        page = next;
        if (!this.pages.containsKey(next)) {
            requestPage(next);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return EditorUi.click(hits, mouseX, mouseY) || super.mouseClicked(mouseX, mouseY, button);
    }

    /** Letting the window go takes the read grant back with it. */
    @Override
    public void onClose() {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null && requested) {
            connection.send(new ModNetwork.ViewClosedPayload(imageId));
        }
        super.onClose();
    }
}
