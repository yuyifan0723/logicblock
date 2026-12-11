package com.logicblock;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;

/**
 * Terminal panel: type the path of a local file, pick the mode, and push it into the disk. The
 * client reads the file itself and sends it in bounded pieces, a few per tick, so a hundred
 * megabyte upload neither blocks the render thread nor asks the server to hold the whole thing.
 */
public class TerminalScreen extends Screen implements MenuAccess<TerminalMenu> {
    /**
     * Opening a panel does not stop the world. Vanilla pauses in single player for its own
     * inventories only when the screen says so, and a circuit editor that freezes the tick would
     * freeze the very signals the player is watching.
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final int WIDTH = 268;
    private static final int HEIGHT = 168;
    /** Pieces sent per tick: enough to move a megabyte a second, small enough to stay invisible. */
    private static final int CHUNKS_PER_TICK = 16;

    private final TerminalMenu menu;
    private final List<EditorUi.Hit> hits = new ArrayList<>();
    private EditBox pathBox;
    private int leftPos;
    private int topPos;

    private String sessionId;
    private InputStream source;
    private long total;
    private long sent;
    private String message = "";
    private boolean finished;

    public TerminalScreen(TerminalMenu menu) {
        super(EditorUi.text("container.logicblock.terminal"));
        this.menu = menu;
    }

    @Override
    public TerminalMenu getMenu() {
        return menu;
    }

    @Override
    protected void init() {
        leftPos = (width - WIDTH) / 2;
        topPos = (height - HEIGHT) / 2;
        pathBox = new EditBox(font, leftPos + 10, topPos + 44, WIDTH - 20, 18,
                EditorUi.text("gui.logicblock.terminal_path"));
        pathBox.setHint(EditorUi.text("gui.logicblock.terminal_path_hint"));
        addRenderableWidget(pathBox);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        hits.clear();

        TerminalBlockEntity terminal = terminal();
        int x = leftPos;
        int y = topPos;
        EditorUi.panel(graphics, x, y, WIDTH, HEIGHT);
        graphics.drawString(font, title, x + 8, y + 8, EditorUi.TEXT, false);
        graphics.drawString(font, EditorUi.text("gui.logicblock.terminal_target",
                        terminal == null ? "none" : terminal.targetDescription(),
                        terminal != null && terminal.isBound() ? "yes" : "no"),
                x + 8, y + 22, EditorUi.TEXT_DIM, false);
        if (terminal != null) {
            graphics.drawString(font, terminal.statusLine(), x + 8, y + 32, EditorUi.TEXT_DIM, false);
        }

        // Clicking the panel takes focus back off the path box, which would otherwise eat Delete.
        if (!pathBox.isFocused() && !message.isEmpty()) {
            graphics.drawString(font, message, x + 8, y + 68, EditorUi.WARN, false);
        }

        int rowY = y + 92;
        int cx = x + 8;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 84, 18,
                EditorUi.text("gui.logicblock.controller_bind").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(TerminalMenu.BIND_RACK)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 62, 18,
                EditorUi.text("gui.logicblock.controller_clear").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(TerminalMenu.CLEAR_BINDING)) + 3;
        EditorUi.button(graphics, font, hits, cx, rowY, 76, 18,
                EditorUi.text("gui.logicblock.terminal_slot",
                        terminal == null ? 1 : terminal.slot() + 1).getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(TerminalMenu.CYCLE_SLOT));

        rowY += 22;
        cx = x + 8;
        boolean streaming = terminal == null || terminal.isStreaming();
        boolean deleteAfter = terminal == null || terminal.isDeleteAfter();
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 96, 18,
                EditorUi.text(streaming
                        ? "gui.logicblock.terminal_streaming" : "gui.logicblock.terminal_buffered").getString(),
                streaming ? EditorUi.BUTTON_ACTIVE : EditorUi.BUTTON, mouseX, mouseY,
                () -> act(TerminalMenu.TOGGLE_STREAMING)) + 3;
        cx = EditorUi.button(graphics, font, hits, cx, rowY, 96, 18,
                EditorUi.text(deleteAfter
                        ? "gui.logicblock.terminal_delete_on" : "gui.logicblock.terminal_delete_off").getString(),
                deleteAfter ? EditorUi.BUTTON_ACTIVE : EditorUi.BUTTON, mouseX, mouseY,
                () -> act(TerminalMenu.TOGGLE_DELETE_AFTER)) + 3;
        EditorUi.button(graphics, font, hits, cx, rowY, 40, 18,
                EditorUi.text("gui.logicblock.terminal_cancel").getString(),
                EditorUi.BUTTON, mouseX, mouseY, () -> act(TerminalMenu.CANCEL));

        rowY += 24;
        int sendWidth = WIDTH - 20;
        EditorUi.button(graphics, font, hits, x + 10, rowY, sendWidth, 20,
                EditorUi.text("gui.logicblock.terminal_send").getString(),
                EditorUi.ACCENT, mouseX, mouseY, this::startUpload);

        graphics.drawString(font, EditorUi.text("gui.logicblock.terminal_limit",
                StorageSettings.terminalUploadMb()),
                x + 10, y + HEIGHT - 12, EditorUi.TEXT_FAINT, false);
    }

    private void act(int action) {
        var gameMode = Minecraft.getInstance().gameMode;
        if (gameMode != null) {
            gameMode.handleInventoryButtonClick(menu.containerId, action);
        }
    }

    private void startUpload() {
        if (source != null) {
            message = EditorUi.text("gui.logicblock.terminal_busy").getString();
            return;
        }
        Path file = Paths.get(pathBox.getValue().trim());
        if (!Files.isRegularFile(file)) {
            message = EditorUi.text("gui.logicblock.terminal_missing").getString();
            return;
        }
        long size;
        try {
            size = Files.size(file);
        } catch (IOException e) {
            message = EditorUi.text("gui.logicblock.terminal_missing").getString();
            return;
        }
        TerminalBlockEntity terminal = terminal();
        if (terminal == null) {
            return;
        }
        var gameMode = Minecraft.getInstance().gameMode;
        if (gameMode == null) {
            return;
        }
        // The server opens the session and the id comes back with the block's synced data.
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            connection.send(new ModNetwork.UploadBeginPayload(menu.getPos(), file.getFileName().toString(),
                    size, terminal.isStreaming(), terminal.isDeleteAfter()));
        }
        try {
            source = Files.newInputStream(file);
        } catch (IOException e) {
            source = null;
            message = EditorUi.text("gui.logicblock.terminal_missing").getString();
            return;
        }
        total = size;
        sent = 0L;
        finished = false;
        message = EditorUi.text("gui.logicblock.terminal_started", size).getString();
    }

    /** Called by the menu tick: pushes a few chunks toward the terminal each game tick. */
    @Override
    public void tick() {
        super.tick();
        TerminalBlockEntity terminal = terminal();
        if (terminal != null && sessionId == null) {
            sessionId = terminal.sessionId();
        }
        if (source == null || sessionId == null || finished) {
            return;
        }
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) {
            return;
        }
        try {
            for (int index = 0; index < CHUNKS_PER_TICK && sent < total; index++) {
                byte[] buffer = new byte[(int) Math.min(ModNetwork.UPLOAD_CHUNK_BYTES, total - sent)];
                int read = source.readNBytes(buffer, 0, buffer.length);
                if (read <= 0) {
                    break;
                }
                if (read < buffer.length) {
                    byte[] trimmed = new byte[read];
                    System.arraycopy(buffer, 0, trimmed, 0, read);
                    connection.send(new ModNetwork.UploadChunkPayload(sessionId, sent, trimmed));
                } else {
                    connection.send(new ModNetwork.UploadChunkPayload(sessionId, sent, buffer));
                }
                sent += read;
            }
        } catch (IOException e) {
            finished = true;
            closeSource();
            connection.send(new ModNetwork.UploadFinishPayload(sessionId, true));
            message = EditorUi.text("gui.logicblock.terminal_missing").getString();
            return;
        }
        if (sent >= total) {
            finished = true;
            closeSource();
            connection.send(new ModNetwork.UploadFinishPayload(sessionId, false));
            sessionId = null;
            message = EditorUi.text("gui.logicblock.terminal_done", total).getString();
        }
    }

    private void closeSource() {
        try {
            source.close();
        } catch (IOException ignored) {
            // The file handle is ours and the upload is over either way.
        }
        source = null;
    }

    @Override
    public void onClose() {
        if (source != null) {
            closeSource();
            var connection = Minecraft.getInstance().getConnection();
            if (connection != null && sessionId != null) {
                connection.send(new ModNetwork.UploadFinishPayload(sessionId, true));
            }
        }
        super.onClose();
    }

    private TerminalBlockEntity terminal() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockEntity(menu.getPos()) instanceof TerminalBlockEntity terminal
                ? terminal : null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && EditorUi.click(hits, mouseX, mouseY)) {
            setFocused(null);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
