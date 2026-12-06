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
        event.enqueueWork(() -> Minecraft.getInstance().getBlockColors()
                .register(LogicBlockClient::tintFace, LogicBlockMod.CIRCUIT_BLOCK.get()));
    }

    @SubscribeEvent
    static void onRegisterScreens(RegisterMenuScreensEvent event) {
        MenuScreens.ScreenConstructor<ChipTableMenu, ChipTableScreen> constructor =
                (menu, inventory, title) -> new ChipTableScreen(menu);
        event.register(LogicBlockMod.CHIP_TABLE_MENU.get(), constructor);
    }

    @SubscribeEvent
    static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("logicblock.devgui") || devGuiOpened) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.level != null && minecraft.screen == null) {
            devGuiOpened = true;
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
