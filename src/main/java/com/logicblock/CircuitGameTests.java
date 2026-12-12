package com.logicblock;

import java.util.ArrayList;
import java.util.List;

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
    public static void plainClickCyclesWrenchColor(GameTestHelper helper) {
        helper.setBlock(POS, Blocks.STONE);
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack wrench = new ItemStack(LogicBlockMod.LOGIC_WRENCH.get());
        WrenchItem.setColor(wrench, 2);
        BlockPos absolute = helper.absolutePos(POS);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false);
        UseOnContext context = new UseOnContext(helper.getLevel(), player, InteractionHand.MAIN_HAND, wrench, hit);
        LogicBlockMod.LOGIC_WRENCH.get().useOn(context);

        helper.assertTrue(WrenchItem.getColor(wrench) == 3,
                "color should advance from 2 to 3, got " + WrenchItem.getColor(wrench));
        helper.assertTrue(WrenchItem.getMode(wrench) == WrenchMode.DISMANTLE,
                "and a plain click must not touch the mode, got " + WrenchItem.getMode(wrench));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void wrenchIsInCommonWrenchTag(GameTestHelper helper) {
        helper.assertTrue(new ItemStack(LogicBlockMod.LOGIC_WRENCH.get())
                .is(net.neoforged.neoforge.common.Tags.Items.TOOLS_WRENCH),
                "logic wrench should be in c:tools/wrench");
        helper.succeed();
    }

    /**
     * Mekanism's configurator shape: the wheel selects a mode and the shift click applies it. Dismantle is the
     * default, which is what keeps "shift click a chip" handing the design back the way it always did.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theWheelSelectsAndTheClickApplies(GameTestHelper helper) {
        helper.setBlock(POS, LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(POS);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setShiftKeyDown(true);
        ItemStack wrench = new ItemStack(LogicBlockMod.LOGIC_WRENCH.get());
        BlockPos absolute = helper.absolutePos(POS);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.EAST, absolute, false);
        UseOnContext context = new UseOnContext(helper.getLevel(), player, InteractionHand.MAIN_HAND, wrench, hit);

        helper.assertTrue(WrenchItem.getMode(wrench) == WrenchMode.DISMANTLE, "dismantle has to be the default");
        helper.assertTrue(WrenchItem.nextMode(wrench) == WrenchMode.CLOCK, "the wheel has to reach the clock mode");
        LogicBlockMod.LOGIC_WRENCH.get().useOn(context);
        helper.assertTrue(bank.isClockFace(Direction.EAST),
                "a shift click has to set the clicked face as the clock, got " + bank.clockFace());
        LogicBlockMod.LOGIC_WRENCH.get().useOn(context);
        helper.assertTrue(bank.clockFace() == null, "and clicking the same face again pulls the line out");

        // Walk the wheel round to the role mode and prove the same click now does the box instead.
        while (WrenchItem.getMode(wrench) != WrenchMode.ROLE) {
            WrenchItem.nextMode(wrench);
        }
        helper.setBlock(POS.above(), LogicBlockMod.CABLE_BOX.get());
        CableBoxBlockEntity box = helper.getBlockEntity(POS.above());
        BlockPos boxAt = helper.absolutePos(POS.above());
        BlockHitResult boxHit = new BlockHitResult(Vec3.atCenterOf(boxAt), Direction.UP, boxAt, false);
        LogicBlockMod.LOGIC_WRENCH.get().useOn(new UseOnContext(helper.getLevel(), player,
                InteractionHand.MAIN_HAND, wrench, boxHit));
        helper.assertTrue(box.getRole(Direction.UP.ordinal()) == CableBoxBlockEntity.ROLE_IN,
                "the role mode has to advance the clicked box face, got " + box.getRole(Direction.UP.ordinal()));
        helper.succeed();
    }

    /** Dismantle is a real removal: the machine goes and its item lands on the floor. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void dismantleBreaksTheMachineAndDropsIt(GameTestHelper helper) {
        helper.setBlock(POS, LogicBlockMod.MEMORY_BANK.get());
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setShiftKeyDown(true);
        ItemStack wrench = new ItemStack(LogicBlockMod.LOGIC_WRENCH.get());
        BlockPos absolute = helper.absolutePos(POS);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false);
        LogicBlockMod.LOGIC_WRENCH.get().useOn(new UseOnContext(helper.getLevel(), player,
                InteractionHand.MAIN_HAND, wrench, hit));

        helper.assertTrue(helper.getBlockState(POS).isAir(), "the bank has to be gone, found "
                + helper.getBlockState(POS).getBlock());
        boolean dropped = !helper.getLevel().getEntitiesOfClass(
                net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(absolute).inflate(2)).isEmpty();
        helper.assertTrue(dropped, "and its item has to land where it stood");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void bitOrderAndStrengthMapping(GameTestHelper helper) {
        int[] bits = CircuitSimulator.rawToBits(10, 4);
        helper.assertTrue(bits[0] == 0 && bits[1] == 1 && bits[2] == 0 && bits[3] == 1,
                "bit array must be stored least significant first, got " + java.util.Arrays.toString(bits));
        helper.assertTrue(CircuitSimulator.bitsToValue(bits) == 10, "1010 must read as 10");
        helper.assertTrue(CircuitSimulator.valueToRaw(3, 2) == 15, "two-bit value 3 must be full strength");
        helper.assertTrue(CircuitSimulator.valueToRaw(1, 2) == 7, "two-bit value 1 must land in segment 4-7");
        int[] twoBit = CircuitSimulator.rawToBits(15, 2);
        helper.assertTrue(twoBit[0] == 1 && twoBit[1] == 1, "strength 15 decodes to two-bit 3");
        helper.assertTrue(CircuitSimulator.valueToRaw(CircuitSimulator.bitsToValue(twoBit), 2) == 15,
                "two-bit strength must round-trip");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 120)
    public static void twoBitPortsRoundTripThroughFaces(GameTestHelper helper) {
        helper.setBlock(POS, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity blockEntity = helper.getBlockEntity(POS);
        CircuitDef def = CircuitDef.blank("Passthrough");
        CircuitDef.Node in = def.addNode("INPUT", "A", 0, 0, 3, 2);
        CircuitDef.Node out = def.addNode("OUTPUT", "Y", 160, 0, 2, 2);
        for (int bit = 0; bit < 2; bit++) {
            def.connect(CircuitDef.End.of(in.id, "y", bit), CircuitDef.End.of(out.id, "a", bit));
        }
        blockEntity.setCircuit(def);
        blockEntity.setFaceColor(Direction.UP.ordinal(), 3);
        blockEntity.setFaceColor(Direction.SOUTH.ordinal(), 2);
        helper.setBlock(POS.above(), Blocks.REDSTONE_BLOCK);

        helper.startSequence()
                .thenExecuteAfter(3, () -> helper.assertTrue(blockEntity.getOutput(Direction.SOUTH) == 15,
                        "strength 15 in should emit 15 out, got " + blockEntity.getOutput(Direction.SOUTH)))
                .thenExecute(() -> helper.setBlock(POS.above(), Blocks.AIR))
                .thenExecuteAfter(3, () -> helper.assertTrue(blockEntity.getOutput(Direction.SOUTH) == 0,
                        "no input should emit 0, got " + blockEntity.getOutput(Direction.SOUTH)))
                .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void busPairingWiresPinsInOrder(GameTestHelper helper) {
        CircuitDef def = CircuitDef.blank("Bus");
        CircuitDef.Node in = def.addNode("INPUT", "A", 0, 0, 3, 4);
        CircuitDef.Node out = def.addNode("OUTPUT", "Y", 200, 0, 2, 4);

        List<CircuitDef.End> sources = new ArrayList<>();
        List<CircuitDef.End> sinks = new ArrayList<>();
        for (int bit = 0; bit < 4; bit++) {
            sources.add(CircuitDef.End.of(in.id, "y", bit));
            sinks.add(CircuitDef.End.of(out.id, "a", bit));
        }

        // The order may be given the wrong way round; the pairing still has to drive outputs.
        helper.assertTrue(def.connectBus(sinks, sources) == 4, "four pins should join as one bus");
        helper.assertTrue(def.wires.size() == 4, "four wires, got " + def.wires.size());
        for (int bit = 0; bit < 4; bit++) {
            CircuitDef.End from = def.wires.get(bit).from;
            helper.assertTrue(from.node == in.id && from.idx == bit,
                    "wire " + bit + " should start at input bit " + bit + ", got " + from.idx);
        }

        sinks.remove(3);
        helper.assertTrue(def.connectBus(sources, sinks) == 3, "a repeated bus drop rewires the same pins");
        helper.assertTrue(def.wires.size() == 4,
                "rewiring replaces rather than piles up, got " + def.wires.size());
        def.wires.clear();
        helper.assertTrue(def.connectBus(sources.subList(0, 2), sinks) == 2,
                "unequal pair counts wire the common prefix only");
        helper.assertTrue(def.wires.size() == 2, "two pins joined, got " + def.wires.size());
        helper.succeed();
    }
}
