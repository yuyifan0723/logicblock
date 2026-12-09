package com.logicblock;

import org.joml.Matrix4f;
import org.joml.Quaternionf;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws the panel. A screen has sixty five thousand possible states, far too many for a block
 * model, so the sixteen by sixteen grid is emitted as flat quads just in front of the face the
 * block is pointing at, tinted from the shared palette against a single white pixel.
 */
public class ScreenBlockEntityRenderer implements BlockEntityRenderer<ScreenBlockEntity> {
    private static final ResourceLocation WHITE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final float MARGIN = 0.07F;
    private static final float STEP = (1F - 2F * MARGIN) / ScreenBlockEntity.SIDE;
    private static final float RAISE = 0.506F;

    @Override
    public void render(ScreenBlockEntity screen, float partialTick, PoseStack poseStack,
            MultiBufferSource buffers, int light, int overlay) {
        if (!screen.isLit()) {
            return;
        }
        poseStack.pushPose();
        poseStack.translate(0.5D, 0.5D, 0.5D);
        poseStack.mulPose(rotation(screen.displayFace()));

        VertexConsumer vertex = buffers.getBuffer(RenderType.entitySolid(WHITE));
        Matrix4f matrix = poseStack.last().pose();
        for (int row = 0; row < ScreenBlockEntity.SIDE; row++) {
            for (int column = 0; column < ScreenBlockEntity.SIDE; column++) {
                int colour = screen.pixelAt(column, row);
                if (colour == 0) {
                    continue;
                }
                float x = -0.5F + MARGIN + column * STEP;
                float y = 0.5F - MARGIN - (row + 1) * STEP;
                quad(matrix, vertex, x, y, STEP, STEP, RAISE, ScreenPalette.rgb(colour), light, overlay);
            }
        }
        poseStack.popPose();
    }

    /** Two triangles, because the entity pipeline draws indexed triangles rather than quads. */
    private static void quad(Matrix4f matrix, VertexConsumer vertex, float x, float y, float width,
            float height, float z, int rgb, int light, int overlay) {
        int argb = 0xFF000000 | (rgb & 0xFFFFFF);
        float x2 = x + width;
        float y2 = y + height;
        corner(matrix, vertex, x, y, z, argb, light, overlay);
        corner(matrix, vertex, x2, y, z, argb, light, overlay);
        corner(matrix, vertex, x2, y2, z, argb, light, overlay);
        corner(matrix, vertex, x, y, z, argb, light, overlay);
        corner(matrix, vertex, x2, y2, z, argb, light, overlay);
        corner(matrix, vertex, x, y2, z, argb, light, overlay);
    }

    private static void corner(Matrix4f matrix, VertexConsumer vertex, float x, float y, float z,
            int argb, int light, int overlay) {
        vertex.addVertex(matrix, x, y, z).setColor(argb).setUv(0.5F, 0.5F)
                .setOverlay(overlay).setLight(light);
    }

    private static Quaternionf rotation(Direction facing) {
        return switch (facing) {
            case NORTH -> new Quaternionf().rotationY((float) Math.PI);
            case SOUTH -> new Quaternionf();
            case WEST -> new Quaternionf().rotationY((float) Math.PI / 2F);
            case EAST -> new Quaternionf().rotationY(-(float) Math.PI / 2F);
            case UP -> new Quaternionf().rotationX((float) Math.PI / 2F);
            case DOWN -> new Quaternionf().rotationX(-(float) Math.PI / 2F);
        };
    }
}
