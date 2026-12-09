package com.logicblock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The design lets an input controller read an item, not only a wire: a vanilla drop gives the machine a
 * number or a text label, which is what Create's display linker does with the same object. The Create half
 * of that sentence needs the mod on the classpath; the vanilla half does not, so it is tested here against
 * real world ticks and a real entity.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class ItemSourceGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    /**
     * Bind by hand. A controller left to scan for itself reaches ten blocks, which in a game test world is
     * close enough to steal the neighbouring structure's register and make its test fail for the wrong
     * reason.
     */
    private static void bind(GameTestHelper helper, InputControllerBlockEntity controller, BlockPos sink) {
        helper.assertTrue(controller.bind(helper.absolutePos(sink)),
                "the machine at " + sink + " must be bindable");
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void theInputControllerCountsAVanillaItemDrop(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos sinkPos = HERE.east(2);
        helper.setBlock(sinkPos, LogicBlockMod.SHIFT_REGISTER.get());
        bind(helper, controller, sinkPos);
        helper.assertTrue(controller.sourceMode() == InputControllerBlockEntity.SOURCE_BUS,
                "the input face is the default source");
        drop(helper, HERE.east(1), new ItemStack(Items.APPLE, 12));
        controller.cycleSource(helper.getLevel());
        helper.assertTrue(controller.sourceMode() == InputControllerBlockEntity.SOURCE_ITEM_COUNT,
                "one press switches to counting the item");

        helper.startSequence().thenExecuteAfter(3, () -> {
            helper.assertTrue(helper.absolutePos(sinkPos).equals(controller.bound()),
                    "the register across the room should be the binding, got " + controller.bound());
            helper.assertTrue(controller.lastWord().intValue() == 12,
                    "the drop's stack size should be the word, got " + controller.lastWord());
            helper.assertTrue(controller.wordsDelivered() >= 1, "and it must reach the register");
            helper.assertTrue(controller.sourceLabel(helper.getLevel()).equals("count apple x12"),
                    "the panel has to say which item, got "
                            + controller.sourceLabel(helper.getLevel()));
            helper.succeed();
        });
    }

    /** Text mode writes the item's identifier into the capture region, which is how a screen shows it. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void theInputControllerWritesAnItemLabel(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos bankPos = HERE.east(3);
        helper.setBlock(bankPos, LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(bankPos);
        controller.setCapture(List.of(
                new Segment(Segment.KIND_MEMORY, bank.storeId().toString(), 0L, 64)));
        bind(helper, controller, bankPos);
        drop(helper, HERE.east(1), new ItemStack(Items.GOLDEN_CARROT, 3));
        controller.cycleSource(helper.getLevel());
        controller.cycleSource(helper.getLevel());
        helper.assertTrue(controller.sourceMode() == InputControllerBlockEntity.SOURCE_ITEM_TEXT,
                "the second press asks for text");

        helper.startSequence().thenExecuteAfter(3, () -> {
            String written = firstLabel(helper, bank);
            helper.assertTrue(written.equals("minecraft:golden_carrot"),
                    "the identifier should be stored as text, got \"" + written + "\"");
            helper.assertTrue(controller.capturedBytes() >= written.length(),
                    "and the capture counter should follow, got " + controller.capturedBytes());
            helper.succeed();
        });
    }

    /** A picked up drop is replaced by the next one in reach, so a line keeps reporting. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aVanishedDropIsReplacedByTheNextOne(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos sinkPos = HERE.east(2);
        helper.setBlock(sinkPos, LogicBlockMod.SHIFT_REGISTER.get());
        bind(helper, controller, sinkPos);
        controller.cycleSource(helper.getLevel());
        ItemEntity first = drop(helper, HERE.east(1), new ItemStack(Items.IRON_INGOT, 5));

        helper.startSequence()
                .thenExecuteAfter(3, () -> helper.assertTrue(controller.lastWord().intValue() == 5,
                        "the first drop counts five, got " + controller.lastWord()))
                .thenExecute(() -> {
                    first.discard();
                    drop(helper, HERE.east(1).south(), new ItemStack(Items.WHEAT, 7));
                })
                .thenExecuteAfter(4, () -> {
                    helper.assertTrue(controller.lastWord().intValue() == 7,
                            "the next drop in reach takes over, got " + controller.lastWord());
                    helper.assertTrue(controller.sourceLabel(helper.getLevel()).contains("wheat x7"),
                            "and the label follows, got " + controller.sourceLabel(helper.getLevel()));
                    helper.succeed();
                });
    }

    /** Nothing to read is zero rather than a stuck value, and the bus still works when switched back. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void noDropMeansNoNumber(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos sinkPos = HERE.east(2);
        helper.setBlock(sinkPos, LogicBlockMod.SHIFT_REGISTER.get());
        bind(helper, controller, sinkPos);
        ItemEntity drop = drop(helper, HERE.east(1), new ItemStack(Items.EGG, 4));
        controller.cycleSource(helper.getLevel());

        helper.startSequence()
                .thenExecuteAfter(3, () -> helper.assertTrue(controller.lastWord().intValue() == 4,
                        "the drop is read first, got " + controller.lastWord()))
                .thenExecute(() -> drop.discard())
                .thenExecuteAfter(4, () -> {
                    helper.assertTrue(controller.lastWord().intValue() == 0,
                            "an empty air should read as zero, got " + controller.lastWord());
                    helper.assertTrue(controller.sourceLabel(helper.getLevel()).equals("count -"),
                            "and say so, got " + controller.sourceLabel(helper.getLevel()));
                    helper.succeed();
                });
    }

    private static ItemEntity drop(GameTestHelper helper, BlockPos relative, ItemStack stack) {
        BlockPos at = helper.absolutePos(relative);
        ItemEntity drop = new ItemEntity(helper.getLevel(), at.getX() + 0.5D, at.getY() + 0.5D,
                at.getZ() + 0.5D, stack);
        drop.setNoGravity(true);
        drop.setDeltaMovement(Vec3.ZERO);
        helper.getLevel().addFreshEntity(drop);
        return drop;
    }

    /**
     * The design names Create items as an input source as well. Nothing in the reader asks which mod an
     * item came from, so this is the proof: a block item from our own namespace reads identically to what
     * an added mod's item will, which is why that half of the requirement costs no dependency.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void theSourceIsNotFussyAboutWhoseItemItIs(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.INPUT_CONTROLLER.get());
        InputControllerBlockEntity controller = helper.getBlockEntity(HERE);
        BlockPos sinkPos = HERE.east(2);
        helper.setBlock(sinkPos, LogicBlockMod.SHIFT_REGISTER.get());
        bind(helper, controller, sinkPos);
        drop(helper, HERE.east(1), new ItemStack(LogicBlockMod.CABLE_BOX_ITEM.get(), 3));
        controller.cycleSource(helper.getLevel());

        helper.startSequence().thenExecuteAfter(3, () -> {
            helper.assertTrue(controller.lastWord().intValue() == 3,
                    "a non vanilla item counts like any other, got " + controller.lastWord());
            helper.assertTrue(controller.sourceLabel(helper.getLevel()).equals("count cable_box x3"),
                    "and its own namespace is what gets named, got "
                            + controller.sourceLabel(helper.getLevel()));
            helper.succeed();
        });
    }

    private static String firstLabel(GameTestHelper helper, MemoryBankBlockEntity bank) {
        bank.invalidateCache();
        StringBuilder text = new StringBuilder();
        try (MemoryStore store = MemoryStore.open(bank.storeId(), 64 * 1024)) {
            for (int index = 0; index < 64; index++) {
                int value = store.readByte(index);
                if (value <= 0) {
                    break;
                }
                text.append((char) value);
            }
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        }
        return text.toString();
    }
}
