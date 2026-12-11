package com.logicblock;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * The feedback Create gives while you lay track: the thing you picked up, and a line showing where it will go.
 *
 * <p>Drawn with particles rather than a custom renderer on purpose. A particle line needs no vertex format, no
 * render stage and no depth bookkeeping, it fades by itself when the player stops clicking, and it cannot take a
 * client down while another mod is mid-render. The cost is that it is dots rather than a crisp line, which for
 * "which machine am I about to attach" is the same information.
 */
final class BindingFeedback {
    private static final ParticleOptions PENDING = ParticleTypes.END_ROD;
    private static final ParticleOptions BOUND =
            new DustParticleOptions(new Vector3f(0.45F, 0.9F, 0.78F), 1.0F);

    @Nullable
    private static BlockPos anchor;

    /** The client has no tick counter worth reading, so this one keeps its own. */
    private static int ticks;

    private BindingFeedback() {
    }

    static void setAnchor(@Nullable BlockPos pos) {
        anchor = pos;
    }

    @Nullable
    static BlockPos anchor() {
        return anchor;
    }

    static void onClientTick() {
        if (anchor == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Level level = minecraft.level;
        if (level == null || minecraft.player == null) {
            anchor = null;
            return;
        }
        if (!(level.getBlockEntity(anchor) instanceof ControllerBlockEntity controller)
                || minecraft.player.distanceToSqr(Vec3.atCenterOf(anchor))
                        > square(ControllerBlockEntity.RANGE + 6)) {
            // The controller broke, moved chunks or the player walked off: the link is over, quietly.
            anchor = null;
            return;
        }
        Vec3 from = Vec3.atCenterOf(anchor);

        if (minecraft.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            Vec3 to = Vec3.atCenterOf(hit.getBlockPos());
            if (to.distanceToSqr(from) <= square(ControllerBlockEntity.RANGE)) {
                draw(level, from, to, PENDING);
            }
        }

        // What is already attached, refreshed slowly so a rack with eight disks is not a sparkler.
        if (++ticks % 10 == 0) {
            for (BlockPos bound : controller.bindings()) {
                Vec3 to = Vec3.atCenterOf(bound);
                if (level.isLoaded(bound) && to.distanceToSqr(from) <= square(ControllerBlockEntity.RANGE)) {
                    draw(level, from, to, BOUND);
                }
            }
        }
    }

    private static double square(double value) {
        return value * value;
    }

    private static void draw(Level level, Vec3 from, Vec3 to, ParticleOptions type) {
        double distance = from.distanceTo(to);
        int steps = (int) Math.max(1, Math.round(distance * 2.0D));
        for (int step = 1; step <= steps; step++) {
            double t = (double) step / (steps + 1);
            level.addParticle(type, from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t,
                    from.z + (to.z - from.z) * t, 0.0D, 0.0D, 0.0D);
        }
    }
}
