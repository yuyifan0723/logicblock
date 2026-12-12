package com.logicblock;

import java.io.IOException;
import java.util.Map;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ModNetwork {
    private static final int MAX_JSON = 1_000_000;

    private ModNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(SaveCircuitPayload.TYPE, SaveCircuitPayload.STREAM_CODEC, SaveCircuitPayload::handle);
        registrar.playToServer(GiveCircuitPayload.TYPE, GiveCircuitPayload.STREAM_CODEC, GiveCircuitPayload::handle);
        registrar.playToServer(EditDiskPayload.TYPE, EditDiskPayload.STREAM_CODEC, EditDiskPayload::handle);
        registrar.playToServer(KeyboardKeyPayload.TYPE, KeyboardKeyPayload.STREAM_CODEC, KeyboardKeyPayload::handle);
        registrar.playToServer(UploadBeginPayload.TYPE, UploadBeginPayload.STREAM_CODEC, UploadBeginPayload::handle);
        registrar.playToServer(UploadChunkPayload.TYPE, UploadChunkPayload.STREAM_CODEC, UploadChunkPayload::handle);
        registrar.playToServer(UploadFinishPayload.TYPE, UploadFinishPayload.STREAM_CODEC,
                UploadFinishPayload::handle);
        registrar.playToClient(OpenDiskViewPayload.TYPE, OpenDiskViewPayload.STREAM_CODEC,
                OpenDiskViewPayload::handle);
        registrar.playToServer(DiskPageRequestPayload.TYPE, DiskPageRequestPayload.STREAM_CODEC,
                DiskPageRequestPayload::handle);
        registrar.playToClient(DiskPagePayload.TYPE, DiskPagePayload.STREAM_CODEC, DiskPagePayload::handle);
        registrar.playToServer(CycleWrenchModePayload.TYPE, CycleWrenchModePayload.STREAM_CODEC,
                CycleWrenchModePayload::handle);
        registrar.playToClient(LinkStatePayload.TYPE, LinkStatePayload.STREAM_CODEC,
                LinkStatePayload::handle);
        registrar.playToClient(OpenCircuitViewPayload.TYPE, OpenCircuitViewPayload.STREAM_CODEC,
                OpenCircuitViewPayload::handle);
        registrar.playToServer(ViewClosedPayload.TYPE, ViewClosedPayload.STREAM_CODEC,
                ViewClosedPayload::handle);
        registrar.playToServer(SourcePeekRequestPayload.TYPE, SourcePeekRequestPayload.STREAM_CODEC,
                SourcePeekRequestPayload::handle);
        registrar.playToClient(SourcePeekPayload.TYPE, SourcePeekPayload.STREAM_CODEC,
                SourcePeekPayload::handle);
        registrar.playToServer(BindSourcePayload.TYPE, BindSourcePayload.STREAM_CODEC,
                BindSourcePayload::handle);
    }

    private static CircuitDef parse(String json) {
        if (json == null || json.length() > MAX_JSON) {
            return null;
        }
        try {
            return CircuitDef.fromJson(json);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * A design is a few hundred nodes at most, so a longer document is not somebody's circuit - and the length
     * has to be judged before parsing, since parsing is exactly the cost a client should not be allowed to buy
     * for the server.
     */
    static final int MAX_DESIGN_CHARS = 24_000;

    /** Two design writes a second per player: more than a hand can click, far less than a bot can send. */
    static final long DESIGN_COOLDOWN_MS = 500L;

    private static final java.util.Map<java.util.UUID, Long> LAST_DESIGN_WRITE =
            java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<java.util.UUID, Long>(64, 0.75F,
                    false) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<java.util.UUID, Long> eldest) {
                    return size() > 256;
                }
            });

    /**
     * Whether this player may hand the server a design right now. The map is bounded and keyed by player, so
     * opening and closing panels cannot grow it without limit either.
     */
    static boolean designWritesAllowed(Player player, String json) {
        if (player == null || json == null || json.length() > MAX_DESIGN_CHARS) {
            return false;
        }
        long now = System.currentTimeMillis();
        Long last = LAST_DESIGN_WRITE.get(player.getUUID());
        if (last != null && now - last < DESIGN_COOLDOWN_MS) {
            return false;
        }
        LAST_DESIGN_WRITE.put(player.getUUID(), now);
        return true;
    }

    public record SaveCircuitPayload(int slot, String json) implements CustomPacketPayload {
        public static final Type<SaveCircuitPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "save_circuit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SaveCircuitPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, SaveCircuitPayload::slot,
                        ByteBufCodecs.STRING_UTF8, SaveCircuitPayload::json,
                        SaveCircuitPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(SaveCircuitPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                if (!designWritesAllowed(player, payload.json())) {
                    return;
                }
                CircuitDef circuit = parse(payload.json());
                if (circuit == null || player == null) {
                    return;
                }
                // Committing a design is the moment it becomes addressable, not opening it in the editor.
                circuit.ensureIdentity();
                int slot = payload.slot();
                if (slot < 0 || slot >= player.getInventory().getContainerSize()) {
                    return;
                }
                ItemStack stack = player.getInventory().getItem(slot);
                if (!(stack.getItem() instanceof CircuitItem)) {
                    return;
                }
                CircuitItem.set(stack, circuit, CircuitItem.getFaces(stack));
                player.getInventory().setChanged();
                // Saving a design that turns out to be a known block is worth marking.
                if (CircuitSignature.match(circuit) != null) {
                    LogicBlockMod.STORAGE_EVENT.get().fire(player, StorageEventTrigger.RECOGNISE_PRESET);
                }
            });
        }
    }

    public record GiveCircuitPayload(String json) implements CustomPacketPayload {
        public static final Type<GiveCircuitPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "give_circuit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GiveCircuitPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, GiveCircuitPayload::json, GiveCircuitPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(GiveCircuitPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                if (!designWritesAllowed(player, payload.json())) {
                    return;
                }
                CircuitDef circuit = parse(payload.json());
                if (circuit == null || player == null) {
                    return;
                }
                circuit.ensureIdentity();
                ItemStack stack = CircuitItem.create(circuit, new int[] {-1, -1, -1, -1, -1, -1});
                if (!player.getInventory().add(stack)) {
                    player.drop(stack, false);
                }
            });
        }
    }

    /**
     * A key on a keyboard block. {@code release} marks the left shift gesture that lets go of the
     * capture rather than another character.
     */
    public record KeyboardKeyPayload(net.minecraft.core.BlockPos pos, int code, boolean release)
            implements CustomPacketPayload {
        public static final Type<KeyboardKeyPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "keyboard_key"));
        public static final StreamCodec<RegistryFriendlyByteBuf, KeyboardKeyPayload> STREAM_CODEC =
                StreamCodec.composite(net.minecraft.core.BlockPos.STREAM_CODEC, KeyboardKeyPayload::pos,
                        ByteBufCodecs.VAR_INT, KeyboardKeyPayload::code,
                        ByteBufCodecs.BOOL, KeyboardKeyPayload::release,
                        KeyboardKeyPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(KeyboardKeyPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                if (player == null || player.blockPosition().distSqr(payload.pos()) > 64.0D) {
                    // The panel only belongs to a keyboard the player is still standing at.
                    return;
                }
                if (!(player.level().getBlockEntity(payload.pos()) instanceof InputDeviceBE device)) {
                    return;
                }
                if (payload.release()) {
                    device.release();
                } else {
                    device.press(payload.code());
                }
            });
        }
    }


    /**
     * One byte of a racked disk, edited from the hex panel. The address is relative to the window
     * the operator is looking at, so the server has to be the one that knows where that is.
     */
    public record EditDiskPayload(int address, int value) implements CustomPacketPayload {
        public static final Type<EditDiskPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "edit_disk"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EditDiskPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, EditDiskPayload::address,
                        ByteBufCodecs.VAR_INT, EditDiskPayload::value,
                        EditDiskPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(EditDiskPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                if (player == null || payload.address < 0 || payload.address >= DiskRackBlockEntity.WINDOW_BYTES) {
                    return;
                }
                // Only a rack the player is standing at, so the panel cannot reach a disk in
                // somebody else's base by guessing an address.
                for (net.minecraft.core.BlockPos candidate : net.minecraft.core.BlockPos.betweenClosed(
                        player.blockPosition().offset(-4, -4, -4), player.blockPosition().offset(4, 4, 4))) {
                    if (player.level().getBlockEntity(candidate) instanceof DiskRackBlockEntity rack
                            && rack.writeByte(player, payload.address, payload.value)) {
                        return;
                    }
                }
            });
        }
    }

    /** The most a single upload packet may carry, so a client cannot force a huge allocation. */
    public static final int UPLOAD_CHUNK_BYTES = 32 * 1024;

    /** Opens an upload session on a terminal the player is standing at. */
    public record UploadBeginPayload(net.minecraft.core.BlockPos terminal, String name, long size,
            boolean streaming, boolean deleteAfter) implements CustomPacketPayload {
        public static final Type<UploadBeginPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "upload_begin"));
        public static final StreamCodec<RegistryFriendlyByteBuf, UploadBeginPayload> STREAM_CODEC =
                StreamCodec.composite(net.minecraft.core.BlockPos.STREAM_CODEC, UploadBeginPayload::terminal,
                        ByteBufCodecs.STRING_UTF8, UploadBeginPayload::name,
                        ByteBufCodecs.VAR_LONG, UploadBeginPayload::size,
                        ByteBufCodecs.BOOL, UploadBeginPayload::streaming,
                        ByteBufCodecs.BOOL, UploadBeginPayload::deleteAfter,
                        UploadBeginPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(UploadBeginPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                if (player == null || player.blockPosition().distSqr(payload.terminal()) > 64.0D) {
                    return;
                }
                if (!(player.level().getBlockEntity(payload.terminal()) instanceof TerminalBlockEntity terminal)) {
                    return;
                }
                // The toggles are part of the request, so the panel does not have to be in sync first.
                if (terminal.isStreaming() != payload.streaming()) {
                    terminal.toggleStreaming();
                }
                if (terminal.isDeleteAfter() != payload.deleteAfter()) {
                    terminal.toggleDeleteAfter();
                }
                terminal.begin(player, payload.name(), payload.size());
            });
        }
    }

    /** One piece of the file, keyed by the session id and its byte offset. */
    public record UploadChunkPayload(String session, long offset, byte[] data) implements CustomPacketPayload {
        public static final Type<UploadChunkPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "upload_chunk"));
        public static final StreamCodec<RegistryFriendlyByteBuf, UploadChunkPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, UploadChunkPayload::session,
                        ByteBufCodecs.VAR_LONG, UploadChunkPayload::offset,
                        ByteBufCodecs.byteArray(UPLOAD_CHUNK_BYTES), UploadChunkPayload::data,
                        UploadChunkPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(UploadChunkPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                net.minecraft.core.BlockPos owner = TerminalBlockEntity.ownerOf(payload.session());
                if (player == null || owner == null || player.blockPosition().distSqr(owner) > 64.0D) {
                    return;
                }
                if (player.level().getBlockEntity(owner) instanceof TerminalBlockEntity terminal) {
                    terminal.acceptChunk(payload.session(), payload.offset(), payload.data());
                }
            });
        }
    }

    /** Closes the session: commit what arrived, or roll it back. */
    public record UploadFinishPayload(String session, boolean cancelled) implements CustomPacketPayload {
        public static final Type<UploadFinishPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "upload_finish"));
        public static final StreamCodec<RegistryFriendlyByteBuf, UploadFinishPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, UploadFinishPayload::session,
                        ByteBufCodecs.BOOL, UploadFinishPayload::cancelled,
                        UploadFinishPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(UploadFinishPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                net.minecraft.core.BlockPos owner = TerminalBlockEntity.ownerOf(payload.session());
                if (player == null || owner == null || player.blockPosition().distSqr(owner) > 64.0D) {
                    return;
                }
                if (player.level().getBlockEntity(owner) instanceof TerminalBlockEntity terminal) {
                    if (payload.cancelled()) {
                        terminal.abort();
                    } else {
                        // A null result is the success case: finish reports a translation key when it refuses.
                        if (terminal.finish(payload.session()) == null) {
                            LogicBlockMod.STORAGE_EVENT.get().fire(player, StorageEventTrigger.UPLOAD_FILE);
                        }
                    }
                }
            });
        }
    }

    /**
     * Which disk images a player was allowed to read, and only until they close the panel. A
     * command opens the viewer, and the page handler will serve a request for any image the sender
     * was not granted nothing about.
     */
    public static final class DiskAccess {
        private static final Map<java.util.UUID, java.util.Set<String>> GRANTS =
                new java.util.concurrent.ConcurrentHashMap<>();

        private DiskAccess() {
        }

        public static void grant(java.util.UUID player, String imageId) {
            GRANTS.computeIfAbsent(player, key ->
                    java.util.concurrent.ConcurrentHashMap.newKeySet()).add(imageId);
        }

        public static boolean allowed(java.util.UUID player, String imageId) {
            java.util.Set<String> owned = GRANTS.get(player);
            return owned != null && owned.contains(imageId);
        }

        public static void revoke(java.util.UUID player, String imageId) {
            java.util.Set<String> owned = GRANTS.get(player);
            if (owned != null) {
                owned.remove(imageId);
            }
        }

        static void clear(java.util.UUID player) {
            GRANTS.remove(player);
        }

        public static int grantCount() {
            int total = 0;
            for (java.util.Set<String> owned : GRANTS.values()) {
                total += owned.size();
            }
            return total;
        }
    }

    /** Tells the client to open the hex viewer for an image it has been granted. */
    public record OpenDiskViewPayload(String imageId, long sizeBytes) implements CustomPacketPayload {
        public static final Type<OpenDiskViewPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "open_disk_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenDiskViewPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, OpenDiskViewPayload::imageId,
                        ByteBufCodecs.VAR_LONG, OpenDiskViewPayload::sizeBytes,
                        OpenDiskViewPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(OpenDiskViewPayload payload, IPayloadContext context) {
            ClientPayloadRouter.route(payload, context);
        }
    }

    /** A page of a granted image. */
    public record DiskPageRequestPayload(String imageId, int page) implements CustomPacketPayload {
        public static final Type<DiskPageRequestPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "disk_page_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DiskPageRequestPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, DiskPageRequestPayload::imageId,
                        ByteBufCodecs.VAR_INT, DiskPageRequestPayload::page,
                        DiskPageRequestPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(DiskPageRequestPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                if (player == null || !DiskAccess.allowed(player.getUUID(), payload.imageId())) {
                    return;
                }
                try {
                    java.util.UUID uuid = java.util.UUID.fromString(payload.imageId());
                    int pages = (int) Math.max(1L, DiskStore.sizeOf(uuid.toString()) / DiskStore.PAGE_SIZE);
                    int page = Math.max(0, Math.min(pages, payload.page()));
                    try (DiskStore store = DiskStore.open(uuid, (page + 1) * DiskStore.PAGE_SIZE)) {
                        byte[] data = store.readPage(page);
                        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                                (net.minecraft.server.level.ServerPlayer) player,
                                new DiskPagePayload(payload.imageId(), page, data));
                    }
                } catch (IllegalArgumentException | IOException e) {
                    // A bad identifier is simply not answered; the panel keeps what it had.
                }
            });
        }
    }

    /** One page heading back to the viewer. */
    public record DiskPagePayload(String imageId, int page, byte[] data) implements CustomPacketPayload {
        public static final Type<DiskPagePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "disk_page"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DiskPagePayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, DiskPagePayload::imageId,
                        ByteBufCodecs.VAR_INT, DiskPagePayload::page,
                        ByteBufCodecs.byteArray(DiskStore.PAGE_SIZE), DiskPagePayload::data,
                        DiskPagePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(DiskPagePayload payload, IPayloadContext context) {
            ClientPayloadRouter.route(payload, context);
        }
    }

    /** The wheel asks the server to step the held wrench to its next mode. */
    public record CycleWrenchModePayload() implements CustomPacketPayload {
        public static final Type<CycleWrenchModePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "cycle_wrench_mode"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CycleWrenchModePayload> STREAM_CODEC =
                StreamCodec.unit(new CycleWrenchModePayload());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(CycleWrenchModePayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                if (player == null) {
                    return;
                }
                ItemStack held = player.getMainHandItem();
                if (!(held.getItem() instanceof WrenchItem)) {
                    return;
                }
                WrenchMode mode = WrenchItem.nextMode(held);
                player.displayClientMessage(Component.translatable("message.logicblock.wrench_mode",
                        Component.translatable(mode.labelKey())), true);
            });
        }
    }

    /**
     * Which controller this client is laying a link from, or nothing once the link ends. Only the one player
     * drawing lines cares, so it goes to that player alone.
     */
    public record LinkStatePayload(java.util.Optional<net.minecraft.core.BlockPos> anchor)
            implements CustomPacketPayload {
        public static final Type<LinkStatePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "link_state"));
        // A plain ByteBuf codec, which the registrar accepts for any buffer it writes into.
        public static final StreamCodec<io.netty.buffer.ByteBuf, LinkStatePayload> STREAM_CODEC =
                ByteBufCodecs.optional(net.minecraft.core.BlockPos.STREAM_CODEC)
                        .map(LinkStatePayload::new, LinkStatePayload::anchor);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(LinkStatePayload payload, IPayloadContext context) {
            ClientPayloadRouter.route(payload, context);
        }
    }

    /** Opens a design as a picture, with nothing editable in it. */
    public record OpenCircuitViewPayload(String uuid, String json) implements CustomPacketPayload {
        public static final Type<OpenCircuitViewPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "open_circuit_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenCircuitViewPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, OpenCircuitViewPayload::uuid,
                        ByteBufCodecs.STRING_UTF8, OpenCircuitViewPayload::json,
                        OpenCircuitViewPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(OpenCircuitViewPayload payload, IPayloadContext context) {
            ClientPayloadRouter.route(payload, context);
        }
    }

    /** Closing a viewer takes the read grant back, so it cannot be reused after the fact. */
    public record ViewClosedPayload(String imageId) implements CustomPacketPayload {
        public static final Type<ViewClosedPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "view_closed"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ViewClosedPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, ViewClosedPayload::imageId,
                        ViewClosedPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(ViewClosedPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                if (player != null) {
                    DiskAccess.revoke(player.getUUID(), payload.imageId());
                }
            });
        }
    }

    /**
     * Asks an output controller for one hex page of a source it advertised. The controller answers
     * only for sources its own scan found, so browsing cannot be aimed at a drive it is not wired to.
     */
    public record SourcePeekRequestPayload(net.minecraft.core.BlockPos controller, String source,
            long start) implements CustomPacketPayload {
        public static final Type<SourcePeekRequestPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "source_peek"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SourcePeekRequestPayload> STREAM_CODEC =
                StreamCodec.composite(net.minecraft.core.BlockPos.STREAM_CODEC,
                        SourcePeekRequestPayload::controller,
                        ByteBufCodecs.STRING_UTF8, SourcePeekRequestPayload::source,
                        ByteBufCodecs.VAR_LONG, SourcePeekRequestPayload::start,
                        SourcePeekRequestPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(SourcePeekRequestPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                if (player == null || player.blockPosition().distSqr(payload.controller()) > 64.0D) {
                    return;
                }
                if (!(player.level().getBlockEntity(payload.controller())
                        instanceof OutputControllerBlockEntity output)) {
                    return;
                }
                byte[] data = output.peek(ResourceSource.parse(payload.source()), payload.start());
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                        (net.minecraft.server.level.ServerPlayer) player,
                        new SourcePeekPayload(payload.controller(), payload.source(), payload.start(), data));
            });
        }
    }

    /** The window the picker asked for. */
    public record SourcePeekPayload(net.minecraft.core.BlockPos controller, String source, long start,
            byte[] data) implements CustomPacketPayload {
        public static final Type<SourcePeekPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "source_window"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SourcePeekPayload> STREAM_CODEC =
                StreamCodec.composite(net.minecraft.core.BlockPos.STREAM_CODEC,
                        SourcePeekPayload::controller,
                        ByteBufCodecs.STRING_UTF8, SourcePeekPayload::source,
                        ByteBufCodecs.VAR_LONG, SourcePeekPayload::start,
                        ByteBufCodecs.byteArray(HexView.PAGE_BYTES), SourcePeekPayload::data,
                        SourcePeekPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(SourcePeekPayload payload, IPayloadContext context) {
            ClientPayloadRouter.route(payload, context);
        }
    }

    /**
     * Commits the boxed range: the identifier, the start and end the operator dragged over the hex
     * view, and the byte order. The controller rechecks all of it against its own scan.
     */
    public record BindSourcePayload(net.minecraft.core.BlockPos controller, String source)
            implements CustomPacketPayload {
        public static final Type<BindSourcePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "bind_source"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BindSourcePayload> STREAM_CODEC =
                StreamCodec.composite(net.minecraft.core.BlockPos.STREAM_CODEC,
                        BindSourcePayload::controller,
                        ByteBufCodecs.STRING_UTF8, BindSourcePayload::source,
                        BindSourcePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(BindSourcePayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                Player player = context.player();
                if (player == null || player.blockPosition().distSqr(payload.controller()) > 64.0D) {
                    return;
                }
                if (player.level().getBlockEntity(payload.controller())
                        instanceof OutputControllerBlockEntity output) {
                    output.bindResource(ResourceSource.parse(payload.source()));
                    if (output.attachScreens() >= 2) {
                        LogicBlockMod.STORAGE_EVENT.get().fire(player, StorageEventTrigger.SCREEN_WALL);
                    }
                }
            });
        }
    }
}
