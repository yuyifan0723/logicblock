package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.NonNullList;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

/**
 * Recipes whose output depends on the crystal's period: combining two blanks adds their
 * periods, cutting one with a glass cutter lowers it, and building an oscillator copies it.
 * Vanilla recipe types cannot express that arithmetic, so it lives here.
 */
public class PeriodRecipe implements Recipe<CraftingInput> {
    public static final TagKey<Item> CRYSTALS =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "crystal_blanks"));
    public static final TagKey<Item> CUTTERS =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "glass_cutters"));

    public enum Mode {
        COMBINE,
        CUT,
        COPY;

        public static final Codec<Mode> CODEC = Codec.STRING.xmap(
                name -> switch (name) {
                    case "combine" -> COMBINE;
                    case "cut" -> CUT;
                    default -> COPY;
                },
                mode -> switch (mode) {
                    case COMBINE -> "combine";
                    case CUT -> "cut";
                    case COPY -> "copy";
                });
    }

    private final Mode mode;
    private final ItemStack result;
    private final List<Ingredient> ingredients;

    public PeriodRecipe(Mode mode, ItemStack result, List<Ingredient> ingredients) {
        this.mode = mode;
        this.result = result;
        this.ingredients = List.copyOf(ingredients);
    }

    public Mode mode() {
        return mode;
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        boolean[] taken = new boolean[input.size()];
        List<ItemStack> crystals = new ArrayList<>();
        int cutterSlots = 0;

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
                if (stack.is(CRYSTALS)) {
                    crystals.add(stack);
                }
                if (stack.is(CUTTERS)) {
                    cutterSlots++;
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

        if (crystals.isEmpty()) {
            return false;
        }
        return switch (mode) {
            case COMBINE -> crystals.size() == 2
                    && CrystalItem.clamp(totalPeriod(crystals)) == totalPeriod(crystals);
            case CUT -> crystals.size() == 1 && cutterSlots == 1 && CrystalItem.canCut(crystals.get(0));
            case COPY -> crystals.size() == 1;
        };
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        List<ItemStack> crystals = new ArrayList<>();
        for (int slot = 0; slot < input.size(); slot++) {
            ItemStack stack = input.getItem(slot);
            if (!stack.isEmpty() && stack.is(CRYSTALS)) {
                crystals.add(stack);
            }
        }

        int period = switch (mode) {
            case COMBINE -> CrystalItem.clamp(totalPeriod(crystals));
            case CUT -> CrystalItem.clamp(CrystalItem.getPeriod(crystals.get(0)) - CrystalItem.CUT_REDUCTION);
            case COPY -> CrystalItem.getPeriod(crystals.get(0));
        };

        ItemStack output = result.copyWithCount(1);
        Item outputItem = output.getItem();
        if (outputItem instanceof CrystalItem) {
            CrystalItem.setPeriod(output, period);
        } else if (outputItem instanceof OscillatorItem) {
            OscillatorItem.setPeriod(output, period);
        }
        return output;
    }

    private static int totalPeriod(List<ItemStack> crystals) {
        int sum = 0;
        for (ItemStack stack : crystals) {
            sum += CrystalItem.getPeriod(stack);
        }
        return sum;
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> remaining = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        if (mode != Mode.CUT) {
            return remaining;
        }
        for (int slot = 0; slot < input.size(); slot++) {
            ItemStack stack = input.getItem(slot);
            if (stack.isEmpty() || !stack.is(CUTTERS)) {
                continue;
            }
            ItemStack damaged = stack.copy();
            damaged.setDamageValue(damaged.getDamageValue() + 1);
            if (damaged.getDamageValue() >= damaged.getMaxDamage()) {
                damaged.shrink(1);
            }
            remaining.set(slot, damaged);
        }
        return remaining;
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
        return LogicBlockMod.PERIOD_RECIPE_SERIALIZER.get();
    }

    @Override
    public RecipeType<?> getType() {
        return RecipeType.CRAFTING;
    }

    public static class Serializer implements RecipeSerializer<PeriodRecipe> {
        private static final MapCodec<PeriodRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                Mode.CODEC.fieldOf("mode").forGetter(PeriodRecipe::mode),
                ItemStack.CODEC.fieldOf("result").forGetter((PeriodRecipe recipe) -> recipe.result),
                Ingredient.CODEC_NONEMPTY.listOf().fieldOf("ingredients")
                        .forGetter((PeriodRecipe recipe) -> List.copyOf(recipe.ingredients)))
                .apply(instance, PeriodRecipe::new));

        private static final StreamCodec<RegistryFriendlyByteBuf, PeriodRecipe> STREAM_CODEC = StreamCodec.of(
                (buf, recipe) -> {
                    buf.writeVarInt(recipe.mode.ordinal());
                    ItemStack.STREAM_CODEC.encode(buf, recipe.result);
                    buf.writeVarInt(recipe.ingredients.size());
                    for (Ingredient ingredient : recipe.ingredients) {
                        Ingredient.CONTENTS_STREAM_CODEC.encode(buf, ingredient);
                    }
                },
                buf -> {
                    Mode mode = Mode.values()[buf.readVarInt()];
                    ItemStack result = ItemStack.STREAM_CODEC.decode(buf);
                    int count = buf.readVarInt();
                    List<Ingredient> ingredients = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        ingredients.add(Ingredient.CONTENTS_STREAM_CODEC.decode(buf));
                    }
                    return new PeriodRecipe(mode, result, ingredients);
                });

        @Override
        public MapCodec<PeriodRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, PeriodRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
