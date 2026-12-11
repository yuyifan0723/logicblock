package com.logicblock;

import java.util.List;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * The route through the mod, in the order the machines start paying for themselves. The design defers the
 * tutorial to a Ponder style entry and says to self design it meanwhile, so this is that: a table of stages
 * that {@code /logicblock guide} reads out and a game test holds against the registries. The point of keeping
 * it as data rather than prose is that a stage naming an item that no longer exists fails a test instead of
 * sending a player looking for something that cannot be crafted.
 */
public final class PlayerGuide {
    /** One stage: the sentence shown for it, then the things a player reaches it with. */
    public record Stage(String key, String... items) {
    }

    private static final Stage[] STAGES = {
            new Stage("message.logicblock.guide.wiring",
                    "logicblock:cable_lossy_4", "logicblock:cable_lossless_1", "logicblock:cable_box",
                    "logicblock:signal_repeater"),
            new Stage("message.logicblock.guide.clock",
                    "logicblock:crystal_blank", "logicblock:glass_cutter", "logicblock:oscillator"),
            new Stage("message.logicblock.guide.storage",
                    "logicblock:ceramic_capacitor", "logicblock:memory_die", "logicblock:memory_stick",
                    "logicblock:memory_bank", "logicblock:shift_register", "logicblock:flash_cell",
                    "logicblock:storage_unit", "logicblock:solid_state_disk", "logicblock:disk_rack"),
            new Stage("message.logicblock.guide.output",
                    "logicblock:screen", "logicblock:output_controller", "logicblock:input_controller",
                    "logicblock:keyboard", "logicblock:mouse", "logicblock:terminal"),
            new Stage("message.logicblock.guide.wide",
                    "logicblock:cable_high_throughput", "logicblock:logic_circuit", "logicblock:logic_wrench",
                    "logicblock:microscope"),
    };

    private PlayerGuide() {
    }

    public static List<Stage> stages() {
        return List.of(STAGES);
    }

    /** The stage sentence with its items named after it, as one chat line. */
    public static Component line(Stage stage) {
        MutableComponent line = Component.translatable(stage.key());
        for (String id : stage.items()) {
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
            // Naming the id beats hiding the row: a player sees something is off rather than wondering
            // why a stage came out empty, and the gate that catches it is the test over these names.
            Component name = item == Items.AIR ? Component.literal(id) : item.getDescription();
            line = line.append(Component.literal(" · ").append(name));
        }
        return line;
    }
}
