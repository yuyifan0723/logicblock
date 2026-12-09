package com.logicblock;

import java.util.List;

import com.simibubi.create.api.behaviour.display.DisplaySource;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * These legs only exist in a build compiled against Create, and they only assert anything when Create is
 * actually loaded, which is what {@code ./gradlew runGameTestServer -PwithCreate} gives. Together with the
 * Create-free suite the same three checks then hold from both sides of the gate.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class CreatePresentGameTests {

    /** The design's grinding table, driven through the recipe Create's millstone will actually reach. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    @SuppressWarnings("unchecked")
    public static void theMillstoneRecipeGrindsTheWayTheTableSays(GameTestHelper helper) {
        var loaded = net.neoforged.fml.ModList.get().isLoaded("create");
        var holder = helper.getLevel().getRecipeManager()
                .byKey(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "crystal_milling"));
        if (!loaded) {
            // Without Create the whole point is that the table is not there at all; the Create-free suite
            // checks the same thing, so this leg states it from the compiled-against-Create side too.
            helper.assertTrue(!holder.isPresent(), "the millstone table must stay gated without Create");
            helper.succeed();
            return;
        }
        helper.assertTrue(holder.isPresent(), "the millstone table must load with Create");
        if (!holder.isPresent()) {
            return;
        }
        Recipe<RecipeInput> recipe = (Recipe<RecipeInput>) holder.get().value();
        ItemStack blank = CrystalItem.withPeriod(CrystalItem.DEFAULT_PERIOD);
        RecipeInput grid = new SingleRecipeInput(blank);
        helper.assertTrue(recipe.matches(grid, helper.getLevel()),
                "a plain blank has to match the table the millstone reads");
        List<ItemStack> ground = ((com.simibubi.create.content.kinetics.millstone.MillingRecipe) recipe)
                .rollResults(RandomSource.create());
        helper.assertTrue(ground.size() == 1 && CrystalItem.getPeriod(ground.get(0))
                        == CrystalItem.DEFAULT_PERIOD - CrystalItem.GRIND_REDUCTION,
                "and grinding takes four ticks off, got "
                        + (ground.isEmpty() ? "nothing" : CrystalItem.getPeriod(ground.get(0))));

        ItemStack floor = CrystalItem.withPeriod(CrystalItem.MIN_PERIOD);
        helper.assertTrue(!recipe.matches(new SingleRecipeInput(floor), helper.getLevel()),
                "a blank already at the floor must not be offered to the millstone");
        helper.succeed();
    }

    /**
     * The path a turning millstone takes, driven from the outside: Create looks the recipe up by its own
     * milling type, casts what it finds to MillingRecipe, checks the match, reads the processing time and
     * rolls the results. A machine in a game test would additionally need a kinetic network, which is
     * Create's own tested code, so this stops exactly where Create's machinery begins.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 500)
    public static void createLooksUpAndRollsTheGrindingTable(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("create")) {
            helper.assertTrue(!helper.getLevel().getRecipeManager().byKey(
                            ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "crystal_milling")).isPresent(),
                    "without Create there is no table to look up");
            helper.succeed();
            return;
        }
        ItemStack fed = CrystalItem.withPeriod(256);
        var found = com.simibubi.create.AllRecipeTypes.MILLING
                .find(new SingleRecipeInput(fed), helper.getLevel());
        helper.assertTrue(found.isPresent(), "Create's milling lookup has to find our table");
        if (found.isEmpty()) {
            return;
        }
        // The millstone casts whatever it matched to MillingRecipe, so the recipe has to survive that cast;
        // a foreign implementation would throw here exactly as it does inside Create.
        Object value = found.get().value();
        helper.assertTrue(value instanceof com.simibubi.create.content.kinetics.millstone.MillingRecipe,
                "Create casts the matched recipe to MillingRecipe; ours has to be one, got "
                        + value.getClass().getName());
        com.simibubi.create.content.kinetics.millstone.MillingRecipe recipe =
                (com.simibubi.create.content.kinetics.millstone.MillingRecipe) value;
        helper.assertTrue(recipe.matches(new SingleRecipeInput(fed), helper.getLevel()),
                "and the millstone's own match must accept a blank");
        helper.assertTrue(recipe.getProcessingDuration() == 100,
                "with the processing time the table declares, got " + recipe.getProcessingDuration());
        List<ItemStack> ground = recipe.rollResults(RandomSource.create());
        helper.assertTrue(ground.size() == 1 && !ground.get(0).isEmpty()
                        && CrystalItem.getPeriod(ground.get(0)) == 252,
                "and rolling must take four ticks off, got "
                        + (ground.isEmpty() ? "nothing" : CrystalItem.getPeriod(ground.get(0))));
        helper.succeed();
    }

    /** The linker side: our source has to be the one Create finds for an output manager. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void theOutputManagerOffersCreateATextSource(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("create")) {
            helper.assertTrue(!BuiltInRegistries.RECIPE_SERIALIZER
                            .containsKey(ResourceLocation.parse("logicblock:milling_period")),
                    "and no compat serializer may register without Create");
            helper.succeed();
            return;
        }
        List<DisplaySource> sources = DisplaySource.BY_BLOCK_ENTITY
                .get(LogicBlockMod.OUTPUT_CONTROLLER_ENTITY.get());
        helper.assertTrue(sources != null && !sources.isEmpty(),
                "Create must find a display source for an output manager");
        if (sources == null || sources.isEmpty()) {
            return;
        }
        helper.assertTrue(sources.stream().anyMatch(source -> source instanceof CrystalDisplaySource),
                "and it has to be ours, found " + sources.size());
        // Both of these reach for Create's own registry id, which an addon source is not part of.
        helper.assertTrue(sources.get(0).getName() != null, "the source must name itself safely");
        helper.succeed();
    }
}
