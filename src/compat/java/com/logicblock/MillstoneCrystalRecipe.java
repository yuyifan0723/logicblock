package com.logicblock;

import java.util.List;

import com.simibubi.create.content.kinetics.millstone.MillingRecipe;
import com.simibubi.create.content.processing.recipe.ProcessingRecipeParams;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Registry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.minecraft.util.RandomSource;

/**
 * The millstone table from the design: grinding a crystal blank takes four ticks off its period.
 *
 * Create's millstone casts whatever it matched to its own {@link MillingRecipe}, so the recipe has to be a
 * subclass of that rather than an independent one, and Create's own recipe JSON has no way to derive an
 * output from an input's data, which is why this exists at all. The result keeps every other component of
 * the blank it was given and changes only the period.
 */
public class MillstoneCrystalRecipe extends MillingRecipe {
    /** What the design says a grinding pass removes, which is a quarter of what a cutter takes off. */
    public static final int MILL_REDUCTION = 4;

    /**
     * The blank seen by the last {@code matches} call. The millstone matches and then rolls inside one
     * synchronous pass over its own inventory, so this is read by the same thread that wrote it; the field
     * is volatile only so a preview on another thread can never act on a stale blank.
     */
    private volatile ItemStack milled = ItemStack.EMPTY;

    public MillstoneCrystalRecipe(ProcessingRecipeParams params) {
        super(params);
    }

    @Override
    public boolean matches(RecipeInput input, Level level) {
        milled = ItemStack.EMPTY;
        if (!super.matches(input, level)) {
            return false;
        }
        for (int slot = 0; slot < input.size(); slot++) {
            ItemStack stack = input.getItem(slot);
            if (stack.is(LogicBlockMod.CRYSTAL_BLANK.get()) && canGrind(stack)) {
                milled = stack.copyWithCount(1);
                return true;
            }
        }
        return false;
    }

    @Override
    public List<ItemStack> rollResults(RandomSource random) {
        ItemStack seen = milled;
        if (seen.isEmpty() || !canGrind(seen)) {
            return super.rollResults(random);
        }
        ItemStack result = seen.copy();
        CrystalItem.setPeriod(result, CrystalItem.getPeriod(seen) - MILL_REDUCTION);
        return List.of(result);
    }

    /** Grinding has to leave a usable blank behind, exactly as a cut does. */
    private static boolean canGrind(ItemStack stack) {
        return CrystalItem.getPeriod(stack) - MILL_REDUCTION >= CrystalItem.MIN_PERIOD;
    }

    public static class Serializer implements RecipeSerializer<MillstoneCrystalRecipe> {
        private static final MapCodec<MillstoneCrystalRecipe> CODEC = ProcessingRecipeParams.CODEC
                .xmap(MillstoneCrystalRecipe::new, MillstoneCrystalRecipe::getParams);

        private static final StreamCodec<RegistryFriendlyByteBuf, MillstoneCrystalRecipe> STREAM_CODEC =
                StreamCodec.of(
                        (buffer, recipe) -> ProcessingRecipeParams.STREAM_CODEC.encode(buffer, recipe.getParams()),
                        buffer -> new MillstoneCrystalRecipe(ProcessingRecipeParams.STREAM_CODEC.decode(buffer)));

        @Override
        public MapCodec<MillstoneCrystalRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, MillstoneCrystalRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
