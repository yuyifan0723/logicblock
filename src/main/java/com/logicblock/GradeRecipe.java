package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Copies the flash grade from the ingredients into the result, which is how storage units and
 * disks inherit the quality of the cells they were built from. Mixed grades are rejected, as
 * the document requires.
 */
public class GradeRecipe implements Recipe<CraftingInput> {
    private final ItemStack result;
    private final List<Ingredient> ingredients;

    public GradeRecipe(ItemStack result, List<Ingredient> ingredients) {
        this.result = result;
        this.ingredients = List.copyOf(ingredients);
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        boolean[] taken = new boolean[input.size()];
        FlashGrade grade = null;
        for (Ingredient ingredient : ingredients) {
            boolean matched = false;
            for (int slot = 0; slot < input.size(); slot++) {
                if (taken[slot]) {
                    continue;
                }
                ItemStack stack = input.getItem(slot);
                if (stack.isEmpty() || !ingredient.test(stack)) {
                    continue;
                }
                taken[slot] = true;
                matched = true;
                FlashGrade current = gradeOf(stack);
                if (current != null) {
                    if (grade != null && grade != current) {
                        return false;
                    }
                    grade = current;
                }
                break;
            }
            if (!matched) {
                return false;
            }
        }
        for (int slot = 0; slot < input.size(); slot++) {
            if (!taken[slot] && !input.getItem(slot).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private static FlashGrade gradeOf(ItemStack stack) {
        if (stack.getItem() instanceof FlashCellItem) {
            return FlashCellItem.getGrade(stack);
        }
        if (stack.getItem() instanceof StorageUnitItem) {
            return StorageUnitItem.getGrade(stack);
        }
        // The flash grade is chosen by the lossless cable width used in the recipe.
        if (stack.getItem() instanceof CableItem cableItem) {
            CableType type = cableItem.getType();
            if (type.lossy || type.bits > 8) {
                return null;
            }
            return FlashGrade.byCableWidth(type.bits);
        }
        return null;
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        FlashGrade grade = FlashGrade.QLC;
        for (int slot = 0; slot < input.size(); slot++) {
            FlashGrade current = gradeOf(input.getItem(slot));
            if (current != null) {
                grade = current;
                break;
            }
        }
        ItemStack output = result.copy();
        if (output.getItem() instanceof FlashCellItem) {
            // Without this the cell carries no grade and reads back as QLC, the shortest lived one, so
            // the wide cable grades of the design's table could never be bought.
            FlashCellItem.setGrade(output, grade);
        } else if (output.getItem() instanceof StorageUnitItem) {
            StorageUnitItem.setGrade(output, grade);
        } else if (output.getItem() instanceof SolidStateDiskItem) {
            return SolidStateDiskItem.create(grade, StorageSettings.diskSizeMb() * 1024 * 1024);
        }
        return output;
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= ingredients.size();
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return result;
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        NonNullList<Ingredient> list = NonNullList.create();
        list.addAll(ingredients);
        return list;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return LogicBlockMod.GRADE_RECIPE_SERIALIZER.get();
    }

    @Override
    public RecipeType<?> getType() {
        return RecipeType.CRAFTING;
    }

    public static class Serializer implements RecipeSerializer<GradeRecipe> {
        private static final MapCodec<GradeRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                ItemStack.CODEC.fieldOf("result").forGetter((GradeRecipe recipe) -> recipe.result),
                Ingredient.CODEC_NONEMPTY.listOf().fieldOf("ingredients")
                        .forGetter((GradeRecipe recipe) -> List.copyOf(recipe.ingredients)))
                .apply(instance, GradeRecipe::new));

        private static final StreamCodec<RegistryFriendlyByteBuf, GradeRecipe> STREAM_CODEC =
                StreamCodec.of((buf, recipe) -> {
                    ItemStack.STREAM_CODEC.encode(buf, recipe.result);
                    buf.writeVarInt(recipe.ingredients.size());
                    for (Ingredient ingredient : recipe.ingredients) {
                        Ingredient.CONTENTS_STREAM_CODEC.encode(buf, ingredient);
                    }
                }, buf -> {
                    ItemStack result = ItemStack.STREAM_CODEC.decode(buf);
                    int count = buf.readVarInt();
                    List<Ingredient> ingredients = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        ingredients.add(Ingredient.CONTENTS_STREAM_CODEC.decode(buf));
                    }
                    return new GradeRecipe(result, ingredients);
                });

        @Override
        public MapCodec<GradeRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, GradeRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
