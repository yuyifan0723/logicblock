package com.logicblock;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/**
 * The microscope overlay. It draws the diagnostic reading for whatever the crosshair is on, in the
 * bottom left where the debug text is not, and only while the instrument is actually being worn or
 * held: an always on readout would be noise.
 */
@EventBusSubscriber(modid = LogicBlockMod.MODID, value = Dist.CLIENT)
public final class MicroscopeHud {
    private static final int MARGIN = 4;
    private static final int LINE_HEIGHT = 10;
    private static final int MAX_LINES = 9;

    private MicroscopeHud() {
    }

    @SubscribeEvent
    public static void onRenderGuiOverlay(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !MicroscopeItem.activeFor(minecraft.player)
                || minecraft.options.hideGui) {
            return;
        }
        List<Component> lines = readout(minecraft);
        if (lines.isEmpty()) {
            return;
        }
        GuiGraphics graphics = event.getGuiGraphics();
        int y = graphics.guiHeight() - MARGIN - lines.size() * LINE_HEIGHT;
        for (Component line : lines) {
            graphics.drawString(minecraft.font, line, MARGIN, y, 0xFFE4EEF8, true);
            y += LINE_HEIGHT;
        }
    }

    /** The text the overlay shows, kept separate so tests can call the same path. */
    public static List<Component> readout(Minecraft minecraft) {
        HitResult hit = minecraft.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return List.of();
        }
        var level = minecraft.level;
        if (level == null) {
            return List.of();
        }
        var entity = level.getBlockEntity(blockHit.getBlockPos());
        if (!DiagnosticView.isReadable(entity)) {
            return List.of();
        }
        List<Component> lines = DiagnosticView.inspect(entity);
        return lines.size() > MAX_LINES ? lines.subList(0, MAX_LINES) : lines;
    }
}
