package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class MaterialGameTests {

    private static void dust(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, LogicBlockMod.GLITTERING_REDSTONE.get());
    }

    private static int power(GameTestHelper helper, BlockPos pos) {
        return helper.getLevel().getBlockState(helper.absolutePos(pos)).getValue(GlitteringRedstoneBlock.POWER);
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void glitteringDustConductsWithOnePointLossPerBlock(GameTestHelper helper) {
        BlockPos start = new BlockPos(0, 1, 2);
        helper.setBlock(start, Blocks.REDSTONE_BLOCK);
        dust(helper, start.east());
        dust(helper, start.east(2));
        dust(helper, start.east(3));

        helper.startSequence()
                .thenExecuteAfter(14, () -> {
                    helper.assertTrue(power(helper, start.east()) == 15,
                            "next to the source should be 15, got " + power(helper, start.east()));
                    helper.assertTrue(power(helper, start.east(2)) == 14,
                            "one block away should lose one point, got " + power(helper, start.east(2)));
                    helper.assertTrue(power(helper, start.east(3)) == 13,
                            "two blocks away should lose two points, got " + power(helper, start.east(3)));
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void glitteringDustGlowsBrighterAtFullStrength(GameTestHelper helper) {
        BlockPos pos = new BlockPos(2, 1, 2);
        dust(helper, pos);
        BlockState idle = helper.getLevel().getBlockState(helper.absolutePos(pos));
        helper.assertTrue(idle.getLightEmission(helper.getLevel(), pos) == 10,
                "idle glittering dust should glow at 10, got " + idle.getLightEmission(helper.getLevel(), pos));

        helper.setBlock(pos.west(), Blocks.REDSTONE_BLOCK);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    BlockState powered = helper.getLevel().getBlockState(helper.absolutePos(pos));
                    helper.assertTrue(powered.getValue(GlitteringRedstoneBlock.POWER) == 15,
                            "dust next to a source should carry 15");
                    helper.assertTrue(powered.getLightEmission(helper.getLevel(), pos) == 14,
                            "full strength should raise the glow to 14");
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void brewingGlitteringDustYieldsLiquidCrystal(GameTestHelper helper) {
        ItemStack potion = PotionContents.createItemStack(Items.POTION, Potions.STRONG_HEALING);
        ItemStack dustStack = new ItemStack(LogicBlockMod.GLITTERING_REDSTONE_DUST.get());

        ItemStack output = helper.getLevel().potionBrewing().mix(dustStack, potion);
        helper.assertTrue(output.is(LogicBlockMod.LIQUID_CRYSTAL_BOTTLE.get()),
                "strong healing plus glittering dust must brew into a liquid crystal bottle, got " + output);

        // mix returns the untouched potion when nothing can be brewed from it.
        ItemStack water = PotionContents.createItemStack(Items.POTION, Potions.WATER);
        ItemStack unchanged = helper.getLevel().potionBrewing().mix(dustStack, water);
        helper.assertTrue(!unchanged.is(LogicBlockMod.LIQUID_CRYSTAL_BOTTLE.get()),
                "water must not brew into liquid crystal, got " + unchanged);
        helper.assertTrue(unchanged.getOrDefault(net.minecraft.core.component.DataComponents.POTION_CONTENTS,
                        net.minecraft.world.item.alchemy.PotionContents.EMPTY).is(Potions.WATER),
                "the water bottle should come back unchanged");
        helper.succeed();
    }
}
