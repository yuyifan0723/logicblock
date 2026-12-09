package com.logicblock;

import java.io.IOException;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Operator knobs from the design document. Everything here is global state, so the commands
 * require an operator, and the storage elements read the values when they are created.
 */
@EventBusSubscriber(modid = LogicBlockMod.MODID)
public final class ModCommands {
    private ModCommands() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("logicblock")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("cable")
                        .then(Commands.literal("loss")
                                .then(Commands.argument("blocksPerPoint", IntegerArgumentType.integer(1, 64))
                                        .executes(context -> set(context,
                                                IntegerArgumentType.getInteger(context, "blocksPerPoint"),
                                                (value) -> {
                                                    CableSettings.setBlocksPerLossPoint(value);
                                                    return "message.logicblock.set_cable_loss";
                                                })))))
                .then(Commands.literal("storage")
                        .then(Commands.literal("registerCapacity")
                                .then(Commands.argument("bits", IntegerArgumentType.integer(64, 2048))
                                        .executes(context -> set(context, IntegerArgumentType.getInteger(context, "bits"),
                                                value -> {
                                                    StorageSettings.setRegisterCapacityBits(value);
                                                    return "message.logicblock.set_register_capacity";
                                                }))))
                        .then(Commands.literal("stickSize")
                                .then(Commands.argument("kb", IntegerArgumentType.integer(1, 4096))
                                        .executes(context -> set(context, IntegerArgumentType.getInteger(context, "kb"),
                                                value -> {
                                                    StorageSettings.setStickSizeKb(value);
                                                    return "message.logicblock.set_stick_size";
                                                }))))
                        .then(Commands.literal("diskSize")
                                .then(Commands.argument("mb", IntegerArgumentType.integer(1, 256))
                                        .executes(context -> set(context, IntegerArgumentType.getInteger(context, "mb"),
                                                value -> {
                                                    StorageSettings.setDiskSizeMb(value);
                                                    return "message.logicblock.set_disk_size";
                                                }))))
                        .then(Commands.literal("heapMemory")
                                .then(Commands.argument("mb", IntegerArgumentType.integer(1, 1024))
                                        .executes(context -> set(context, IntegerArgumentType.getInteger(context, "mb"),
                                                value -> {
                                                    StorageSettings.setMaxHeapMemoryMb(value);
                                                    return "message.logicblock.set_heap_memory";
                                                }))))
                        .then(Commands.literal("virtualMemory")
                                .then(Commands.argument("mb", IntegerArgumentType.integer(1, 4096))
                                        .executes(context -> set(context, IntegerArgumentType.getInteger(context, "mb"),
                                                value -> {
                                                    StorageSettings.setMaxVirtualMemoryMb(value);
                                                    return "message.logicblock.set_virtual_memory";
                                                }))))
                        .then(Commands.literal("terminalUpload")
                                .then(Commands.argument("mb", IntegerArgumentType.integer(1, 1024))
                                        .executes(context -> set(context, IntegerArgumentType.getInteger(context, "mb"),
                                                value -> {
                                                    StorageSettings.setTerminalUploadMb(value);
                                                    return "message.logicblock.set_terminal_limit";
                                                })))))
                .then(Commands.literal("chip")
                        .then(Commands.literal("list").executes(ModCommands::listChips))
                        .then(Commands.literal("info")
                                .then(Commands.argument("uuid", StringArgumentType.word())
                                        .suggests(ModCommands::suggestChips)
                                        .executes(ModCommands::chipInfo)))
                        .then(Commands.literal("delete")
                                .then(Commands.argument("uuid", StringArgumentType.word())
                                        .suggests(ModCommands::suggestChips)
                                        .executes(ModCommands::deleteChip)))
                        .then(Commands.literal("unused")
                                .then(Commands.argument("days", IntegerArgumentType.integer(1, 3650))
                                        .executes(ModCommands::unusedChips))))
                .then(Commands.literal("disk")
                        .then(Commands.literal("list").executes(ModCommands::listDisks))
                        .then(Commands.literal("info")
                                .then(Commands.argument("uuid", StringArgumentType.word())
                                        .suggests(ModCommands::suggestDisks)
                                        .executes(ModCommands::diskInfo)))
                        .then(Commands.literal("delete")
                                .then(Commands.argument("uuid", StringArgumentType.word())
                                        .suggests(ModCommands::suggestDisks)
                                        .executes(ModCommands::deleteDisk)))));
    }

    /** Every disk image on the drive, one clickable line each. */
    private static int listDisks(CommandContext<CommandSourceStack> context) {
        try {
            java.util.List<String> ids = DiskStore.installedIds();
            long counted = 0L;
            for (String id : ids) {
                counted += Math.max(0L, DiskStore.sizeOf(id));
            }
            final long total = counted;
            context.getSource().sendSuccess(
                    () -> Component.translatable("message.logicblock.disk_list", ids.size(), total), false);
            int shown = 0;
            for (String id : ids) {
                if (shown++ >= 40) {
                    context.getSource().sendSystemMessage(
                            Component.translatable("message.logicblock.disk_more", ids.size() - shown + 1));
                    break;
                }
                long size = DiskStore.sizeOf(id);
                context.getSource().sendSystemMessage(Component.translatable("message.logicblock.disk_row",
                        clickable(id, "disk info"), size, DiskStore.PAGE_SIZE));
            }
            return ids.size();
        } catch (IOException e) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.disk_io",
                    String.valueOf(e.getMessage())));
            return 0;
        }
    }

    private static int diskInfo(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "uuid");
        try {
            long size = DiskStore.sizeOf(id);
            if (size < 0L) {
                context.getSource().sendFailure(Component.translatable("message.logicblock.disk_missing", id));
                return 0;
            }
            context.getSource().sendSuccess(() -> Component.translatable("message.logicblock.disk_info",
                    id, size, size / DiskStore.PAGE_SIZE), false);
            return 1;
        } catch (IOException e) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.disk_io",
                    String.valueOf(e.getMessage())));
            return 0;
        }
    }

    private static int deleteDisk(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "uuid");
        try {
            if (!DiskStore.deleteImage(id)) {
                context.getSource().sendFailure(Component.translatable("message.logicblock.disk_missing", id));
                return 0;
            }
            // An operator asked for this by identifier, so say what happened and log it.
            context.getSource().sendSuccess(() -> Component.translatable("message.logicblock.disk_deleted", id), true);
            LogicBlockMod.LOGGER.info("Disk image {} deleted by {}", id, context.getSource().getTextName());
            return 1;
        } catch (IOException e) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.disk_io",
                    String.valueOf(e.getMessage())));
            return 0;
        }
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions>
            suggestDisks(CommandContext<CommandSourceStack> context,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        try {
            String rest = builder.getRemaining().toLowerCase(java.util.Locale.ROOT);
            for (String id : DiskStore.installedIds()) {
                if (id.toLowerCase(java.util.Locale.ROOT).startsWith(rest)) {
                    builder.suggest(id);
                }
            }
        } catch (java.io.IOException e) {
            // No listing is better than a wrong listing; completion just stays empty.
        }
        return builder.buildFuture();
    }


    /** Every programmed circuit the server remembers, oldest activity last. */
    private static int listChips(CommandContext<CommandSourceStack> context) {
        ChipRegistry.load();
        java.util.List<ChipRegistry.Entry> entries = ChipRegistry.all();
        context.getSource().sendSuccess(
                () -> Component.translatable("message.logicblock.chip_list", entries.size()), false);
        int shown = 0;
        for (ChipRegistry.Entry entry : entries) {
            if (shown++ >= 40) {
                context.getSource().sendSystemMessage(
                        Component.translatable("message.logicblock.chip_more", entries.size() - shown + 1));
                break;
            }
            context.getSource().sendSystemMessage(Component.translatable("message.logicblock.chip_row",
                    clickable(entry.uuid(), "chip info"), entry.name(), entry.dimension(),
                    entry.nodes(), entry.wires(), entry.lastUsed()));
        }
        return entries.size();
    }

    private static int chipInfo(CommandContext<CommandSourceStack> context) {
        ChipRegistry.load();
        String uuid = StringArgumentType.getString(context, "uuid");
        ChipRegistry.Entry entry = ChipRegistry.find(uuid);
        if (entry == null) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.chip_missing", uuid));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable("message.logicblock.chip_info",
                uuid, entry.name(), entry.dimension(), entry.x(), entry.y(), entry.z(),
                entry.nodes(), entry.wires(), ageSeconds(entry.lastUsed())), false);
        return 1;
    }

    private static int deleteChip(CommandContext<CommandSourceStack> context) {
        ChipRegistry.load();
        String uuid = StringArgumentType.getString(context, "uuid");
        if (!ChipRegistry.forget(uuid)) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.chip_missing", uuid));
            return 0;
        }
        ChipRegistry.flush();
        context.getSource().sendSuccess(() -> Component.translatable("message.logicblock.chip_deleted", uuid), true);
        LogicBlockMod.LOGGER.info("Chip {} forgotten by {}", uuid, context.getSource().getTextName());
        return 1;
    }

    /** Designs nobody has touched for a while, which is what a cleanup pass needs. */
    private static int unusedChips(CommandContext<CommandSourceStack> context) {
        ChipRegistry.load();
        int days = IntegerArgumentType.getInteger(context, "days");
        java.util.List<ChipRegistry.Entry> stale = ChipRegistry.unusedFor(days);
        context.getSource().sendSuccess(
                () -> Component.translatable("message.logicblock.chip_unused", stale.size(), days), false);
        for (ChipRegistry.Entry entry : stale) {
            context.getSource().sendSystemMessage(Component.translatable("message.logicblock.chip_row",
                    clickable(entry.uuid(), "chip info"), entry.name(), entry.dimension(),
                    entry.nodes(), entry.wires(), entry.lastUsed()));
        }
        return stale.size();
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions>
            suggestChips(CommandContext<CommandSourceStack> context,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        ChipRegistry.load();
        String rest = builder.getRemaining().toLowerCase(java.util.Locale.ROOT);
        for (String uuid : ChipRegistry.uuids()) {
            if (uuid.toLowerCase(java.util.Locale.ROOT).startsWith(rest)) {
                builder.suggest(uuid);
            }
        }
        return builder.buildFuture();
    }

    private static long ageSeconds(long timestamp) {
        return Math.max(0L, (System.currentTimeMillis() - timestamp) / 1000L);
    }
    private static Component clickable(String id, String subcommand) {
        return Component.literal(id).withStyle(style -> style
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                        net.minecraft.network.chat.ClickEvent.Action.SUGGEST_COMMAND,
                        "/logicblock " + subcommand + " " + id))
                .withColor(net.minecraft.ChatFormatting.AQUA));
    }

    private static int set(CommandContext<CommandSourceStack> context, int value, java.util.function.IntFunction<String> apply) {
        String key = apply.apply(value);
        context.getSource().sendSuccess(() -> Component.translatable(key, value), true);
        return 1;
    }
}
