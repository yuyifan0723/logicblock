package com.logicblock;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Breaking a machine has to hand something back, and for a chip that something has to still carry the
 * design. None of that was covered: the drop paths live in {@code playerDestroy}, which is only reached
 * when a real player is the one removing the block, so nothing proved it fired at all.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class BlockDropGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void breakingAPlacedChipReturnsTheSameDesign(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity chip = helper.getBlockEntity(HERE);
        CircuitDef def = CircuitDef.blank("Salvage Test");
        def.addNode("INPUT", "A", 0, 0, 3, 1);
        def.addNode("AND", "G", 60, 40, 5, 2);
        chip.setCircuit(def);
        String identity = chip.identity();
        helper.assertTrue(identity != null, "the chip needs an identity to be worth salvaging");

        List<ItemStack> drops = breakWithPlayer(helper);
        helper.assertTrue(drops.size() == 1, "one chip item should come back, got " + describe(drops));
        ItemStack saved = drops.get(0);
        helper.assertTrue(saved.getItem() instanceof CircuitItem, "and it is still a circuit item");
        CircuitDef restored = CircuitItem.getCircuit(saved);
        helper.assertTrue(restored != null && "Salvage Test".equals(restored.name),
                "the design must survive the trip, got " + (restored == null ? "nothing" : restored.name));
        helper.assertTrue(restored != null && restored.identity() != null
                        && restored.identity().equals(identity),
                "and stay the same design rather than a fresh one, got "
                        + (restored == null ? "nothing" : restored.identity()));
        helper.assertTrue(restored != null && restored.nodes.size() == def.nodes.size()
                        && restored.wires.size() == def.wires.size(),
                "with its wiring intact, got " + (restored == null ? "-" : restored.nodes.size() + "/"
                        + restored.wires.size()) + " against " + def.nodes.size() + "/" + def.wires.size());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void breakingACableReturnsThatCable(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.CABLE_BLOCK.get());
        CableBlockEntity cable = helper.getBlockEntity(HERE);
        cable.setType(CableType.LOSSY_128);
        helper.assertTrue(cable.getCableType() == CableType.LOSSY_128, "the wide cable is in place");

        List<ItemStack> drops = breakWithPlayer(helper);
        helper.assertTrue(drops.size() == 1, "the cable should come back, got " + describe(drops));
        if (drops.isEmpty()) {
            return;
        }
        ItemStack saved = drops.get(0);
        helper.assertTrue(saved.getItem() instanceof CableItem
                        && ((CableItem) saved.getItem()).getType() == CableType.LOSSY_128,
                "as the same width, got "
                        + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(saved.getItem()));
        helper.succeed();
    }

    /** The rack's disks are items of their own; a broken rack must not swallow a drive. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void breakingARackReturnsItsDisks(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(HERE);
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.MLC, 16 * 1024);
        helper.assertTrue(rack.insertDisk(disk), "the disk goes in");

        List<ItemStack> drops = breakWithPlayer(helper);
        long disks = drops.stream().filter(stack -> stack.getItem() instanceof SolidStateDiskItem).count();
        helper.assertTrue(disks == 1L, "the drive has to come back out, got " + describe(drops));
        helper.succeed();
    }

    /**
     * Remove the block with a player as the cause. The mock player is deliberately not placed in the level:
     * a level-resident mock has a fake connection, and Create broadcasts client packets each tick, which
     * throws at that connection and takes the headless test server down with it.
     */
    private static List<ItemStack> breakWithPlayer(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        BlockPos at = helper.absolutePos(HERE);
        int before = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(at).inflate(3)).size();
        helper.assertTrue(before == 0, "the test area should start clear, found " + before + " drops");
        helper.getLevel().destroyBlock(at, true, player);

        List<ItemStack> drops = new java.util.ArrayList<>();
        for (ItemEntity entity : helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(at).inflate(3))) {
            if (!entity.getItem().isEmpty()) {
                drops.add(entity.getItem().copy());
            }
            entity.discard();
        }
        return drops;
    }

    private static String describe(List<ItemStack> drops) {
        StringBuilder text = new StringBuilder(drops.size() + " drop(s): ");
        for (ItemStack stack : drops) {
            text.append(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()))
                    .append('x').append(stack.getCount()).append(' ');
        }
        return text.toString();
    }

    /**
     * A removal nobody swings at - a piston pushing the block away, an explosion, a command - runs the same
     * onRemove hook, so the chip has to survive that too rather than only the hand break.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aChipRemovedWithoutABreakerStillDrops(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity chip = helper.getBlockEntity(HERE);
        CircuitDef def = CircuitDef.blank("No Breaker");
        def.addNode("INPUT", "A", 0, 0, 3, 1);
        chip.setCircuit(def);

        BlockPos at = helper.absolutePos(HERE);
        helper.getLevel().destroyBlock(at, true, null);
        List<ItemStack> drops = new java.util.ArrayList<>();
        for (ItemEntity entity : helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(at).inflate(3))) {
            if (!entity.getItem().isEmpty()) {
                drops.add(entity.getItem().copy());
            }
            entity.discard();
        }
        helper.assertTrue(drops.size() == 1 && drops.get(0).getItem() instanceof CircuitItem,
                "the design must come back even with nobody swinging at it, got " + describe(drops));
        helper.succeed();
    }

    /**
     * Creative breaking is not harvesting. Vanilla gives nothing back for a creative click on any block, and a
     * cable that popped an item anyway filled the inventory with duplicates every time a player rearranged a run.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aCreativeBreakLeavesNothingOnTheGround(GameTestHelper helper) {
        BlockPos at = new BlockPos(2, 1, 2);
        helper.setBlock(at, LogicBlockMod.CABLE_BLOCK.get());
        // An in-level mock player cannot be used here: Create broadcasts to every player in the level each
        // tick, and a mock has no client to receive it, which takes the server down. The creative break is
        // therefore driven through the two hooks the game itself calls, in order.
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var level = helper.getLevel();
        var state = helper.getBlockState(at);
        level.getBlockState(helper.absolutePos(at)).getBlock()
                .playerWillDestroy(level, helper.absolutePos(at), state, player);
        level.destroyBlock(helper.absolutePos(at), false, player);
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(
                        net.minecraft.world.entity.item.ItemEntity.class,
                        new net.minecraft.world.phys.AABB(helper.absolutePos(at)).inflate(3)).isEmpty(),
                "no cable item is left lying where the block stood");
        helper.succeed();
    }

    /** A cable is thin but not absent: it records which way it runs and has a shape a crosshair can land on. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aCableHasAShapeOfItsOwn(GameTestHelper helper) {
        BlockPos at = new BlockPos(2, 1, 2);
        helper.setBlock(at, LogicBlockMod.CABLE_BLOCK.get());
        var state = helper.getBlockState(at);
        helper.assertTrue(state.hasProperty(CableBlock.FACES[net.minecraft.core.Direction.EAST.ordinal()]),
                "a cable records which faces it joins");
        var shape = state.getCollisionShape(helper.getLevel(), helper.absolutePos(at));
        helper.assertTrue(!shape.isEmpty(), "and it has a collision shape, got empty");
        helper.assertTrue(shape.max(net.minecraft.core.Direction.Axis.X) < 1.0
                        && shape.min(net.minecraft.core.Direction.Axis.X) > 0.0,
                "which is a core rather than a whole block, got " + shape.bounds());
        helper.succeed();
    }

    /**
     * A cable that water can carry off is not wiring, it is a flower. The block is thin and does not occlude,
     * which is exactly the shape vanilla lets a current into, so this pins that a flowing stream leaves a run
     * of cable standing.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 400)
    public static void waterDoesNotWashACableAway(GameTestHelper helper) {
        BlockPos at = new BlockPos(2, 1, 2);
        helper.setBlock(at, LogicBlockMod.CABLE_BLOCK.get());
        helper.assertTrue(helper.getBlockState(at).blocksMotion(),
                "a cable has to block motion, or water is allowed to occupy the space it sits in");
        helper.setBlock(at.west(), net.minecraft.world.level.block.Blocks.WATER);
        helper.startSequence().thenExecuteAfter(30, () -> {
            helper.assertTrue(helper.getBlockState(at).is(LogicBlockMod.CABLE_BLOCK.get()),
                    "the cable has to survive thirty ticks of water next to it, found "
                            + helper.getBlockState(at).getBlock());
            helper.succeed();
        });
    }
}
