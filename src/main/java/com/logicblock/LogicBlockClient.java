package com.logicblock;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = LogicBlockMod.MODID, value = Dist.CLIENT)
public final class LogicBlockClient {
    private LogicBlockClient() {
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            bindPayloadHandlers();
            Minecraft.getInstance().getBlockColors().register(LogicBlockClient::tintFace,
                    LogicBlockMod.CIRCUIT_BLOCK.get());
            Minecraft.getInstance().getBlockColors().register(LogicBlockClient::tintCable,
                    LogicBlockMod.CABLE_BLOCK.get());
            // Glittering dust wears vanilla's own dust model, whose tint index is the strength of the line.
            Minecraft.getInstance().getBlockColors().register(LogicBlockClient::tintDust,
                    LogicBlockMod.GLITTERING_REDSTONE.get());
        });
    }

    /**
     * Client side payload handlers, registered here so the classes they touch are never loaded by a
     * dedicated server, which would abort mod loading outright.
     */
    private static void bindPayloadHandlers() {
        ClientPayloadRouter.bind(ModNetwork.OpenDiskViewPayload.class,
                (payload, context) -> Minecraft.getInstance()
                        .setScreen(new DiskViewerScreen(payload.imageId(), payload.sizeBytes())));
        ClientPayloadRouter.bind(ModNetwork.DiskPagePayload.class,
                (payload, context) -> {
                    if (Minecraft.getInstance().screen instanceof DiskViewerScreen viewer) {
                        viewer.showPage(payload.page(), payload.data());
                    }
                });
        ClientPayloadRouter.bind(ModNetwork.LinkStatePayload.class,
                (payload, context) -> BindingFeedback.setAnchor(payload.anchor().orElse(null)));
        ClientPayloadRouter.bind(ModNetwork.OpenCircuitViewPayload.class,
                (payload, context) -> Minecraft.getInstance()
                        .setScreen(new CircuitViewScreen(payload.uuid(), payload.json())));
        ClientPayloadRouter.bind(ModNetwork.SourcePeekPayload.class,
                (payload, context) -> {
                    if (Minecraft.getInstance().screen instanceof ResourcePickerScreen picker) {
                        picker.showWindow(payload.source(), payload.start(), payload.data());
                    }
                });
    }

    private static int tintCable(BlockState state, BlockAndTintGetter level, BlockPos pos, int tintIndex) {
        if (!(level.getBlockEntity(pos) instanceof CableBlockEntity cable)) {
            return CircuitColors.rgb(CableType.LOSSY_4.colorIndex);
        }
        CableType type = cable.getCableType();
        // A cable is a bus, not a redstone level: the tint is the bus colour it carries, at full brightness.
        // Scaling it by the word made an idle cable render almost black, which read as a broken block.
        return CircuitColors.rgb(type.colorIndex);
    }

    /** The same colour vanilla gives a redstone line at this strength, so the two are indistinguishable. */
    private static int tintDust(BlockState state, BlockAndTintGetter level, BlockPos pos, int tintIndex) {
        // The stuff glows whether or not a signal is on it, so the red never drops to vanilla's near black
        // resting colour - which is what made an unpowered line look like a missing texture.
        float ratio = 0.55F + 0.45F * state.getValue(GlitteringRedstoneBlock.POWER) / 15.0F;
        float red = ratio * 0.6F + (ratio > 0.0F ? 0.4F : 0.3F);
        float green = Math.min(1.0F, Math.max(0.0F, ratio * ratio * 0.7F - 0.5F));
        float blue = Math.min(1.0F, Math.max(0.0F, ratio * ratio * 0.6F - 0.7F));
        return ((int) (red * 255.0F) << 16) | ((int) (green * 255.0F) << 8) | (int) (blue * 255.0F);
    }

    @SubscribeEvent
    static void onRegisterScreens(RegisterMenuScreensEvent event) {
        MenuScreens.ScreenConstructor<ChipTableMenu, ChipTableScreen> constructor =
                (menu, inventory, title) -> new ChipTableScreen(menu);
        event.register(LogicBlockMod.CHIP_TABLE_MENU.get(), constructor);
        MenuScreens.ScreenConstructor<CableBoxMenu, CableBoxScreen> boxConstructor =
                (menu, inventory, title) -> new CableBoxScreen(menu);
        event.register(LogicBlockMod.CABLE_BOX_MENU.get(), boxConstructor);
        MenuScreens.ScreenConstructor<MemoryBankMenu, MemoryBankScreen> bankConstructor =
                (menu, inventory, title) -> new MemoryBankScreen(menu);
        event.register(LogicBlockMod.MEMORY_BANK_MENU.get(), bankConstructor);
        MenuScreens.ScreenConstructor<RegisterMenu, RegisterScreen> registerConstructor =
                (menu, inventory, title) -> new RegisterScreen(menu);
        event.register(LogicBlockMod.SHIFT_REGISTER_MENU.get(), registerConstructor);
        MenuScreens.ScreenConstructor<DiskRackMenu, DiskRackScreen> rackConstructor =
                (menu, inventory, title) -> new DiskRackScreen(menu);
        event.register(LogicBlockMod.DISK_RACK_MENU.get(), rackConstructor);
        MenuScreens.ScreenConstructor<ControllerMenu, ControllerScreen> controllerConstructor =
                (menu, inventory, title) -> new ControllerScreen(menu);
        event.register(LogicBlockMod.CONTROLLER_MENU.get(), controllerConstructor);
        MenuScreens.ScreenConstructor<KeyboardMenu, KeyboardScreen> keyboardConstructor =
                (menu, inventory, title) -> new KeyboardScreen(menu);
        event.register(LogicBlockMod.KEYBOARD_MENU.get(), keyboardConstructor);
        MenuScreens.ScreenConstructor<TerminalMenu, TerminalScreen> terminalConstructor =
                (menu, inventory, title) -> new TerminalScreen(menu);
        event.register(LogicBlockMod.TERMINAL_MENU.get(), terminalConstructor);
    }

    @SubscribeEvent
    static void onRegisterRenderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(LogicBlockMod.SCREEN_ENTITY.get(),
                context -> new ScreenBlockEntityRenderer());
    }

    /**
     * Shift and wheel steps the wrench mode, the way Mekanism's configurator does. The step has to happen on the
     * server, which owns the item stack, so the wheel only asks: the handler above writes the new mode and tells
     * the player what they are holding.
     */
    @SubscribeEvent
    static void onScroll(net.neoforged.neoforge.client.event.InputEvent.MouseScrollingEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null
                || !minecraft.player.isShiftKeyDown()
                || !(minecraft.player.getMainHandItem().getItem() instanceof WrenchItem)) {
            return;
        }
        event.setCanceled(true);
        if (event.getScrollDeltaY() != 0.0D) {
            net.neoforged.neoforge.network.PacketDistributor
                    .sendToServer(new ModNetwork.CycleWrenchModePayload());
        }
    }

    @SubscribeEvent
    static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        BindingFeedback.onClientTick();
        String mode = System.getProperty("logicblock.devgui", "");
        if (mode.isEmpty() || devGuiOpened) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen == null) {
            return;
        }
        devGuiOpened = true;
        if ("box".equals(mode)) {
            BlockPos pos = minecraft.player.blockPosition().above();
            minecraft.level.setBlock(pos, LogicBlockMod.CABLE_BOX.get().defaultBlockState(), 3);
            minecraft.setScreen(new CableBoxScreen(
                    new CableBoxMenu(-1, minecraft.player.getInventory(), pos)));
            return;
        }
        CircuitDef demo = CircuitDef.blank("Chip Demo");
        CircuitDef.Node a = demo.addNode("INPUT", "A", 10, 20, 3, 4);
        CircuitDef.Node chip = demo.addNode("CHIP", "Half Adder", 150, 120, 5, 1);
        chip.chip = CircuitPresets.create("Half Adder");
        CircuitDef.Node out = demo.addNode("OUTPUT", "Sum", 340, 20, 2, 4);
        for (int bit = 0; bit < 4; bit++) {
            demo.connect(CircuitDef.End.of(a.id, "y", bit), CircuitDef.End.of(out.id, "a", bit));
        }
        demo.connect(CircuitDef.End.of(a.id, "y", 3), CircuitDef.End.of(chip.id, "A", 0));
        demo.refreshPorts();
        minecraft.setScreen(new ChipTableScreen(
                new ChipTableMenu(-1, minecraft.player.getInventory(),
                        minecraft.player.blockPosition(), minecraft.player.getInventory().selected),
                demo));
    }

    private static boolean devGuiOpened;

    private static int tintFace(BlockState state, BlockAndTintGetter level, BlockPos pos, int tintIndex) {
        if (tintIndex < 0 || tintIndex >= CircuitBlockEntity.FACES) {
            return 0xFFFFFF;
        }
        if (!(level.getBlockEntity(pos) instanceof CircuitBlockEntity circuit)) {
            return 0xFFFFFF;
        }
        int color = circuit.getFaceColor(tintIndex);
        if (color < 0) {
            return 0x4A4A4A;
        }
        float scale = 0.25F + 0.75F * (circuit.getFaceValue(tintIndex) / 15.0F);
        return CircuitColors.scaleRgb(color, scale);
    }
}
