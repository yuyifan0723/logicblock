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

    public static final DeferredItem<BlockItem> CHIP_TABLE_ITEM = ITEMS.register("chip_table",
            () -> new BlockItem(CHIP_TABLE.get(), new Item.Properties()));

    public static final DeferredItem<CircuitItem> LOGIC_CIRCUIT = ITEMS.register("logic_circuit",
            () -> new CircuitItem(CIRCUIT_BLOCK.get(), new Item.Properties().stacksTo(1)));

    public static final DeferredItem<WrenchItem> LOGIC_WRENCH = ITEMS.register("logic_wrench",
            () -> new WrenchItem(new Item.Properties().stacksTo(1)));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CircuitBlockEntity>> CIRCUIT_BLOCK_ENTITY =
            BLOCK_ENTITIES.register("circuit_block", () -> BlockEntityType.Builder
                    .of(CircuitBlockEntity::new, CIRCUIT_BLOCK.get())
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
