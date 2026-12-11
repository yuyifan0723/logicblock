package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The design document lists thirty three crafting tables and says exactly what each one yields. That is
 * a promise about behaviour, not about files, so this crafts them: the grid comes from the recipe's own
 * ingredients and the result has to be the item and the count the document names.
 *
 * A recipe file that parses happily produces the wrong thing, and the counts here are the interesting
 * part. Forty eight capacitors from three rows, eight cable boxes from four, four flash cells of a grade
 * that match the width of the cable they are built around: those numbers are what make the progression
 * playable rather than merely present.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class RecipeGameTests {
    private static final BlockPos HERE = new BlockPos(1, 1, 1);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theLossyCableLadderYieldsAsTheDocumentSays(GameTestHelper helper) {
        craft(helper, "cable_lossy_4", cable(CableType.LOSSY_4, 4));
        craft(helper, "cable_lossy_8", cable(CableType.LOSSY_8, 4));
        craft(helper, "cable_lossy_16", cable(CableType.LOSSY_16, 4));
        craft(helper, "cable_lossy_32", cable(CableType.LOSSY_32, 4));
        craft(helper, "cable_lossy_128", cable(CableType.LOSSY_128, 1));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theLosslessLadderAndTheWideBusAreCountedRight(GameTestHelper helper) {
        craft(helper, "cable_lossless_1", cable(CableType.LOSSLESS_1, 4));
        craft(helper, "cable_lossless_2", cable(CableType.LOSSLESS_2, 4));
        craft(helper, "cable_lossless_4", cable(CableType.LOSSLESS_4, 4));
        craft(helper, "cable_lossless_8", cable(CableType.LOSSLESS_8, 4));
        craft(helper, "cable_lossless_32", cable(CableType.LOSSLESS_32, 1));
        craft(helper, "cable_high_throughput",
                cable(CableType.HIGH_THROUGHPUT, 2));
        helper.succeed();
    }

    /**
     * The 128 bit bus carries a whole machine's worth of address space with no loss, and the design document
     * predates any thought about what that costs a survival world. It stays craftable, but not directly: the
     * core is a brewed liquid crystal, so the bus arrives with the display chain rather than with gold and
     * redstone, and one bench run yields two rather than eight.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theWideBusIsNotAFreeStandingCraft(GameTestHelper helper) {
        var holder = helper.getLevel().getRecipeManager().byKey(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        LogicBlockMod.MODID, "cable_high_throughput"));
        helper.assertTrue(holder.isPresent(), "the bus has to stay craftable in survival");
        boolean needsCrystal = false;
        for (var ingredient : ((Recipe<net.minecraft.world.item.crafting.CraftingInput>)
                holder.get().value()).getIngredients()) {
            if (ingredient.test(new ItemStack(LogicBlockMod.LIQUID_CRYSTAL_BOTTLE.get()))) {
                needsCrystal = true;
            }
        }
        helper.assertTrue(needsCrystal,
                "and it has to ask for the brewed crystal, so it cannot be made straight from ores");
        helper.assertTrue(holder.get().value().getResultItem(helper.getLevel().registryAccess()).getCount() <= 2,
                "with a yield small enough to matter, got "
                        + holder.get().value().getResultItem(helper.getLevel().registryAccess()).getCount());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theStorageFamilyMatchesItsDocumentedCounts(GameTestHelper helper) {
        craft(helper, "cable_box", new ItemStack(LogicBlockMod.CABLE_BOX_ITEM.get(), 8));
        craft(helper, "ceramic_capacitor", new ItemStack(LogicBlockMod.CERAMIC_CAPACITOR.get(), 48));
        craft(helper, "memory_die", new ItemStack(LogicBlockMod.MEMORY_DIE.get(), 1));
        craft(helper, "memory_stick", new ItemStack(LogicBlockMod.MEMORY_STICK.get(), 1));
        craft(helper, "memory_bank", new ItemStack(LogicBlockMod.MEMORY_BANK_ITEM.get(), 1));
        craft(helper, "shift_register", new ItemStack(LogicBlockMod.SHIFT_REGISTER_ITEM.get(), 1));
        craft(helper, "disk_rack", new ItemStack(LogicBlockMod.DISK_RACK_ITEM.get(), 1));
        craft(helper, "storage_unit", new ItemStack(LogicBlockMod.STORAGE_UNIT.get(), 1));
        craft(helper, "solid_state_disk", new ItemStack(LogicBlockMod.SOLID_STATE_DISK.get(), 1));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theInputOutputFamilyCraftsWhatTheTablesName(GameTestHelper helper) {
        craft(helper, "screen", new ItemStack(LogicBlockMod.SCREEN_ITEM.get(), 1));
        craft(helper, "keyboard", new ItemStack(LogicBlockMod.KEYBOARD_ITEM.get(), 1));
        craft(helper, "mouse", new ItemStack(LogicBlockMod.MOUSE_ITEM.get(), 1));
        craft(helper, "input_controller", new ItemStack(LogicBlockMod.INPUT_CONTROLLER_ITEM.get(), 1));
        craft(helper, "output_controller", new ItemStack(LogicBlockMod.OUTPUT_CONTROLLER_ITEM.get(), 1));
        craft(helper, "terminal", new ItemStack(LogicBlockMod.TERMINAL_ITEM.get(), 1));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theClockSignalAndToolTablesMatch(GameTestHelper helper) {
        craft(helper, "crystal_blank", new ItemStack(LogicBlockMod.CRYSTAL_BLANK.get(), 1));
        craft(helper, "oscillator", new ItemStack(LogicBlockMod.OSCILLATOR_ITEM.get(), 1));
        craft(helper, "glass_cutter", new ItemStack(LogicBlockMod.GLASS_CUTTER.get(), 1));
        craft(helper, "glittering_redstone_dust",
                new ItemStack(LogicBlockMod.GLITTERING_REDSTONE_DUST.get(), 2));
        craft(helper, "signal_repeater_from_boxes", new ItemStack(LogicBlockMod.REPEATER_ITEM.get(), 2));
        craft(helper, "signal_repeater_from_iron", new ItemStack(LogicBlockMod.REPEATER_ITEM.get(), 2));
        craft(helper, "microscope", new ItemStack(LogicBlockMod.MICROSCOPE.get(), 1));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theChipAndWrenchTablesMatch(GameTestHelper helper) {
        craft(helper, "logic_circuit", new ItemStack(LogicBlockMod.LOGIC_CIRCUIT.get(), 1));
        craft(helper, "chip_table", new ItemStack(LogicBlockMod.CHIP_TABLE_ITEM.get(), 1));
        craft(helper, "logic_wrench_left", new ItemStack(LogicBlockMod.LOGIC_WRENCH.get(), 1));
        craft(helper, "logic_wrench_right", new ItemStack(LogicBlockMod.LOGIC_WRENCH.get(), 1));
        helper.succeed();
    }

    /**
     * The document's table sixteen ties three things together: the width of the lossless cable decides
     * which grade comes out, how many cells one craft yields, and the grade is what the erase budget of
     * every disk built from them will be. None of that was asserted, and the recipe serializer both
     * flattened the count and left the grade off the cell entirely.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theFlashCellTablesChooseGradeAndCount(GameTestHelper helper) {
        FlashGrade[] byWidth = {FlashGrade.MLC, FlashGrade.SLC, FlashGrade.TLC, FlashGrade.QLC};
        int[] widths = {1, 2, 4, 8};
        for (int index = 0; index < widths.length; index++) {
            String id = "flash_cell_" + widths[index];
            ItemStack made = assembled(helper, id);
            if (made == null) {
                return;
            }
            helper.assertTrue(made.is(LogicBlockMod.FLASH_CELL.get()),
                    id + " must yield a flash cell, got "
                            + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(made.getItem()));
            helper.assertTrue(made.getCount() == widths[index],
                    id + " should yield " + widths[index] + " cells, got " + made.getCount());
            helper.assertTrue(FlashCellItem.getGrade(made) == byWidth[index],
                    id + " should be a " + byWidth[index].serializedName + " cell, got "
                            + FlashCellItem.getGrade(made).serializedName);
        }
        helper.succeed();
    }

    /** Tables eleven and twelve: two blanks add their periods, a cutter takes sixteen ticks off. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theCrystalTablesAddAndTrimThroughRecipes(GameTestHelper helper) {
        ItemStack merged = assembled(helper, "crystal_combine");
        ItemStack cut = assembled(helper, "crystal_cut");
        if (merged == null || cut == null) {
            return;
        }
        helper.assertTrue(merged.getCount() == 1 && cut.getCount() == 1,
                "one crystal in, one out, got " + merged.getCount() + " and " + cut.getCount());
        helper.assertTrue(CrystalItem.getPeriod(merged) == CrystalItem.DEFAULT_PERIOD * 2,
                "two untuned blanks should add up, got " + CrystalItem.getPeriod(merged));
        helper.assertTrue(CrystalItem.getPeriod(cut) == CrystalItem.DEFAULT_PERIOD
                        - CrystalItem.CUT_REDUCTION,
                "and a cutter should take sixteen ticks off, got " + CrystalItem.getPeriod(cut));
        helper.succeed();
    }

    /**
     * The goggled microscopes need Create's goggles to exist, so their recipes are gated on the mod being
     * loaded. A player without Create must not be shown a recipe they can never fill.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theGoggledRecipesStayHiddenWithoutCreate(GameTestHelper helper) {
        boolean create = net.neoforged.fml.ModList.get().isLoaded("create");
        var manager = helper.getLevel().getRecipeManager();
        for (String id : new String[] {"microscope_goggles", "microscope_aviation"}) {
            boolean loaded = manager.byKey(
                    ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, id)).isPresent();
            helper.assertTrue(loaded == create,
                    id + " must be present exactly when Create is, create=" + create + " loaded=" + loaded);
        }
        helper.succeed();
    }

    /**
     * The document caps what survival can reach at 128 bits on a lossy run and 32 bits on a lossless one.
     * A ladder that stops there has to be checked from both sides: the widths that exist, and that no
     * recipe hands out anything wider.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void survivalStopsAtTheDocumentedWidths(GameTestHelper helper) {
        java.util.Set<Integer> lossy = new java.util.TreeSet<>();
        java.util.Set<Integer> lossless = new java.util.TreeSet<>();
        for (CableType type : CableType.values()) {
            if (type == CableType.HIGH_THROUGHPUT) {
                continue;
            }
            if (type.lossy) {
                lossy.add(type.bits);
            } else {
                lossless.add(type.bits);
            }
        }
        helper.assertTrue(lossy.equals(new java.util.TreeSet<>(java.util.List.of(4, 8, 16, 32, 128))),
                "the lossy ladder is four through one hundred twenty eight, got " + lossy);
        helper.assertTrue(lossless.equals(new java.util.TreeSet<>(java.util.List.of(1, 2, 4, 8, 32))),
                "the lossless ladder stops at thirty two, got " + lossless);

        int cables = 0;
        for (var holder : helper.getLevel().getRecipeManager().getRecipes()) {
            ItemStack result = holder.value().getResultItem(helper.getLevel().registryAccess());
            if (!(result.getItem() instanceof CableItem item)) {
                continue;
            }
            cables++;
            CableType type = item.getType();
            // The high throughput bus is the one wide cable the design allows, and it is not on a ladder.
            if (type == CableType.HIGH_THROUGHPUT) {
                continue;
            }
            helper.assertTrue(type.bits <= (type.lossy ? 128 : 32),
                    "a recipe may not hand out a wider cable than the design allows, got " + type.bits);
        }
        helper.assertTrue(cables >= 10, "the scan has to actually see the cable recipes, got " + cables);
        helper.succeed();
    }

    /** A cable item at the count the document's table promises. */
    private static ItemStack cable(CableType type, int count) {
        ItemStack stack = LogicBlockMod.cableItemStack(type);
        stack.setCount(count);
        return stack;
    }

    /**
     * A representative stack for an ingredient, found by asking the whole item registry rather than
     * reading the ingredient's own cached list, because a tag based ingredient keeps that empty until
     * something resolves it against a holder lookup.
     */
    @javax.annotation.Nullable
    private static ItemStack firstStackThatFits(Ingredient ingredient) {
        ItemStack[] known = ingredient.getItems();
        if (known.length > 0) {
            return new ItemStack(known[0].getItem());
        }
        // A tag based ingredient may resolve nothing until it is asked against the registry.
        for (Item item : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
            ItemStack stack = new ItemStack(item);
            if (!stack.isEmpty() && ingredient.test(stack)) {
                return stack;
            }
        }
        return null;
    }

    /**
     * Runs one recipe by hand: the grid is filled from the recipe's own ingredients in order, trying the
     * pattern widths a shaped recipe can have, and then the result must be the item and the count the
     * document's table promises.
     */
    @SuppressWarnings("unchecked")
    private static void craft(GameTestHelper helper, String id, ItemStack expected) {
        ItemStack result = assembled(helper, id);
        if (result == null) {
            return;
        }
        helper.assertTrue(result.is(expected.getItem()) && result.getCount() == expected.getCount(),
                id + " should yield " + expected.getCount() + "x "
                        + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(expected.getItem())
                        + ", got " + result.getCount() + "x "
                        + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(result.getItem()));
    }

    /** Runs one recipe by hand and hands back what it produced, so a test can look inside the stack. */
    @SuppressWarnings("unchecked")
    @javax.annotation.Nullable
    private static ItemStack assembled(GameTestHelper helper, String id) {
        var holder = helper.getLevel().getRecipeManager()
                .byKey(ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, id));
        if (holder.isEmpty()) {
            helper.fail("recipe " + id + " must load");
            return null;
        }
        Recipe<CraftingInput> recipe = (Recipe<CraftingInput>) holder.get().value();
        List<ItemStack> options = new ArrayList<>();
        for (Ingredient ingredient : recipe.getIngredients()) {
            if (ingredient.isEmpty()) {
                // A blank in the pattern is an empty slot, not a missing item.
                options.add(ItemStack.EMPTY);
                continue;
            }
            ItemStack pick = firstStackThatFits(ingredient);
            if (pick == null) {
                helper.fail(id + " names an ingredient nothing satisfies: "
                        + recipe.getIngredients().size() + " slots, this one has "
                        + ingredient.getValues().length + " values, scanned "
                        + net.minecraft.core.registries.BuiltInRegistries.ITEM.size() + " items");
                return null;
            }
            options.add(pick);
        }

        // A shaped recipe is stored already trimmed to its own width, and its ingredient list is that
        // pattern read row by row, so the grid has to be rebuilt at that width rather than at three.
        int width = 3;
        if (recipe instanceof ShapedRecipe shaped) {
            width = Math.max(1, shaped.getWidth());
        }
        List<ItemStack> slots = new ArrayList<>();
        for (int index = 0; index < 9; index++) {
            int row = index / 3;
            int column = index % 3;
            int source = row * width + column;
            slots.add(column < width && source < options.size()
                    ? options.get(source)
                    : ItemStack.EMPTY);
        }
        CraftingInput grid = CraftingInput.of(3, 3, slots);
        if (!recipe.matches(grid, helper.getLevel())) {
            helper.fail(id + " must match a grid built from its own ingredients");
            return null;
        }
        return recipe.assemble(grid, helper.getLevel().registryAccess());
    }
}
