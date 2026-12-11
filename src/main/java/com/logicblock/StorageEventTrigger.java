package com.logicblock;

import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.advancements.CriterionTrigger;
import net.minecraft.advancements.critereon.ContextAwarePredicate;
import net.minecraft.advancements.critereon.SimpleCriterionTrigger;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * One criterion trigger for the storage story, keyed by an event name instead of one class per
 * achievement: the events that deserve a trophy are things Minecraft has no vanilla trigger for,
 * namely crafting a disk out of the cheapest flash and quietly destroying one through wear.
 */
public class StorageEventTrigger extends SimpleCriterionTrigger<StorageEventTrigger.Instance> {
    public static final String CRAFT_CHEAP_DISK = "craft_cheap_disk";
    public static final String BREAK_DISK = "break_disk";
    public static final String RECOGNISE_PRESET = "recognise_preset";
    public static final String PROGRAM_MACHINE = "program_machine";
    public static final String UPLOAD_FILE = "upload_file";
    public static final String SCREEN_WALL = "screen_wall";
    public static final String RUN_ASSEMBLY = "run_assembly";

    private static final Codec<Instance> CODEC = RecordCodecBuilder.create(builder -> builder.group(
            ContextAwarePredicate.CODEC.optionalFieldOf("player").forGetter(Instance::player),
            Codec.STRING.fieldOf("event").forGetter(Instance::event))
            .apply(builder, Instance::new));

    private final ResourceLocation id;

    public StorageEventTrigger(ResourceLocation id) {
        this.id = id;
    }

    /** Advancement JSON names this trigger by its registry key. */
    public ResourceLocation id() {
        return id;
    }

    @Override
    public Codec<Instance> codec() {
        return CODEC;
    }

    public void fire(Player player, String event) {
        if (player instanceof ServerPlayer serverPlayer) {
            trigger(serverPlayer, instance -> instance.event().equals(event));
        }
    }

    public record Instance(Optional<ContextAwarePredicate> player, String event)
            implements SimpleCriterionTrigger.SimpleInstance {
    }
}
