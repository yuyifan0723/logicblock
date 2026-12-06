package com.logicblock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class CircuitGameTests {
    private static final BlockPos POS = new BlockPos(2, 1, 2);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void circuitItemPlacesAndKeepsData(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        int[] faces = {-1, -1, -1, -1, -1, -1};
        ItemStack circuitItem = CircuitItem.create(CircuitDef.blank("TestChip"), faces);
        BlockPos absolute = helper.absolutePos(POS);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false);
        UseOnContext context = new UseOnContext(helper.getLevel(), player, InteractionHand.MAIN_HAND, circuitItem, hit);
        InteractionResult result = LogicBlockMod.LOGIC_CIRCUIT.get().useOn(context);

        helper.assertTrue(result.consumesAction(), "placing the logic circuit should succeed");
        helper.assertTrue(helper.getBlockEntity(POS) instanceof CircuitBlockEntity,
                "a circuit block entity should be created");
        CircuitBlockEntity blockEntity = helper.getBlockEntity(POS);
        helper.assertTrue("TestChip".equals(blockEntity.getCircuit().name),
                "placed block should carry the circuit, got " + blockEntity.getCircuit().name);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void wrenchPaintsClickedFace(GameTestHelper helper) {
        helper.setBlock(POS, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity blockEntity = helper.getBlockEntity(POS);
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack wrench = new ItemStack(LogicBlockMod.LOGIC_WRENCH.get());
        WrenchItem.setColor(wrench, 3);

        BlockPos absolute = helper.absolutePos(POS);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolute).add(0, 0.5, 0),
                Direction.UP, absolute, false);
        UseOnContext context = new UseOnContext(helper.getLevel(), player, InteractionHand.MAIN_HAND, wrench, hit);
        InteractionResult result = LogicBlockMod.LOGIC_WRENCH.get().useOn(context);

        helper.assertTrue(result.consumesAction(), "painting should consume the interaction");
        helper.assertTrue(blockEntity.getFaceColor(Direction.UP.ordinal()) == 3,
                "top face should be painted blue, got " + blockEntity.getFaceColor(Direction.UP.ordinal()));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void sneakPickupReturnsCircuitItem(GameTestHelper helper) {
        helper.setBlock(POS, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity blockEntity = helper.getBlockEntity(POS);
        blockEntity.setCircuit(CircuitDef.blank("PickMe"));

        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        player.setShiftKeyDown(true);
        ItemStack wrench = new ItemStack(LogicBlockMod.LOGIC_WRENCH.get());
        BlockPos absolute = helper.absolutePos(POS);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false);
        UseOnContext context = new UseOnContext(helper.getLevel(), player, InteractionHand.MAIN_HAND, wrench, hit);
        LogicBlockMod.LOGIC_WRENCH.get().useOn(context);

        helper.assertTrue(helper.getLevel().getBlockState(absolute).isAir(), "block should be removed");
        boolean found = false;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.getItem() instanceof CircuitItem && "PickMe".equals(CircuitItem.getCircuit(stack).name)) {
                found = true;
                break;
            }
        }
        helper.assertTrue(found, "the picked up circuit should be in the inventory");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void sneakCyclesWrenchColor(GameTestHelper helper) {
        helper.setBlock(POS, Blocks.STONE);
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        player.setShiftKeyDown(true);
        ItemStack wrench = new ItemStack(LogicBlockMod.LOGIC_WRENCH.get());
        WrenchItem.setColor(wrench, 2);
        BlockPos absolute = helper.absolutePos(POS);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false);
        UseOnContext context = new UseOnContext(helper.getLevel(), player, InteractionHand.MAIN_HAND, wrench, hit);
        LogicBlockMod.LOGIC_WRENCH.get().useOn(context);

        helper.assertTrue(WrenchItem.getColor(wrench) == 3,
                "color should advance from 2 to 3, got " + WrenchItem.getColor(wrench));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void wrenchIsInCommonWrenchTag(GameTestHelper helper) {
        helper.assertTrue(new ItemStack(LogicBlockMod.LOGIC_WRENCH.get())
                .is(net.neoforged.neoforge.common.Tags.Items.TOOLS_WRENCH),
                "logic wrench should be in c:tools/wrench");
        helper.succeed();
    }
}
