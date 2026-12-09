package com.logicblock;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.google.common.collect.ImmutableMap;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The microscope is worn in the helmet slot rather than held, because the whole point is to look at
 * a circuit with your hands free. Its armour values are zero: it is a tool that happens to sit on
 * the head, not protection.
 */
public final class MicroscopeMaterials {
    public static final DeferredRegister<ArmorMaterial> ARMOR_MATERIALS =
            DeferredRegister.create(net.minecraft.core.registries.BuiltInRegistries.ARMOR_MATERIAL,
                    LogicBlockMod.MODID);

    public static final net.neoforged.neoforge.registries.DeferredHolder<ArmorMaterial, ArmorMaterial>
            MATERIAL = ARMOR_MATERIALS.register("microscope", MicroscopeMaterials::create);

    /** The item constructor wants the registry holder, which DeferredHolder already is. */
    public static net.minecraft.core.Holder<ArmorMaterial> holder() {
        return MATERIAL;
    }

    private MicroscopeMaterials() {
    }

    public static ArmorMaterial create() {
        Map<ArmorItem.Type, Integer> noDefense = ImmutableMap.of(
                ArmorItem.Type.HELMET, 0, ArmorItem.Type.CHESTPLATE, 0,
                ArmorItem.Type.LEGGINGS, 0, ArmorItem.Type.BOOTS, 0);
        return new ArmorMaterial(noDefense, 9,
                SoundEvents.ARMOR_EQUIP_CHAIN,
                (Supplier<Ingredient>) () -> Ingredient.of(LogicBlockMod.LIQUID_CRYSTAL_BOTTLE.get()),
                List.of(new ArmorMaterial.Layer(
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                                LogicBlockMod.MODID, "microscope"))),
                0.0F, 0.0F);
    }
}
