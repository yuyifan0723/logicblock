package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * What the design asks for on the Create side: the output manager may act as a block that Create's display
 * linker pulls decoded text from. The characters come from the controller itself, so a wall and a flap
 * display show the same message from the same bytes, in the same encoding the operator picked.
 */
public class CrystalDisplaySource extends DisplaySource {
    /** Flap displays and small boards cannot take an endless page, so the same cap the screen uses applies. */
    public static final int MAX_LINES = 8;

    @Override
    public List<MutableComponent> provideText(DisplayLinkContext context, DisplayTargetStats stats) {
        if (!(context.getSourceBlockEntity() instanceof OutputControllerBlockEntity controller)) {
            return EMPTY;
        }
        List<MutableComponent> lines = new ArrayList<>();
        for (String line : controller.decodedLines(context.level(), MAX_LINES)) {
            lines.add(Component.literal(line));
        }
        return lines;
    }

    /**
     * Both of these default to looking the source up in Create's own registry, which an addon's source is
     * not part of, so they are answered locally rather than returning a null identifier.
     */
    @Override
    protected String getTranslationKey() {
        return "display_source.logicblock.decoded_text";
    }

    @Override
    public Component getName() {
        return Component.translatable("gui.logicblock.create_display_source");
    }
}
