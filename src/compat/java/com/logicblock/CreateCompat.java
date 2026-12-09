package com.logicblock;

import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.api.registry.CreateBuiltInRegistries;

import net.minecraft.world.item.crafting.RecipeSerializer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * The only place in this mod that names a Create class. It is compiled only when the Create jar is in
 * {@code libs/} and it is reached only from {@link CreateHooks}, so a release build made without that jar
 * carries none of these references and still loads for players who have Create installed but no compat
 * layer compiled in.
 */
public final class CreateCompat {
    private static final DeferredRegister<DisplaySource> DISPLAY_SOURCES =
            DeferredRegister.create(CreateBuiltInRegistries.DISPLAY_SOURCE.key(), LogicBlockMod.MODID);

    public static final DeferredHolder<DisplaySource, CrystalDisplaySource> DECODED_TEXT =
            DISPLAY_SOURCES.register("decoded_text", CrystalDisplaySource::new);

    private static boolean attached;

    private CreateCompat() {
    }

    public static void register(IEventBus modEventBus, DeferredRegister<RecipeSerializer<?>> serializers) {
        serializers.register("milling_period", MillstoneCrystalRecipe.Serializer::new);
        DISPLAY_SOURCES.register(modEventBus);
        modEventBus.addListener(CreateCompat::onRegisterEvent);
    }

    /**
     * The block entity mapping has to wait for the source to exist in its registry, and Create fires a
     * completion event per registry batch, so the work is done once against the first one that carries it.
     */
    private static void onRegisterEvent(RegisterEvent event) {
        if (attached || !event.getRegistryKey().equals(CreateBuiltInRegistries.DISPLAY_SOURCE.key())) {
            return;
        }
        attached = true;
        DisplaySource.BY_BLOCK_ENTITY.add(LogicBlockMod.OUTPUT_CONTROLLER_ENTITY.get(), DECODED_TEXT.get());
    }
}
