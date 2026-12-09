package com.logicblock;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class DiskGameTests {

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void enduranceNumbersFollowTheDocument(GameTestHelper helper) {
        helper.assertTrue(FlashGrade.MLC.enduranceWrites == 32000, "MLC should survive 32000 writes");
        helper.assertTrue(FlashGrade.SLC.enduranceWrites == 16000, "SLC is half of MLC");
        helper.assertTrue(FlashGrade.TLC.enduranceWrites == 8000, "TLC halves again");
        helper.assertTrue(FlashGrade.QLC.enduranceWrites == 4000, "QLC is the cheapest and shortest lived");
        helper.assertTrue(FlashGrade.byCableWidth(1) == FlashGrade.MLC
                        && FlashGrade.byCableWidth(2) == FlashGrade.SLC
                        && FlashGrade.byCableWidth(4) == FlashGrade.TLC
                        && FlashGrade.byCableWidth(8) == FlashGrade.QLC,
                "the lossless cable width must pick the grade");
        helper.succeed();
    }


    /**
     * The design does not just say a damaged page is unreliable, it says the unreliability grows: deeper
     * damage means both a higher chance of a wrong read and more bits wrong when it is. That ordering is
     * what makes a drive decay rather than simply fail, and nothing else here checks it.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void deeperDamageMeansMoreWrongBits(GameTestHelper helper) {
        int trials = 2000;
        int value = 0b1001_0110;
        int previousErrors = -1;
        int previousBits = -1;
        boolean ordered = true;
        for (int damage = 1; damage <= DiskWear.MAX_PAGE_DAMAGE; damage++) {
            java.util.Random random = new java.util.Random(0x5EEDL + damage);
            int errors = 0;
            int bits = 0;
            for (int trial = 0; trial < trials; trial++) {
                int read = DiskWear.readWithDamage(value, damage, random);
                if (read != value) {
                    errors++;
                    bits += Integer.bitCount(read ^ value);
                }
            }
            if (errors < previousErrors || (errors == previousErrors && bits <= previousBits)) {
                ordered = false;
            }
            previousErrors = errors;
            previousBits = bits;
            if (damage == DiskWear.MAX_PAGE_DAMAGE) {
                helper.assertTrue(errors > trials / 4,
                        "level " + damage + " must be clearly broken, wrong " + errors + "/" + trials);
                helper.assertTrue(bits / Math.max(1, errors) >= 2,
                        "and wrong by more than one bit on average, got "
                                + bits / Math.max(1, errors));
            }
        }
        helper.assertTrue(ordered, "deeper damage may never read cleaner than shallower damage");

        // The ruler itself: level one has to be gentler than level eight, or the ordering above is vacuous.
        java.util.Random gentle = new java.util.Random(7L);
        java.util.Random harsh = new java.util.Random(7L);
        int lightErrors = 0;
        int heavyErrors = 0;
        for (int trial = 0; trial < trials; trial++) {
            if (DiskWear.readWithDamage(value, 1, gentle) != value) {
                lightErrors++;
            }
            if (DiskWear.readWithDamage(value, DiskWear.MAX_PAGE_DAMAGE, harsh) != value) {
                heavyErrors++;
            }
        }
        helper.assertTrue(lightErrors < heavyErrors,
                "level one must be milder than level eight, got " + lightErrors + " against " + heavyErrors);
        helper.assertTrue(lightErrors > 0, "and level one must still be able to read wrong, got "
                + lightErrors);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void wornFlashStartsLosingPages(GameTestHelper helper) {
        Random alwaysDamaging = new Random(1L) {
            @Override
            public double nextDouble() {
                return 0.0;
            }
        };
        Random neverDamaging = new Random(1L) {
            @Override
            public double nextDouble() {
                return 0.999;
            }
        };

        helper.assertTrue(!DiskWear.shouldDamagePage(32000, 32000, alwaysDamaging),
                "inside the budget nothing may be damaged");
        helper.assertTrue(DiskWear.shouldDamagePage(32001, 32000, alwaysDamaging),
                "past the budget a write may damage a page");
        helper.assertTrue(!DiskWear.shouldDamagePage(32001, 32000, neverDamaging),
                "the 0.05 percent chance must be rare");

        int damage = 0;
        for (int i = 0; i < 40; i++) {
            damage = DiskWear.nextDamage(damage);
        }
        helper.assertTrue(damage == DiskWear.MAX_PAGE_DAMAGE,
                "damage must cap at " + DiskWear.MAX_PAGE_DAMAGE + ", got " + damage);

        Random random = new Random(7L);
        helper.assertTrue(DiskWear.readWithDamage(0x5A, 0, random) == 0x5A,
                "an undamaged page reads back exactly");
        int differs = 0;
        for (int i = 0; i < 200; i++) {
            if (DiskWear.readWithDamage(0x5A, DiskWear.MAX_PAGE_DAMAGE, random) != 0x5A) {
                differs++;
            }
        }
        helper.assertTrue(differs > 0, "deep damage has to corrupt reads sometimes, got " + differs);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void diskFormatsAndStoresFiles(GameTestHelper helper) {
        ItemStack disk = SolidStateDiskItem.create(FlashGrade.MLC, 64 * 1024);
        try {
            helper.assertTrue(!SolidStateDiskItem.isFormatted(disk), "a new disk starts unformatted");
            SolidStateDiskItem.format(disk);
            helper.assertTrue(SolidStateDiskItem.isFormatted(disk), "formatting must be recorded");

            byte[] payload = "MOMO-TALK BOOTLOADER".getBytes(StandardCharsets.UTF_8);
            try (DiskStore store = SolidStateDiskItem.store(disk)) {
                store.writeFile("BOOT", payload);
                byte[] read = store.readFile("BOOT");
                helper.assertTrue(read != null && new String(read, StandardCharsets.UTF_8).equals("MOMO-TALK BOOTLOADER"),
                        "the file must read back unchanged");
                List<String> names = store.listFiles();
                helper.assertTrue(names.toString().contains("BOOT"), "directory should list BOOT, got " + names);
                helper.assertTrue(store.bytesOnDisk() < 64 * 1024,
                        "unused pages must not occupy space, file is " + store.bytesOnDisk() + " bytes");
            }
        } catch (IOException e) {
            helper.fail("io problem: " + e);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void mixedGradesAreRefused(GameTestHelper helper) {
        GradeRecipe recipe = null;
        for (var holder : helper.getLevel().getRecipeManager().getAllRecipesFor(
                net.minecraft.world.item.crafting.RecipeType.CRAFTING)) {
            if (holder.value() instanceof GradeRecipe candidate
                    && candidate.getResultItem(helper.getLevel().registryAccess())
                    .is(LogicBlockMod.STORAGE_UNIT.get())) {
                recipe = candidate;
                break;
            }
        }
        helper.assertTrue(recipe != null, "no storage unit recipe registered");

        List<ItemStack> cells = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            cells.add(FlashCellItem.withGrade(FlashGrade.MLC));
        }
        cells.add(6, new ItemStack(net.minecraft.world.item.Items.REDSTONE));
        CraftingInput uniform = CraftingInput.of(3, 3, cells);
        helper.assertTrue(recipe.matches(uniform, helper.getLevel()), "eight identical cells must craft");
        helper.assertTrue(StorageUnitItem.getGrade(recipe.assemble(uniform,
                helper.getLevel().registryAccess())) == FlashGrade.MLC, "the grade must be inherited");

        cells.set(0, FlashCellItem.withGrade(FlashGrade.QLC));
        CraftingInput mixed = CraftingInput.of(3, 3, cells);
        helper.assertTrue(!recipe.matches(mixed, helper.getLevel()), "mixed grades must be refused");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void highThroughputCableCarriesDataWithoutLoss(GameTestHelper helper) {
        BlockPos chip = new BlockPos(0, 1, 2);
        helper.setBlock(chip, LogicBlockMod.CIRCUIT_BLOCK.get());
        CircuitBlockEntity emitter = helper.getBlockEntity(chip);
        CircuitDef def = CircuitDef.blank("Wide");
        CircuitDef.Node in = def.addNode("INPUT", "A", 0, 0, 0, 4);
        CircuitDef.Node out = def.addNode("OUTPUT", "Y", 120, 0, 3, 4);
        for (int bit = 0; bit < 4; bit++) {
            def.connect(CircuitDef.End.of(in.id, "y", bit), CircuitDef.End.of(out.id, "a", bit));
        }
        emitter.setCircuit(def);
        emitter.setFaceColor(Direction.DOWN.ordinal(), 0);
        emitter.setFaceColor(Direction.EAST.ordinal(), 3);
        helper.setBlock(chip.below(), Blocks.REDSTONE_BLOCK);

        CableBlockEntity far = null;
        for (int step = 1; step <= 6; step++) {
            helper.setBlock(chip.east(step), LogicBlockMod.CABLE_BLOCK.get());
            CableBlockEntity cable = helper.getBlockEntity(chip.east(step));
            cable.setType(CableType.HIGH_THROUGHPUT);
            far = cable;
        }
        CableBlockEntity end = far;

        helper.startSequence()
                .thenExecuteAfter(10, () -> helper.assertTrue(
                        end.getValue().equals(BigInteger.valueOf(15)),
                        "a high throughput bus must not decay, got " + end.getValue()))
                .thenSucceed();
    }
}
