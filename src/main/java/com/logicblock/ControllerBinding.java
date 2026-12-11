package com.logicblock;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Laying a link, in the way Create has you lay track: shift and left click a controller to pick it up, then
 * shift and left click the machines you want it to reach, one after another, and click the controller again to
 * put it back down. Nothing is bound by a single click, so a player never attaches a device to the wrong
 * machine because that was the block under the cursor.
 *
 * <p>The link is held on the server, which is where the binding lives, and mirrored to that one client so it can
 * draw the line. It is bounded and expires: a player who logs out, walks away or simply stops clicking does not
 * leave a session behind.
 */
@EventBusSubscriber(modid = LogicBlockMod.MODID)
public final class ControllerBinding {
    /**
     * A link that no one has clicked on for a minute is over, whoever they were pointing at. Not final because a
     * game test has to be able to make a minute pass; the leg that uses it puts the value back.
     */
    static long linkTimeoutMs = 60_000L;

    /** One open link per player, capped so a server does not accumulate them across a busy session. */
    private static final Map<UUID, Link> LINKS =
            Collections.synchronizedMap(new LinkedHashMap<UUID, Link>(16, 0.75F, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<UUID, Link> eldest) {
                    return size() > 128;
                }
            });

    private static final class Link {
        private final BlockPos controller;
        private long until;

        private Link(BlockPos controller) {
            this.controller = controller;
            touch();
        }

        private void touch() {
            until = System.currentTimeMillis() + linkTimeoutMs;
        }

        private boolean expired() {
            return System.currentTimeMillis() > until;
        }
    }

    private ControllerBinding() {
    }

    /** What a gesture costs the world: a chat line for the player, and a link state for their client. */
    interface Sink {
        void say(Component message);

        void anchor(@Nullable BlockPos controller);
    }

    @SubscribeEvent
    public static void onSneakLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getLevel().isClientSide || !event.getEntity().isShiftKeyDown()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (click(event.getLevel(), player, event.getPos(), toPlayer(player))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        LINKS.remove(event.getEntity().getUUID());
    }

    /**
     * The gesture itself, with the reporting handed to a sink so a headless test can drive it without a
     * connection - a game test player has no client, and sending anything to one aborts the packet. Answers
     * whether the click belonged to linking, which is also whether the block should be left alone.
     */
    public static boolean click(Level level, Player player, BlockPos pos, Sink sink) {
        if (level.isClientSide || player == null) {
            return false;
        }
        Link existing = current(player);
        BlockEntity clicked = level.getBlockEntity(pos);

        if (clicked instanceof ControllerBlockEntity) {
            if (existing != null && existing.controller.equals(pos)) {
                cancel(player);
                sink.anchor(null);
                sink.say(Component.translatable("message.logicblock.link_cancelled"));
                return true;
            }
            LINKS.put(player.getUUID(), new Link(pos));
            sink.anchor(pos);
            sink.say(Component.translatable("message.logicblock.link_started",
                    Component.translatable(clicked.getBlockState().getBlock().getDescriptionId()),
                    (int) ControllerBlockEntity.RANGE));
            return true;
        }

        if (existing == null) {
            // No link open, so this is a player breaking a block. Not ours to swallow.
            return false;
        }
        if (existing.expired()) {
            cancel(player);
            sink.anchor(null);
            sink.say(Component.translatable("message.logicblock.link_expired"));
            return false;
        }
        if (!(level.getBlockEntity(existing.controller) instanceof ControllerBlockEntity anchored)) {
            cancel(player);
            sink.anchor(null);
            sink.say(Component.translatable("message.logicblock.link_lost"));
            return false;
        }
        existing.touch();
        Component target = Component.translatable(level.getBlockState(pos).getBlock().getDescriptionId());
        if (!anchored.attachTo(pos)) {
            sink.say(Component.translatable("message.logicblock.link_refused", target));
            return true;
        }
        sink.say(Component.translatable("message.logicblock.link_bound", target, anchored.bindings().size()));
        sink.anchor(existing.controller);
        return true;
    }

    /** The production entry point: the gesture, reported to the player who made it. */
    public static boolean click(Level level, ServerPlayer player, BlockPos pos) {
        return click(level, player, pos, toPlayer(player));
    }

    private static Sink toPlayer(ServerPlayer player) {
        return new Sink() {
            @Override
            public void say(Component message) {
                player.displayClientMessage(message, true);
            }

            @Override
            public void anchor(@Nullable BlockPos controller) {
                PacketDistributor.sendToPlayer(player,
                        new ModNetwork.LinkStatePayload(java.util.Optional.ofNullable(controller)));
            }
        };
    }

    /** The controller this player is laying a link from, or null. */
    @Nullable
    public static BlockPos anchor(Player player) {
        Link link = current(player);
        return link == null ? null : link.controller;
    }

    public static boolean isLinking(Player player) {
        return current(player) != null;
    }

    public static void cancel(Player player) {
        LINKS.remove(player.getUUID());
    }

    @Nullable
    private static Link current(Player player) {
        Link link = LINKS.get(player.getUUID());
        if (link != null && link.expired()) {
            LINKS.remove(player.getUUID());
            return null;
        }
        return link;
    }

    /** How many links are open, which is how a leg proves that a cancel or an expiry really let go. */
    public static int openLinks() {
        return LINKS.size();
    }
}
