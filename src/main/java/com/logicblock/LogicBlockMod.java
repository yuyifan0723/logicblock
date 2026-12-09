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

    public static final DeferredBlock<CircuitBlock> CIRCUIT_BLOCK = BLOCKS.register("circuit_block",
            () -> new CircuitBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(2.0F, 6.0F)
                    .sound(SoundType.METAL)));

    public static final DeferredBlock<ChipTableBlock> CHIP_TABLE = BLOCKS.register("chip_table",
            () -> new ChipTableBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(3.0F, 6.0F)
                    .sound(SoundType.METAL)));

    public static final DeferredBlock<CableBlock> CABLE_BLOCK = BLOCKS.register("cable",
            () -> new CableBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(0.4F)
                    .sound(SoundType.AMETHYST)
                    .noOcclusion()
                    .noCollission()));

    public static final DeferredBlock<CableBoxBlock> CABLE_BOX = BLOCKS.register("cable_box",
            () -> new CableBoxBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0F, 6.0F)
                    .sound(SoundType.LANTERN)));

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

    // Materials for display panels (see the liquid crystal chain in the recipes).
    public static final DeferredItem<Item> LIQUID_CRYSTAL_BASE = ITEMS.register("liquid_crystal_base",
            () -> new Item(new Item.Properties()));

    public static final DeferredItem<Item> NEMATIC_PRECURSOR = ITEMS.register("nematic_precursor",
            () -> new Item(new Item.Properties()));

    public static final DeferredItem<Item> LIQUID_CRYSTAL = ITEMS.register("liquid_crystal",
            () -> new Item(new Item.Properties()));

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
                        output.accept(LIQUID_CRYSTAL_BASE.get());
                        output.accept(NEMATIC_PRECURSOR.get());
                        output.accept(LIQUID_CRYSTAL.get());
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
        modEventBus.addListener(ModNetwork::register);
        LOGGER.info("Logic Block loaded");
    }
}
