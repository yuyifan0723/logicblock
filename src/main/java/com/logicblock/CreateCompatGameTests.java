package com.logicblock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The Create-facing half of the design, tested from the side that does not need Create. The text an external
 * display pulls is produced by the controller itself, and the two compat resources have to stay invisible
 * while Create is absent, which is the failure mode that would otherwise show up as recipes nobody can fill
 * and a class reference that crashes at registry time.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class CreateCompatGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    /** What Create's display linker is handed: the decoded message, line by line. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void theLinkedTextIsTheDecodedMessage(GameTestHelper helper) throws IOException {
        byte[] text = "STATUS: ONLINE\nBUILD 42 READY\n".getBytes(StandardCharsets.UTF_8);
        UUID bank = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(bank, 64 * 1024)) {
            for (int index = 0; index < text.length; index++) {
                store.writeByte(index, text[index] & 0xFF);
            }
            store.flush();
        }
        try {
            helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
            OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
            ResourceSource source = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 0L,
                    (long) text.length, ResourceSource.ORDER_LITTLE);
            helper.assertTrue(controller.bindSource(source), "the message must bind");
            helper.assertTrue(controller.mediaKind() == MediaFormat.Kind.TEXT,
                    "and read as text, got " + controller.mediaKind());
            helper.assertTrue(controller.decodedLines(helper.getLevel(), 8).equals(
                            java.util.List.of("STATUS: ONLINE", "BUILD 42 READY")),
                    "the linker has to see both lines, got "
                            + controller.decodedLines(helper.getLevel(), 8));
            helper.assertTrue(controller.decodedLines(helper.getLevel(), 1).size() == 1,
                    "and a display with one row gets one line");
        } finally {
            MemoryStore.delete(bank);
        }
        helper.succeed();
    }

    /** A picture is not a message: the linker must be offered nothing rather than a wall of glyphs. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aPictureOffersNoLinkedText(GameTestHelper helper) throws IOException {
        byte[] pixels = new byte[512];
        for (int index = 0; index < pixels.length; index++) {
            // Nothing in the printable range, so the detection cannot read this as a message.
            pixels[index] = (byte) (0x80 + index % 128);
        }
        UUID bank = UUID.randomUUID();
        try (MemoryStore store = MemoryStore.open(bank, 64 * 1024)) {
            for (int index = 0; index < pixels.length; index++) {
                store.writeByte(index, pixels[index] & 0xFF);
            }
            store.flush();
        }
        try {
            helper.setBlock(HERE, LogicBlockMod.OUTPUT_CONTROLLER.get());
            OutputControllerBlockEntity controller = helper.getBlockEntity(HERE);
            ResourceSource source = ResourceSource.range(ResourceSource.KIND_MEMORY, bank, 0L,
                    (long) pixels.length, ResourceSource.ORDER_LITTLE);
            helper.assertTrue(controller.bindSource(source), "the picture binds");
            helper.assertTrue(controller.mediaKind() == MediaFormat.Kind.IMAGE,
                    "detected as a picture, got " + controller.mediaKind());
            helper.assertTrue(controller.decodedLines(helper.getLevel(), 8).isEmpty(),
                    "so nothing is offered to a text display, got "
                            + controller.decodedLines(helper.getLevel(), 8));
        } finally {
            MemoryStore.delete(bank);
        }
        helper.succeed();
    }

    /**
     * The millstone table and the goggles tables all name Create, so they are gated on it being loaded:
     * without Create a player must not be shown a recipe they can never fill, and the compat serializer
     * must not be registered at all, since its recipe class reaches for a Create type.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void createOnlyRecipesStayHiddenWithoutCreate(GameTestHelper helper) {
        boolean create = net.neoforged.fml.ModList.get().isLoaded("create");
        var manager = helper.getLevel().getRecipeManager();
        for (String id : new String[] {"crystal_milling", "microscope_goggles", "microscope_aviation"}) {
            boolean present = manager.byKey(
                    ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, id)).isPresent();
            helper.assertTrue(present == create, id + " must load exactly when Create does, create="
                    + create + " present=" + present);
        }
        helper.assertTrue(net.minecraft.core.registries.BuiltInRegistries.RECIPE_SERIALIZER
                        .containsKey(ResourceLocation.parse("logicblock:milling_period")) == create,
                "and the compat serializer must follow the same gate, create=" + create);
        helper.succeed();
    }

    /**
     * The reduction itself lives in the core rather than in the compat class, because the compat class
     * cannot be loaded at all while Create is absent. This is that table's arithmetic: a quarter of what
     * a glass cutter takes, never past the minimum period, only ever on one of our blanks, and keeping
     * whatever else the blank carried.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void grindingTakesFourTicksOffABlank(GameTestHelper helper) {
        ItemStack defaultBlank = CrystalItem.withPeriod(CrystalItem.DEFAULT_PERIOD);
        helper.assertTrue(CrystalItem.canGrind(defaultBlank), "a fresh blank can be ground");
        helper.assertTrue(CrystalItem.getPeriod(CrystalItem.grind(defaultBlank))
                        == CrystalItem.DEFAULT_PERIOD - 4,
                "one pass takes four ticks off, got "
                        + CrystalItem.getPeriod(CrystalItem.grind(defaultBlank)));
        helper.assertTrue(4 * CrystalItem.GRIND_REDUCTION == CrystalItem.CUT_REDUCTION,
                "which is a quarter of what the cutter removes");

        ItemStack merged = CrystalItem.withPeriod(CrystalItem.DEFAULT_PERIOD * 2);
        helper.assertTrue(CrystalItem.getPeriod(CrystalItem.grind(merged)) == 252,
                "a merged blank grinds the same way, got "
                        + CrystalItem.getPeriod(CrystalItem.grind(merged)));

        ItemStack smallest = CrystalItem.withPeriod(CrystalItem.MIN_PERIOD);
        helper.assertTrue(!CrystalItem.canGrind(smallest) && CrystalItem.grind(smallest).isEmpty(),
                "but a blank at the floor refuses rather than clamping to the same period");
        helper.assertTrue(!CrystalItem.canGrind(new ItemStack(net.minecraft.world.item.Items.APPLE)),
                "and something that is not a blank is not grindable");

        ItemStack marked = CrystalItem.withPeriod(300);
        // Written through the same helper the period itself uses, because replacing the component outright
        // would take the period down with it - which is how this leg first went red.
        net.minecraft.world.item.component.CustomData.update(
                net.minecraft.core.component.DataComponents.CUSTOM_DATA, marked,
                tag -> tag.putInt("seed", 7));
        helper.assertTrue(CrystalItem.getPeriod(marked) == 300,
                "the extra data must not disturb the tuning, got " + CrystalItem.getPeriod(marked));
        ItemStack ground = CrystalItem.grind(marked);
        helper.assertTrue(CrystalItem.getPeriod(ground) == 296, "the period moves, got "
                + CrystalItem.getPeriod(ground));
        net.minecraft.world.item.component.CustomData carried =
                ground.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        helper.assertTrue(carried != null && carried.copyTag().getInt("seed") == 7,
                "and the blank is still the same piece of quartz, got " + carried);
        helper.succeed();
    }
}
