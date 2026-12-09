package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Gate programmed input and output semantics, which is what the design asks storage machines to have:
 * a drawn circuit sits between the bus word and whatever the machine does with it.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class ProgramGameTests {
    private static final BlockPos HERE = new BlockPos(1, 1, 1);

    /** A chip with no gates in it is still a program, which is the case that must not surprise anyone. */
    private static ItemStack chip(CircuitDef def) {
        return CircuitItem.create(def, new int[6]);
    }

    private static CircuitDef swapProgram() {
        CircuitDef def = CircuitDef.blank("swap");
        CircuitDef.Node lo = def.addNode("INPUT", "lo", 20, 30, 3, 1);
        CircuitDef.Node hi = def.addNode("INPUT", "hi", 20, 90, 4, 1);
        CircuitDef.Node page = def.addNode("OUTPUT", "page", 220, 60, 2, 2);
        def.connect(CircuitDef.End.of(lo.id, "y", 0), CircuitDef.End.of(page.id, "a", 1));
        def.connect(CircuitDef.End.of(hi.id, "y", 0), CircuitDef.End.of(page.id, "a", 0));
        def.refreshPorts();
        return def;
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void anUnprogrammedMachineTakesItsWordAsItComes(GameTestHelper helper) {
        MachineProgram.Slot slot = new MachineProgram.Slot();
        helper.assertTrue(slot.isEmpty(), "a fresh slot holds nothing");
        helper.assertTrue("raw".equals(slot.label()), "and says so, got " + slot.label());
        BigInteger word = BigInteger.valueOf(0xDEADBEEFL & 0xFFFFFFFFL);
        helper.assertTrue(word.equals(slot.apply(word)), "the word passes straight through");
        helper.assertTrue(!slot.install(ItemStack.EMPTY), "nothing cannot be installed");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void aDesignBecomesAWordTransform(GameTestHelper helper) {
        MachineProgram program = MachineProgram.of(chip(swapProgram()));
        helper.assertTrue(program != null, "the swap design is a usable program");
        if (program == null) {
            return;
        }
        helper.assertTrue(program.inputBits() == 2 && program.outputBits() == 2,
                "two bits in, two bits out, got " + program.inputBits() + '/' + program.outputBits());
        helper.assertTrue(program.apply(BigInteger.ONE).intValue() == 2,
                "the low bit goes to the high end, got " + program.apply(BigInteger.ONE));
        helper.assertTrue(program.apply(BigInteger.valueOf(2)).intValue() == 1,
                "and the other way round");
        helper.assertTrue(program.apply(BigInteger.valueOf(3)).intValue() == 3, "all ones stays all ones");
        helper.assertTrue(program.describe().contains("page:2"), "the label names its ports, got "
                + program.describe());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theRackSeeksWhereTheBusPoints(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(HERE);
        rack.insertDisk(SolidStateDiskItem.create(FlashGrade.MLC, 4 * DiskStore.PAGE_SIZE));

        rack.seek(BigInteger.valueOf(2));
        helper.assertTrue(rack.viewOffset() == 2 * DiskStore.PAGE_SIZE,
                "an unprogrammed rack reads the word as a page, got " + rack.viewOffset());
        helper.assertTrue(rack.emittedValueForFace(rack.outputFace(), 32).intValue() == 2,
                "and tells the bus where it is");
        helper.assertTrue(rack.emittedValueForFace((rack.outputFace() + 1) % 6, 32) == null,
                "but only on the face it was given");
        rack.seek(BigInteger.valueOf(9));
        helper.assertTrue(rack.viewOffset() == DiskStore.PAGE_SIZE,
                "a page past the end wraps rather than falling off the disk, got " + rack.viewOffset());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aProgrammedRackReadsTheWordItsOwnWay(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(HERE);
        rack.insertDisk(SolidStateDiskItem.create(FlashGrade.TLC, 4 * DiskStore.PAGE_SIZE));

        helper.assertTrue(!rack.installProgram(new ItemStack(net.minecraft.world.item.Items.STONE)),
                "a rock is not a design");
        helper.assertTrue(rack.installProgram(chip(swapProgram())), "the chip is");
        helper.assertTrue(rack.programLabel().contains("swap"), "and the panel can name it, got "
                + rack.programLabel());

        rack.seek(BigInteger.ONE);
        helper.assertTrue(rack.viewOffset() == 2 * DiskStore.PAGE_SIZE,
                "bit zero now means page two, got " + rack.viewOffset());
        helper.succeed();
    }

    /** The bank decodes a command layout, so what the program emits is what it acts on. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aBankDecodesWhatItsProgramEmits(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.MEMORY_BANK.get());
        MemoryBankBlockEntity bank = helper.getBlockEntity(HERE);
        bank.installStick(MemoryStickItem.withSize(16 * 1024));
        BigInteger read = MemoryBankBlockEntity.command(MemoryBankBlockEntity.OPCODE_READ, 9, true, 0);
        helper.assertTrue(read.equals(bank.programmedWord(read)), "unprogrammed is straight through");

        CircuitDef narrow = CircuitDef.blank("narrow");
        CircuitDef.Node word = narrow.addNode("INPUT", "word", 20, 30, 3, 32);
        CircuitDef.Node low = narrow.addNode("OUTPUT", "low", 240, 30, 2, 4);
        narrow.connect(CircuitDef.End.of(word.id, "y", 0), CircuitDef.End.of(low.id, "a", 0));
        narrow.refreshPorts();
        helper.assertTrue(bank.installProgram(chip(narrow)), "a narrow design installs");
        BigInteger shaped = bank.programmedWord(read);
        helper.assertTrue(shaped.intValue() == 1, "the machine sees one bit, got " + shaped);
        helper.assertTrue(!shaped.testBit(24), "and the enable bit is gone with the rest");
        helper.assertTrue(bank.programLabel().contains("low:4"), "the panel shows the shape, got "
                + bank.programLabel());
        MemoryStore.delete(bank.storeId());
        helper.succeed();
    }

    /** The design itself stays server side, so a chunk sync must carry the label without the schematic. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void onlyTheLabelTravelsToTheClient(GameTestHelper helper) {
        helper.setBlock(HERE, LogicBlockMod.DISK_RACK.get());
        DiskRackBlockEntity rack = helper.getBlockEntity(HERE);
        rack.insertDisk(SolidStateDiskItem.create(FlashGrade.SLC, 4 * DiskStore.PAGE_SIZE));
        rack.installProgram(chip(swapProgram()));

        net.minecraft.nbt.CompoundTag update = rack.getUpdateTag(helper.getLevel().registryAccess());
        helper.assertTrue(!update.contains("Program"), "the schematic is not in the sync tag");
        helper.assertTrue(update.getString("ProgramLabel").contains("swap"),
                "but the label is, got " + update.getString("ProgramLabel"));

        net.minecraft.nbt.CompoundTag saved = new net.minecraft.nbt.CompoundTag();
        rack.saveAdditional(saved, helper.getLevel().registryAccess());
        helper.assertTrue(saved.contains("Program"), "the disk copy keeps the design");

        DiskRackBlockEntity reloaded = new DiskRackBlockEntity(helper.absolutePos(HERE),
                LogicBlockMod.DISK_RACK.get().defaultBlockState());
        reloaded.loadAdditional(saved, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.programLabel().contains("swap"), "and it comes back");
        reloaded.seek(BigInteger.ONE);
        helper.assertTrue(reloaded.viewOffset() == 2 * DiskStore.PAGE_SIZE,
                "still acting on the restored program, got " + reloaded.viewOffset());
        helper.succeed();
    }
}
