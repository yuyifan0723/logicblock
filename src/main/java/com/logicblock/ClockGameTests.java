package com.logicblock;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class ClockGameTests {

    private static PeriodRecipe findRecipe(GameTestHelper helper, PeriodRecipe.Mode mode) {
        for (var holder : helper.getLevel().getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            if (holder.value() instanceof PeriodRecipe recipe && recipe.mode() == mode) {
                return recipe;
            }
        }
        throw new IllegalStateException("no " + mode + " recipe registered");
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void combiningCrystalsAddsPeriods(GameTestHelper helper) {
        PeriodRecipe recipe = findRecipe(helper, PeriodRecipe.Mode.COMBINE);
        CraftingInput input = CraftingInput.of(2, 1, List.of(
                CrystalItem.withPeriod(128), CrystalItem.withPeriod(64)));

        helper.assertTrue(recipe.matches(input, helper.getLevel()), "two blanks should match the combine recipe");
        ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(CrystalItem.getPeriod(result) == 192,
                "128 + 64 should give 192 ticks, got " + CrystalItem.getPeriod(result));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void cuttingCrystalLowersPeriodAndWearsCutter(GameTestHelper helper) {
        PeriodRecipe recipe = findRecipe(helper, PeriodRecipe.Mode.CUT);
        ItemStack cutter = new ItemStack(LogicBlockMod.GLASS_CUTTER.get());
        CraftingInput input = CraftingInput.of(2, 1, List.of(CrystalItem.withPeriod(128), cutter));

        helper.assertTrue(recipe.matches(input, helper.getLevel()), "blank + cutter should match the cut recipe");
        ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(CrystalItem.getPeriod(result) == 112,
                "128 - 16 should give 112 ticks, got " + CrystalItem.getPeriod(result));

        ItemStack remaining = recipe.getRemainingItems(input).get(1);
        helper.assertTrue(remaining.getDamageValue() == 1,
                "the cutter should wear one use, got damage " + remaining.getDamageValue());

        // A blank that is already at the limit must not be cut further.
        CraftingInput tooFast = CraftingInput.of(2, 1, List.of(CrystalItem.withPeriod(16), cutter));
        helper.assertTrue(!recipe.matches(tooFast, helper.getLevel()),
                "cutting below the minimum period should not match");
        helper.succeed();
    }

    private static OscillatorBlockEntity oscillator(GameTestHelper helper, BlockPos pos, Direction facing, int period) {
        BlockPos absolute = helper.absolutePos(pos);
        BlockState state = LogicBlockMod.OSCILLATOR.get().defaultBlockState().setValue(OscillatorBlock.FACING, facing);
        helper.getLevel().setBlock(absolute, state, 3);
        OscillatorBlockEntity entity = helper.getBlockEntity(pos);
        entity.setPeriod(period);
        return entity;
    }

    private static String describe(GameTestHelper helper, BlockPos pos) {
        var blockEntity = helper.getLevel().getBlockEntity(helper.absolutePos(pos));
        if (!(blockEntity instanceof OscillatorBlockEntity oscillator)) {
            return "no entity, state=" + helper.getLevel().getBlockState(helper.absolutePos(pos))
                    + " class=" + (blockEntity == null ? "null" : blockEntity.getClass().getSimpleName())
                    + " abs=" + helper.absolutePos(pos);
        }
        return "running=" + oscillator.isRunning() + " lock=" + oscillator.lockedAt()
                + " phase=" + oscillator.phase();
    }

    private static int emitted(GameTestHelper helper, BlockPos pos) {
        BlockPos absolute = helper.absolutePos(pos);
        BlockState state = helper.getLevel().getBlockState(absolute);
        // getSignal(side) reports the emission toward side.getOpposite(), so ask with WEST for an east face.
        return state.getSignal(helper.getLevel(), absolute, Direction.WEST);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void oscillatorEmitsSquareWave(GameTestHelper helper) {
        BlockPos pos = new BlockPos(2, 1, 2);
        oscillator(helper, pos, Direction.EAST, 8);
        helper.setBlock(pos.west(), Blocks.REDSTONE_BLOCK);

        // Period 8 means four ticks high (counters 0-3) and four ticks low (4-7).
        helper.startSequence()
                .thenExecuteAfter(2, () -> helper.assertTrue(emitted(helper, pos) == 15, "cycle start should be high"))
                .thenExecuteAfter(2, () -> helper.assertTrue(emitted(helper, pos) == 15, "still inside the high half"))
                .thenExecuteAfter(2, () -> helper.assertTrue(emitted(helper, pos) == 0, "second half should be low"))
                .thenExecuteAfter(4, () -> helper.assertTrue(emitted(helper, pos) == 15, "the wave should wrap around"))
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void oscillatorsFedTogetherStayInPhase(GameTestHelper helper) {
        // Stacked so each has its own west cell to feed, both inside the template interior.
        BlockPos first = new BlockPos(2, 1, 2);
        BlockPos second = new BlockPos(2, 2, 2);
        oscillator(helper, first, Direction.EAST, 8);
        oscillator(helper, second, Direction.EAST, 8);
        // Both start signals are applied in the same tick, which is what locks their phase.
        helper.setBlock(first.west(), Blocks.REDSTONE_BLOCK);
        helper.setBlock(second.west(), Blocks.REDSTONE_BLOCK);

        helper.startSequence()
                .thenExecuteAfter(3, () -> helper.assertTrue(emitted(helper, first) == emitted(helper, second),
                        "oscillators started together must agree: a=" + emitted(helper, first)
                                + "/" + describe(helper, first) + " b=" + emitted(helper, second)
                                + "/" + describe(helper, second)))
                .thenExecuteAfter(2, () -> helper.assertTrue(emitted(helper, first) == emitted(helper, second),
                        "they must stay in phase"))
                .thenExecuteAfter(3, () -> helper.assertTrue(emitted(helper, first) == emitted(helper, second),
                        "and after another half cycle"))
                .thenSucceed();
    }
}
