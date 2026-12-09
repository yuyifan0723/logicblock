package com.logicblock;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.minecraft.world.item.crafting.RecipeSerializer;

/**
 * Reaches the optional Create compat layer from the core mod without the core mod depending on Create.
 *
 * Two independent things have to line up before anything is attempted: Create has to be installed, and
 * this build has to have been compiled with {@code libs/create-*.jar} present, which is what adds
 * {@code src/compat/java} to the source set (see build.gradle). Either one missing leaves the other alone:
 * the classes are never loaded, so nothing here can fail with a missing Create class.
 */
public final class CreateHooks {
    private static final String COMPAT_CLASS = "com.logicblock.CreateCompat";

    private CreateHooks() {
    }

    /** Call before the recipe serializers finish registering, since compat adds one of its own. */
    public static void init(IEventBus modEventBus, DeferredRegister<RecipeSerializer<?>> serializers) {
        if (!ModList.get().isLoaded("create")) {
            return;
        }
        try {
            Class<?> compat = Class.forName(COMPAT_CLASS);
            compat.getMethod("register", IEventBus.class, DeferredRegister.class)
                    .invoke(null, modEventBus, serializers);
            LogicBlockMod.LOGGER.info("Create found: millstone grinding and display linker text enabled");
        } catch (ClassNotFoundException missing) {
            LogicBlockMod.LOGGER.warn("Create is installed but this Logic Block build was compiled without the compat "
                    + "layer, so crystals cannot be ground and its text cannot be linked");
        } catch (ReflectiveOperationException | LinkageError broken) {
            LogicBlockMod.LOGGER.warn("Create compat layer failed to start", broken);
        }
    }
}
