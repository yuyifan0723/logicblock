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
 * Operator knobs from the design document. Everything but the guide changes global state, so each group
 * that does requires an operator, and the storage elements read the values when they are created. The guide
 * is readable by anyone, because it is the tutorial entry the design leaves to this mod until a Ponder
 * style one exists.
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
                .then(Commands.literal("guide").executes(ModCommands::guide))
                .then(Commands.literal("cable").requires(ModCommands::operator)
                        .then(Commands.literal("loss")
                                .then(Commands.argument("blocksPerPoint", IntegerArgumentType.integer(1, 64))
                                        .executes(context -> set(context,
                                                IntegerArgumentType.getInteger(context, "blocksPerPoint"),
                                                value -> {
                                                    CableSettings.setBlocksPerLossPoint(value);
                                                    return "message.logicblock.set_cable_loss";
                                                })))))
                .then(Commands.literal("storage").requires(ModCommands::operator)
                        .then(Commands.literal("registerCapacity")
                                .then(Commands.argument("bits", IntegerArgumentType.integer(64, 65536))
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
                .then(Commands.literal("disk").requires(ModCommands::operator)
                        .then(Commands.literal("list").executes(ModCommands::listDisks))
                        .then(Commands.literal("info")
                                .then(Commands.argument("uuid", StringArgumentType.word())
                                        .suggests(ModCommands::suggestDisks)
                                        .executes(ModCommands::diskInfo)))
                        .then(Commands.literal("view")
                                .then(Commands.argument("uuid", StringArgumentType.word())
                                        .suggests(ModCommands::suggestDisks)
                                        .executes(ModCommands::viewDisk)))
                        .then(Commands.literal("unused")
                                .then(Commands.argument("days", IntegerArgumentType.integer(1, 3650))
                                        .executes(ModCommands::unusedDisks)))
                        .then(Commands.literal("delete")
                                .then(Commands.argument("uuid", StringArgumentType.word())
                                        .suggests(ModCommands::suggestDisks)
                                        .executes(ModCommands::deleteDisk))))
                .then(Commands.literal("computer").requires(ModCommands::operator)
                        .then(Commands.literal("program").executes(ModCommands::computerProgram))
                        .then(Commands.literal("run")
                                .then(Commands.argument("uuid", StringArgumentType.word())
                                        .executes(ModCommands::computerRun))))
                .then(Commands.literal("chip").requires(ModCommands::operator)
                        .then(Commands.literal("list").executes(ModCommands::listChips))
                        .then(Commands.literal("info")
                                .then(Commands.argument("uuid", StringArgumentType.string())
                                        .suggests(ModCommands::suggestChips)
                                        .executes(ModCommands::chipInfo)))
                        .then(Commands.literal("view")
                                .then(Commands.argument("name", StringArgumentType.string())
                                        .suggests(ModCommands::suggestChips)
                                        .executes(ModCommands::viewChip)))
                        .then(Commands.literal("unused")
                                .then(Commands.argument("days", IntegerArgumentType.integer(1, 3650))
                                        .executes(ModCommands::unusedChips)))
                        .then(Commands.literal("delete")
                                .then(Commands.argument("uuid", StringArgumentType.string())
                                        .suggests(ModCommands::suggestChips)
                                        .executes(ModCommands::deleteChip)))));
    }

    private static boolean operator(CommandSourceStack source) {
        return source.hasPermission(2);
    }

    /**
     * The progression, read out as one chat line per stage. Nothing here is written by hand twice: the stage
     * sentences live in the language files and the items come from the registry, so a rename shows up as a
     * missing name in the guide test instead of a stale sentence in chat.
     */
    private static int guide(CommandContext<CommandSourceStack> context) {
        context.getSource().sendSystemMessage(Component.translatable("message.logicblock.guide_header"));
        for (PlayerGuide.Stage stage : PlayerGuide.stages()) {
            context.getSource().sendSystemMessage(PlayerGuide.line(stage));
        }
        context.getSource().sendSystemMessage(Component.translatable("message.logicblock.guide_footer"));
        return 1;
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
            context.getSource().sendSystemMessage(chipRow(entry, "chip info"));
        }
        return entries.size();
    }

    private static int chipInfo(CommandContext<CommandSourceStack> context) {
        ChipRegistry.load();
        String uuid = StringArgumentType.getString(context, "uuid");
        ChipRegistry.Entry entry = ChipRegistry.resolve(uuid);
        if (entry == null) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.chip_missing", uuid));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable("message.logicblock.chip_info",
                entry.uuid(), entry.name(), entry.dimension(), entry.x(), entry.y(), entry.z(),
                entry.nodes(), entry.wires(), ageSeconds(entry.lastUsed())), false);
        return 1;
    }

    private static int deleteChip(CommandContext<CommandSourceStack> context) {
        ChipRegistry.load();
        String uuid = StringArgumentType.getString(context, "uuid");
        ChipRegistry.Entry entry = ChipRegistry.resolve(uuid);
        if (entry == null || !ChipRegistry.forget(entry.uuid())) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.chip_missing", uuid));
            return 0;
        }
        ChipRegistry.flush();
        context.getSource().sendSuccess(() -> Component.translatable("message.logicblock.chip_deleted",
                entry.uuid()), true);
        LogicBlockMod.LOGGER.info("Chip {} forgotten by {}", entry.uuid(), context.getSource().getTextName());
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
            // A cleanup list is one click away from the delete, which is what the design asks for.
            context.getSource().sendSystemMessage(chipRow(entry, "chip delete"));
        }
        return stale.size();
    }

    /** One listing row: a cleanup list offers the delete, a browse list offers the look. */
    static Component chipRow(ChipRegistry.Entry entry, String subcommand) {
        return Component.translatable("message.logicblock.chip_row",
                clickable(entry.uuid(), subcommand), chipName(entry, subcommand), entry.dimension(),
                entry.nodes(), entry.wires(), entry.lastUsed());
    }

    private static Component chipName(ChipRegistry.Entry entry, String subcommand) {
        String name = entry.name();
        return name == null || name.isBlank() ? Component.literal(String.valueOf(name))
                : clickable(name, subcommand);
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions>
            suggestChips(CommandContext<CommandSourceStack> context,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        ChipRegistry.load();
        String rest = builder.getRemaining().toLowerCase(java.util.Locale.ROOT);
        for (ChipRegistry.Entry entry : ChipRegistry.all()) {
            if (entry.uuid().toLowerCase(java.util.Locale.ROOT).startsWith(rest)) {
                builder.suggest(entry.uuid());
            }
            // The design says a name is as good an address as the identifier, so Tab has to offer it too.
            String name = entry.name();
            if (name != null && !name.isBlank()
                    && name.toLowerCase(java.util.Locale.ROOT).startsWith(rest)) {
                builder.suggest(asArgument(name));
            }
        }
        return builder.buildFuture();
    }

    /** Quoted only when the word would not survive being typed as a single argument. */
    private static String asArgument(String text) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isLetterOrDigit(ch) && ch != '_' && ch != '-' && ch != '.' && ch != '+') {
                return "\"" + text.replace("\"", "") + "\"";
            }
        }
        return text;
    }


    /** Images nobody has opened for a while, oldest first. */
    private static int unusedDisks(CommandContext<CommandSourceStack> context) {
        int days = IntegerArgumentType.getInteger(context, "days");
        long cutoff = System.currentTimeMillis() - (long) days * 86400000L;
        try {
            java.util.List<String> stale = new java.util.ArrayList<>();
            for (String id : DiskStore.installedIds()) {
                if (DiskStore.lastAccessed(id) <= cutoff) {
                    stale.add(id);
                }
            }
            stale.sort(java.util.Comparator.comparingLong(DiskStore::lastAccessed));
            context.getSource().sendSuccess(
                    () -> Component.translatable("message.logicblock.disk_unused", stale.size(), days), false);
            for (String id : stale) {
                context.getSource().sendSystemMessage(Component.translatable("message.logicblock.disk_row",
                        clickable(id, "disk delete"), DiskStore.sizeOf(id), DiskStore.PAGE_SIZE));
            }
            return stale.size();
        } catch (IOException e) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.disk_io",
                    String.valueOf(e.getMessage())));
            return 0;
        }
    }

    /** Opens the hex panel on an image the operator holds no item for. */
    private static int viewDisk(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "uuid");
        try {
            long size = DiskStore.sizeOf(id);
            if (size < 0L) {
                context.getSource().sendFailure(Component.translatable("message.logicblock.disk_missing", id));
                return 0;
            }
            net.minecraft.server.level.ServerPlayer player = context.getSource().getPlayer();
            if (player == null) {
                context.getSource().sendFailure(Component.translatable("message.logicblock.needs_player"));
                return 0;
            }
            // The image may only be read by the player who asked, until they close the panel.
            ModNetwork.DiskAccess.grant(player.getUUID(), id);
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                    new ModNetwork.OpenDiskViewPayload(id, size));
            context.getSource().sendSuccess(
                    () -> Component.translatable("message.logicblock.disk_opened", id), false);
            return 1;
        } catch (IOException e) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.disk_io",
                    String.valueOf(e.getMessage())));
            return 0;
        }
    }

    /** Opens a design as a picture of its circuit, with nothing in it to edit. */
    private static int viewChip(CommandContext<CommandSourceStack> context) {
        String token = StringArgumentType.getString(context, "name");
        ChipRegistry.Entry entry = ChipRegistry.resolve(token);
        if (entry == null) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.chip_ambiguous", token));
            return 0;
        }
        net.minecraft.server.level.ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.needs_player"));
            return 0;
        }
        // The diagram comes from the saved design, since the placed block may sit in a dead chunk.
        String json = CircuitFiles.readDesign(entry.uuid(), entry.name());
        if (json == null) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.chip_no_file",
                    entry.uuid()));
            return 0;
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new ModNetwork.OpenCircuitViewPayload(entry.uuid(), json));
        context.getSource().sendSuccess(() -> Component.translatable("message.logicblock.chip_opened",
                entry.uuid(), entry.name()), false);
        return 1;
    }
    private static long ageSeconds(long timestamp) {
        return Math.max(0L, (System.currentTimeMillis() - timestamp) / 1000L);
    }
    private static Component clickable(String id, String subcommand) {
        return Component.literal(id).withStyle(style -> style
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                        net.minecraft.network.chat.ClickEvent.Action.SUGGEST_COMMAND,
                        "/logicblock " + subcommand + " " + asArgument(id)))
                .withColor(net.minecraft.ChatFormatting.AQUA));
    }

    private static int set(CommandContext<CommandSourceStack> context, int value, java.util.function.IntFunction<String> apply) {
        String key = apply.apply(value);
        context.getSource().sendSuccess(() -> Component.translatable(key, value), true);
        // Show what the server is actually holding, so the operator can see the knob bite.
        context.getSource().sendSystemMessage(Component.literal(MemoryBudget.summary()));
        return 1;
    }

    /**
     * Print the trophy's test program as the hex bytes a player can type into the bank panel or upload
     * through a terminal, so the instruction set is something they can read off the server rather than
     * out of a source file.
     */
    private static int computerProgram(CommandContext<CommandSourceStack> context) {
        byte[] demo = AssemblyMachine.testProgram();
        StringBuilder text = new StringBuilder();
        for (byte value : demo) {
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(String.format("%02X", value));
        }
        context.getSource().sendSuccess(() -> Component.translatable("message.logicblock.computer_program",
                demo.length, text.toString(), AssemblyMachine.DATA_START,
                AssemblyMachine.testProgramAnswer()), false);
        return demo.length;
    }

    /**
     * Run whatever a player stored as a program at the start of a memory image. Nothing is emulated from
     * the operator's side: the bytes have to be in the player's own memory, which is the part the design
     * is actually about, and only a program that halts with the right answer earns the trophy.
     */
    private static int computerRun(CommandContext<CommandSourceStack> context) {
        String token = StringArgumentType.getString(context, "uuid");
        net.minecraft.world.entity.player.Player player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.needs_player"));
            return 0;
        }
        java.util.UUID store;
        try {
            store = java.util.UUID.fromString(token);
        } catch (IllegalArgumentException malformed) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.chip_missing", token));
            return 0;
        }
        byte[] region = new byte[AssemblyMachine.MEMORY_BYTES];
        int written = 0;
        try (MemoryStore memory = MemoryStore.open(store, MemoryBankBlockEntity.MAX_ADDRESS_SPACE)) {
            for (int index = 0; index < region.length; index++) {
                int value = memory.readByte(index);
                region[index] = (byte) value;
                if (value > 0) {
                    written = index + 1;
                }
            }
        } catch (IOException | IllegalArgumentException missing) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.disk_missing", token));
            return 0;
        }
        if (region[0] == 0 && region[1] == 0 && region[2] == 0) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.computer_empty"));
            return 0;
        }
        AssemblyMachine machine = AssemblyMachine.run(region);
        if (!machine.halted()) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.computer_fault",
                    AssemblyMachine.MAX_STEPS));
            return 0;
        }
        int answer = machine.at(AssemblyMachine.DATA_START);
        int programBytes = written;
        context.getSource().sendSuccess(() -> Component.translatable("message.logicblock.computer_result",
                programBytes, machine.steps(), machine.registerValue(0), answer), true);
        if (answer != AssemblyMachine.testProgramAnswer()) {
            context.getSource().sendFailure(Component.translatable("message.logicblock.computer_wrong",
                    AssemblyMachine.testProgramAnswer()));
            return 2;
        }
        LogicBlockMod.STORAGE_EVENT.get().fire(player, StorageEventTrigger.RUN_ASSEMBLY);
        return 1;
    }

}
