package com.logicblock;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/**
 * The microscope overlay. It draws the diagnostic reading for whatever the crosshair is on, on the
 * right hand side as the design asks - the left is where the chat, the hotbar labels and the F3 column
 * already live - and only while the instrument is actually being worn or held: an always on readout
 * would be noise.
 */
@EventBusSubscriber(modid = LogicBlockMod.MODID, value = Dist.CLIENT)
public final class MicroscopeHud {
    private static final int MARGIN = 4;
    private static final int LINE_HEIGHT = 10;
    private static final int MAX_LINES = 9;
    /** Enough room for the widest reading, so the text never runs off the screen edge. */
    private static final int BLOCK_WIDTH = 190;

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
        spark(minecraft);
        GuiGraphics graphics = event.getGuiGraphics();
        int right = graphics.guiWidth() - MARGIN;
        int y = graphics.guiHeight() - MARGIN - lines.size() * LINE_HEIGHT;
        graphics.fill(right - BLOCK_WIDTH, y - 4, right, y + lines.size() * LINE_HEIGHT + 2, 0x900B1220);
        for (Component line : lines) {
            String text = line.getString();
            int width = minecraft.font.width(text);
            graphics.drawString(minecraft.font, line, right - Math.min(BLOCK_WIDTH, width), y,
                    0xFFE4EEF8, true);
            y += LINE_HEIGHT;
        }
    }

    private static int sparkCooldown;

    /**
     * The design suggests a particle cue for a cable whose widths or loss do not add up, and the reading
     * and the effect must agree, so both come from the same severity call. Sparks mean the run is dead or
     * clipping, smoke means it is merely fading.
     */
    private static void spark(Minecraft minecraft) {
        if (sparkCooldown > 0) {
            sparkCooldown--;
            return;
        }
        sparkCooldown = 8;
        if (!(minecraft.hitResult instanceof BlockHitResult blockHit)
                || minecraft.hitResult.getType() != HitResult.Type.BLOCK || minecraft.level == null
                || !(minecraft.level.getBlockEntity(blockHit.getBlockPos())
                        instanceof CableBlockEntity cable)) {
            return;
        }
        int signal = Math.max(cable.sourceBits(), cable.getValue().bitLength());
        int severity = DiagnosticView.severity(cable.getCableType(), signal,
                cable.hopsFromSource(), CableSettings.blocksPerLossPoint());
        if (severity == DiagnosticView.SEVERITY_NONE) {
            return;
        }
        net.minecraft.core.particles.ParticleOptions effect = severity == DiagnosticView.SEVERITY_FATAL
                ? net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK
                : net.minecraft.core.particles.ParticleTypes.SMOKE;
        BlockPos at = blockHit.getBlockPos();
        for (int index = 0; index < 3; index++) {
            minecraft.level.addParticle(effect,
                    at.getX() + 0.5 + (index - 1) * 0.3, at.getY() + 0.9, at.getZ() + 0.5,
                    0.0, 0.05, 0.0);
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
