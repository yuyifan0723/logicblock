package com.logicblock;

import com.mojang.logging.LogUtils;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

@Mod(LogicBlockMod.MODID)
public class LogicBlockMod {
    public static final String MODID = "logicblock";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MODID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);
    public static final DeferredRegister<net.minecraft.world.item.crafting.RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, MODID);
    public static final DeferredRegister<net.minecraft.advancements.CriterionTrigger<?>> TRIGGERS =
            DeferredRegister.create(net.minecraft.core.registries.BuiltInRegistries.TRIGGER_TYPES, MODID);

    /** One trigger for the storage trophies; the event name selects which one fires. */
    public static final DeferredHolder<net.minecraft.advancements.CriterionTrigger<?>, StorageEventTrigger>
            STORAGE_EVENT = TRIGGERS.register("storage_event",
            () -> new StorageEventTrigger(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(MODID, "storage_event")));

    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>,
            PeriodRecipe.Serializer> PERIOD_RECIPE_SERIALIZER = RECIPE_SERIALIZERS.register("period",
            PeriodRecipe.Serializer::new);

    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>,
            GradeRecipe.Serializer> GRADE_RECIPE_SERIALIZER = RECIPE_SERIALIZERS.register("grade_transfer",
            GradeRecipe.Serializer::new);

    public static final DeferredBlock<CircuitBlock> CIRCUIT_BLOCK = BLOCKS.register("circuit_block",
            () -> new CircuitBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(2.0F, 6.0F)
                    .sound(SoundType.METAL).noOcclusion()));

    public static final DeferredBlock<ChipTableBlock> CHIP_TABLE = BLOCKS.register("chip_table",
            () -> new ChipTableBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(3.0F, 6.0F)
                    .sound(SoundType.METAL).noOcclusion()));

    public static final DeferredBlock<CableBlock> CABLE_BLOCK = BLOCKS.register("cable",
            () -> new CableBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(0.4F)
                    // Redstone cable is drawn cable on a stone core, so it sounds like the block it is laid
                    // on rather than like a crystal, which the amethyst default made every click ring.
                    .sound(SoundType.STONE)
                    // noCollission is deliberately absent. That flag is what stops a state blocking motion,
                    // and a block which does not block motion is one water may occupy - which is how a
                    // flowing stream used to carry a whole cable run away. The thin collision shape on
                    // CableBlock is what keeps the run walkable instead. forceSolidOn says so outright,
                    // because solidity is otherwise measured from the collision shape, and a thin core
                    // would read as a block water is free to take over.
                    .noOcclusion()
                    .forceSolidOn()));

    public static final DeferredBlock<CableBoxBlock> CABLE_BOX = BLOCKS.register("cable_box",
            () -> new CableBoxBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0F, 6.0F)
                    .sound(SoundType.LANTERN).noOcclusion()));

    public static final DeferredItem<BlockItem> CABLE_BOX_ITEM = ITEMS.register("cable_box",
            () -> new BlockItem(CABLE_BOX.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CableBoxBlockEntity>> CABLE_BOX_ENTITY =
            BLOCK_ENTITIES.register("cable_box", () -> BlockEntityType.Builder
                    .of(CableBoxBlockEntity::new, CABLE_BOX.get())
                    .build(null));

    public static final DeferredHolder<MenuType<?>, MenuType<CableBoxMenu>> CABLE_BOX_MENU =
            MENUS.register("cable_box", () -> IMenuTypeExtension.create(CableBoxMenu::new));

    public static final java.util.Map<CableType, DeferredItem<CableItem>> CABLE_ITEMS =
            new java.util.EnumMap<>(CableType.class);

    static {
        for (CableType type : CableType.values()) {
            CABLE_ITEMS.put(type, ITEMS.register(type.itemName(),
                    () -> new CableItem(type, CABLE_BLOCK.get(), new Item.Properties())));
        }
    }

    @Nullable
    public static ItemStack cableItemStack(CableType type) {
        DeferredItem<CableItem> item = CABLE_ITEMS.get(type);
        return item == null ? null : new ItemStack(item.get());
    }

    public static final DeferredItem<BlockItem> CHIP_TABLE_ITEM = ITEMS.register("chip_table",
            () -> new BlockItem(CHIP_TABLE.get(), new Item.Properties()));

    public static final DeferredItem<CircuitItem> LOGIC_CIRCUIT = ITEMS.register("logic_circuit",
            () -> new CircuitItem(CIRCUIT_BLOCK.get(), new Item.Properties().stacksTo(1)));

    public static final DeferredItem<WrenchItem> LOGIC_WRENCH = ITEMS.register("logic_wrench",
            () -> new WrenchItem(new Item.Properties().stacksTo(1)));

    // Materials for display panels. The chain is deliberately magical rather than chemical:
    // redstone + glowstone makes glittering dust, and brewing it with a strong healing
    // potion yields a liquid crystal bottle (see ModBrewing).
    public static final DeferredBlock<GlitteringRedstoneBlock> GLITTERING_REDSTONE = BLOCKS.register("glittering_redstone",
            () -> new GlitteringRedstoneBlock(BlockBehaviour.Properties.of()
                    .noCollission()
                    .strength(0.1F)
                    .sound(SoundType.SAND)
                    .noOcclusion()));

    public static final DeferredItem<BlockItem> GLITTERING_REDSTONE_DUST = ITEMS.register("glittering_redstone_dust",
            () -> new BlockItem(GLITTERING_REDSTONE.get(), new Item.Properties()));

    public static final DeferredItem<LiquidCrystalBottleItem> LIQUID_CRYSTAL_BOTTLE = ITEMS.register("liquid_crystal_bottle",
            () -> new LiquidCrystalBottleItem(new Item.Properties()
                    .stacksTo(16)
                    .rarity(net.minecraft.world.item.Rarity.UNCOMMON)));

    public static final DeferredBlock<OscillatorBlock> OSCILLATOR = BLOCKS.register("oscillator",
            () -> new OscillatorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.TERRACOTTA_LIGHT_BLUE)
                    .strength(2.5F, 8.0F)
                    .sound(SoundType.AMETHYST).noOcclusion()));

    public static final DeferredItem<OscillatorItem> OSCILLATOR_ITEM = ITEMS.register("oscillator",
            () -> new OscillatorItem(OSCILLATOR.get(), new Item.Properties().stacksTo(1)));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<OscillatorBlockEntity>> OSCILLATOR_ENTITY =
            BLOCK_ENTITIES.register("oscillator", () -> BlockEntityType.Builder
                    .of(OscillatorBlockEntity::new, OSCILLATOR.get())
                    .build(null));

    public static final DeferredBlock<RepeaterBlock> REPEATER = BLOCKS.register("signal_repeater",
            () -> new RepeaterBlock(net.minecraft.world.level.block.state.BlockBehaviour.Properties.of()
                    .mapColor(net.minecraft.world.level.material.MapColor.COLOR_ORANGE)
                    .strength(2.0F, 6.0F)
                    .sound(net.minecraft.world.level.block.SoundType.STONE).noOcclusion()));

    public static final DeferredItem<BlockItem> REPEATER_ITEM = ITEMS.register("signal_repeater",
            () -> new BlockItem(REPEATER.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RepeaterBlockEntity>> REPEATER_ENTITY =
            BLOCK_ENTITIES.register("signal_repeater", () -> BlockEntityType.Builder
                    .of(RepeaterBlockEntity::new, REPEATER.get())
                    .build(null));

    public static final DeferredBlock<ShiftRegisterBlock> SHIFT_REGISTER = BLOCKS.register("shift_register",
            () -> new ShiftRegisterBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.0F, 9.0F)
                    .sound(SoundType.METAL).noOcclusion()));

    public static final DeferredItem<BlockItem> SHIFT_REGISTER_ITEM = ITEMS.register("shift_register",
            () -> new BlockItem(SHIFT_REGISTER.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ShiftRegisterBlockEntity>> SHIFT_REGISTER_ENTITY =
            BLOCK_ENTITIES.register("shift_register", () -> BlockEntityType.Builder
                    .of(ShiftRegisterBlockEntity::new, SHIFT_REGISTER.get())
                    .build(null));

    public static final DeferredHolder<MenuType<?>, MenuType<RegisterMenu>> SHIFT_REGISTER_MENU =
            MENUS.register("shift_register", () -> IMenuTypeExtension.create(RegisterMenu::new));

    public static final DeferredItem<Item> CERAMIC_CAPACITOR = ITEMS.register("ceramic_capacitor",
            () -> new Item(new Item.Properties()));

    public static final DeferredItem<Item> MEMORY_DIE = ITEMS.register("memory_die",
            () -> new Item(new Item.Properties()));

    public static final DeferredItem<MemoryStickItem> MEMORY_STICK = ITEMS.register("memory_stick",
            () -> new MemoryStickItem(new Item.Properties().stacksTo(16)));

    public static final DeferredBlock<MemoryBankBlock> MEMORY_BANK = BLOCKS.register("memory_bank",
            () -> new MemoryBankBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.0F, 9.0F)
                    .sound(SoundType.METAL).noOcclusion()));

    public static final DeferredItem<BlockItem> MEMORY_BANK_ITEM = ITEMS.register("memory_bank",
            () -> new BlockItem(MEMORY_BANK.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MemoryBankBlockEntity>> MEMORY_BANK_ENTITY =
            BLOCK_ENTITIES.register("memory_bank", () -> BlockEntityType.Builder
                    .of(MemoryBankBlockEntity::new, MEMORY_BANK.get())
                    .build(null));

    public static final DeferredHolder<MenuType<?>, MenuType<MemoryBankMenu>> MEMORY_BANK_MENU =
            MENUS.register("memory_bank", () -> IMenuTypeExtension.create(MemoryBankMenu::new));

    public static final DeferredItem<FlashCellItem> FLASH_CELL = ITEMS.register("flash_cell",
            () -> new FlashCellItem(new Item.Properties().stacksTo(64)));

    public static final DeferredItem<StorageUnitItem> STORAGE_UNIT = ITEMS.register("storage_unit",
            () -> new StorageUnitItem(new Item.Properties().stacksTo(64)));

    public static final DeferredItem<SolidStateDiskItem> SOLID_STATE_DISK = ITEMS.register("solid_state_disk",
            () -> new SolidStateDiskItem(new Item.Properties().stacksTo(1)));

    public static final DeferredBlock<DiskRackBlock> DISK_RACK = BLOCKS.register("disk_rack",
            () -> new DiskRackBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.5F, 9.0F)
                    .sound(SoundType.METAL).noOcclusion()));

    public static final DeferredItem<BlockItem> DISK_RACK_ITEM = ITEMS.register("disk_rack",
            () -> new BlockItem(DISK_RACK.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DiskRackBlockEntity>> DISK_RACK_ENTITY =
            BLOCK_ENTITIES.register("disk_rack", () -> BlockEntityType.Builder
                    .of(DiskRackBlockEntity::new, DISK_RACK.get())
                    .build(null));

    public static final DeferredHolder<MenuType<?>, MenuType<DiskRackMenu>> DISK_RACK_MENU =
            MENUS.register("disk_rack", () -> IMenuTypeExtension.create(DiskRackMenu::new));

    public static final DeferredBlock<TerminalBlock> TERMINAL = BLOCKS.register("terminal",
            () -> new TerminalBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.5F, 9.0F)
                    .sound(SoundType.STONE).noOcclusion()));

    public static final DeferredItem<BlockItem> TERMINAL_ITEM = ITEMS.register("terminal",
            () -> new BlockItem(TERMINAL.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TerminalBlockEntity>> TERMINAL_ENTITY =
            BLOCK_ENTITIES.register("terminal", () -> BlockEntityType.Builder
                    .of(TerminalBlockEntity::new, TERMINAL.get())
                    .build(null));

    public static final DeferredHolder<MenuType<?>, MenuType<TerminalMenu>> TERMINAL_MENU =
            MENUS.register("terminal", () -> IMenuTypeExtension.create(TerminalMenu::new));

    public static final DeferredItem<MicroscopeItem> MICROSCOPE = ITEMS.register("microscope",
            () -> new MicroscopeItem(MicroscopeMaterials.MATERIAL, new Item.Properties()
                    .stacksTo(1)
                    .rarity(net.minecraft.world.item.Rarity.UNCOMMON)));

    public static final DeferredBlock<MouseBlock> MOUSE = BLOCKS.register("mouse",
            () -> new MouseBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.5F, 7.0F)
                    .sound(SoundType.METAL).noOcclusion()));

    public static final DeferredItem<BlockItem> MOUSE_ITEM = ITEMS.register("mouse",
            () -> new BlockItem(MOUSE.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MouseBlockEntity>> MOUSE_ENTITY =
            BLOCK_ENTITIES.register("mouse", () -> BlockEntityType.Builder
                    .of(MouseBlockEntity::new, MOUSE.get())
                    .build(null));

    public static final DeferredItem<GoggleMicroscopeItem> MICROSCOPE_GOGGLES = ITEMS.register("microscope_goggles",
            () -> new GoggleMicroscopeItem(MicroscopeMaterials.MATERIAL, "engineer",
                    new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.UNCOMMON)));

    public static final DeferredItem<GoggleMicroscopeItem> MICROSCOPE_AVIATION_GOGGLES =
            ITEMS.register("microscope_aviation_goggles",
            () -> new GoggleMicroscopeItem(MicroscopeMaterials.MATERIAL, "aviation",
                    new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.RARE)));

    public static final DeferredBlock<ScreenBlock> SCREEN = BLOCKS.register("screen",
            () -> new ScreenBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.0F, 9.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion().forceSolidOn()));

    public static final DeferredItem<BlockItem> SCREEN_ITEM = ITEMS.register("screen",
            () -> new BlockItem(SCREEN.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ScreenBlockEntity>> SCREEN_ENTITY =
            BLOCK_ENTITIES.register("screen", () -> BlockEntityType.Builder
                    .of(ScreenBlockEntity::new, SCREEN.get())
                    .build(null));

    public static final DeferredBlock<OutputControllerBlock> OUTPUT_CONTROLLER = BLOCKS.register("output_controller",
            () -> new OutputControllerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.0F, 9.0F)
                    .sound(SoundType.METAL).noOcclusion()));

    public static final DeferredItem<BlockItem> OUTPUT_CONTROLLER_ITEM = ITEMS.register("output_controller",
            () -> new BlockItem(OUTPUT_CONTROLLER.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<OutputControllerBlockEntity>>
            OUTPUT_CONTROLLER_ENTITY = BLOCK_ENTITIES.register("output_controller",
            () -> BlockEntityType.Builder.of(OutputControllerBlockEntity::new, OUTPUT_CONTROLLER.get())
                    .build(null));

    public static final DeferredBlock<InputControllerBlock> INPUT_CONTROLLER = BLOCKS.register("input_controller",
            () -> new InputControllerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.0F, 9.0F)
                    .sound(SoundType.METAL).noOcclusion()));

    public static final DeferredItem<BlockItem> INPUT_CONTROLLER_ITEM = ITEMS.register("input_controller",
            () -> new BlockItem(INPUT_CONTROLLER.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<InputControllerBlockEntity>>
            INPUT_CONTROLLER_ENTITY = BLOCK_ENTITIES.register("input_controller",
            () -> BlockEntityType.Builder.of(InputControllerBlockEntity::new, INPUT_CONTROLLER.get())
                    .build(null));

    public static final DeferredHolder<MenuType<?>, MenuType<ControllerMenu>> CONTROLLER_MENU =
            MENUS.register("controller", () -> IMenuTypeExtension.create(ControllerMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<KeyboardMenu>> KEYBOARD_MENU =
            MENUS.register("keyboard", () -> IMenuTypeExtension.create(KeyboardMenu::new));

    public static final DeferredBlock<KeyboardBlock> KEYBOARD = BLOCKS.register("keyboard",
            () -> new KeyboardBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5F, 7.0F)
                    .sound(SoundType.METAL).noOcclusion().forceSolidOn()));

    public static final DeferredItem<BlockItem> KEYBOARD_ITEM = ITEMS.register("keyboard",
            () -> new BlockItem(KEYBOARD.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<KeyboardBlockEntity>> KEYBOARD_ENTITY =
            BLOCK_ENTITIES.register("keyboard", () -> BlockEntityType.Builder
                    .of(KeyboardBlockEntity::new, KEYBOARD.get())
                    .build(null));

    public static final DeferredItem<CrystalItem> CRYSTAL_BLANK = ITEMS.register("crystal_blank",
            () -> new CrystalItem(new Item.Properties().stacksTo(16)));

    public static final DeferredItem<GlassCutterItem> GLASS_CUTTER = ITEMS.register("glass_cutter",
            () -> new GlassCutterItem(new Item.Properties().stacksTo(1)
                    .durability(GlassCutterItem.USES)));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CircuitBlockEntity>> CIRCUIT_BLOCK_ENTITY =
            BLOCK_ENTITIES.register("circuit_block", () -> BlockEntityType.Builder
                    .of(CircuitBlockEntity::new, CIRCUIT_BLOCK.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CableBlockEntity>> CABLE_BLOCK_ENTITY =
            BLOCK_ENTITIES.register("cable", () -> BlockEntityType.Builder
                    .of(CableBlockEntity::new, CABLE_BLOCK.get())
                    .build(null));

    public static final DeferredHolder<MenuType<?>, MenuType<ChipTableMenu>> CHIP_TABLE_MENU =
            MENUS.register("chip_table", () -> IMenuTypeExtension.create(ChipTableMenu::new));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> LOGIC_TAB = CREATIVE_MODE_TABS.register("logic",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.logicblock"))
                    .icon(() -> new ItemStack(LOGIC_CIRCUIT.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(CHIP_TABLE.get());
                        output.accept(LOGIC_CIRCUIT.get());
                        output.accept(LOGIC_WRENCH.get());
                        output.accept(CABLE_BOX.get());
                        output.accept(GLITTERING_REDSTONE_DUST.get());
                        output.accept(LIQUID_CRYSTAL_BOTTLE.get());
                        output.accept(CRYSTAL_BLANK.get());
                        output.accept(GLASS_CUTTER.get());
                        output.accept(OSCILLATOR.get());
                        output.accept(REPEATER.get());
                        output.accept(SHIFT_REGISTER.get());
                        output.accept(MEMORY_BANK.get());
                        output.accept(CERAMIC_CAPACITOR.get());
                        output.accept(MEMORY_DIE.get());
                        output.accept(MEMORY_STICK.get());
                        for (FlashGrade grade : FlashGrade.values()) {
                            output.accept(FlashCellItem.withGrade(grade));
                            output.accept(StorageUnitItem.withGrade(grade));
                        }
                        output.accept(SolidStateDiskItem.create(FlashGrade.MLC, 64 * 1024));
                        output.accept(DISK_RACK.get());
                        output.accept(SCREEN.get());
                        output.accept(TERMINAL.get());
                        output.accept(MICROSCOPE.get());
                        output.accept(MOUSE.get());
                        output.accept(MICROSCOPE_GOGGLES.get());
                        output.accept(MICROSCOPE_AVIATION_GOGGLES.get());
                        output.accept(OUTPUT_CONTROLLER.get());
                        output.accept(INPUT_CONTROLLER.get());
                        output.accept(KEYBOARD.get());
                        for (DeferredItem<CableItem> item : CABLE_ITEMS.values()) {
                            output.accept(item.get());
                        }
                    })
                    .build());

    public LogicBlockMod(IEventBus modEventBus, ModContainer modContainer) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        MENUS.register(modEventBus);
        CREATIVE_MODE_TABS.register(modEventBus);
        // Compat registers one of its own serializers, so it has to speak before that registry closes.
        CreateHooks.init(modEventBus, RECIPE_SERIALIZERS);
        RECIPE_SERIALIZERS.register(modEventBus);
        TRIGGERS.register(modEventBus);
        MicroscopeMaterials.ARMOR_MATERIALS.register(modEventBus);
        modEventBus.addListener(ModNetwork::register);
        LOGGER.info("Logic Block loaded");
    }
}
