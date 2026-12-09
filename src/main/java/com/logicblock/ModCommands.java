package com.logicblock;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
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
                                .then(Commands.argument("bits", IntegerArgumentType.integer(128, 1 << 20))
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
                                                }))))));
    }

    private static int set(CommandContext<CommandSourceStack> context, int value, java.util.function.IntFunction<String> apply) {
        String key = apply.apply(value);
        context.getSource().sendSuccess(() -> Component.translatable(key, value), true);
        return 1;
    }
}
