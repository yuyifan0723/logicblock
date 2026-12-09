package com.logicblock;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.brewing.IBrewingRecipe;
import net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent;

/**
 * The magical half of the material chain: brewing a strong healing potion with glittering
 * redstone yields a liquid crystal bottle. The bottle is not consumed - it becomes the
 * liquid crystal bottle itself.
 */
@EventBusSubscriber(modid = LogicBlockMod.MODID)
public final class ModBrewing {
    private ModBrewing() {
    }

    /** RegisterBrewingRecipesEvent fires on the game bus in NeoForge 21.1. */
    @SubscribeEvent
    public static void register(RegisterBrewingRecipesEvent event) {
        event.getBuilder().addRecipe(new LiquidCrystalRecipe());
    }

    public static final class LiquidCrystalRecipe implements IBrewingRecipe {
        @Override
        public boolean isInput(ItemStack input) {
            return input.is(Items.POTION)
                    && input.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY)
                            .is(Potions.STRONG_HEALING);
        }

        @Override
        public boolean isIngredient(ItemStack ingredient) {
            return ingredient.is(LogicBlockMod.GLITTERING_REDSTONE_DUST.get());
        }

        @Override
        public ItemStack getOutput(ItemStack input, ItemStack ingredient) {
            if (!isInput(input) || !isIngredient(ingredient)) {
                return ItemStack.EMPTY;
            }
            return new ItemStack(LogicBlockMod.LIQUID_CRYSTAL_BOTTLE.get());
        }
    }
}
