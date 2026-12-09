package com.logicblock;

import net.minecraft.network.RegistryFriendlyByteBuf;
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
                CircuitDef circuit = parse(payload.json());
                Player player = context.player();
                if (circuit == null || player == null) {
                    return;
                }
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
                CircuitDef circuit = parse(payload.json());
                Player player = context.player();
                if (circuit == null || player == null) {
                    return;
                }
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
                if (!(player.level().getBlockEntity(payload.pos()) instanceof KeyboardBlockEntity keyboard)) {
                    return;
                }
                if (payload.release()) {
                    keyboard.release();
                } else {
                    keyboard.press(payload.code());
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
}
