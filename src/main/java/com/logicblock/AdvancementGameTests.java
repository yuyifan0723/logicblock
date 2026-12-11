package com.logicblock;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * One gate over the whole trophy tree. A trophy that fails to parse is simply absent at runtime with nothing
 * on screen to say so, and a criterion whose event string does not match what the code fires is an
 * achievement nobody can ever earn, so both are checked here rather than discovered by a player.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class AdvancementGameTests {
    /** The design's hidden one for the cheap disk, its challenge for the dead disk, and the arc's share. */
    private static final Map<String, String> EVENT_TROPHIES = Map.of(
            "cheap_disk", StorageEventTrigger.CRAFT_CHEAP_DISK,
            "dead_disk", StorageEventTrigger.BREAK_DISK,
            "recognised", StorageEventTrigger.RECOGNISE_PRESET,
            "program_plc", StorageEventTrigger.PROGRAM_MACHINE,
            "first_upload", StorageEventTrigger.UPLOAD_FILE,
            "screen_wall", StorageEventTrigger.SCREEN_WALL,
            "general_purpose", StorageEventTrigger.RUN_ASSEMBLY);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void everyTrophyLoadsHangsAndDecodesItsEvent(GameTestHelper helper) {
        var advancements = helper.getLevel().getServer().getAdvancements();
        Set<String> ours = new HashSet<>();
        for (AdvancementHolder holder : advancements.getAllAdvancements()) {
            if (LogicBlockMod.MODID.equals(holder.id().getNamespace())) {
                ours.add(shortName(holder.id()));
            }
        }
        helper.assertTrue(ours.size() == 18,
                "every trophy file must load, found " + ours.size() + ": " + ours);

        Map<String, String> parents = new HashMap<>();
        Set<String> silent = new HashSet<>();
        for (String id : ours) {
            var value = advancements.get(rl(id)).value();
            parents.put(id, value.parent().map(AdvancementGameTests::shortName).orElse(""));
            helper.assertTrue(!value.criteria().isEmpty(), id + " must have something to earn it");
            if (!value.display().isPresent()) {
                silent.add(id);
                continue;
            }
            // An icon naming something that is only ever a block decodes to air, which is how this file
            // found out that a trophy can look perfectly written and still arrive unnamed in the tab.
            helper.assertTrue(!value.display().get().getIcon().isEmpty(),
                    id + " must icon itself with an item that exists");
        }
        helper.assertTrue(silent.isEmpty(),
                "every trophy must carry the text players see, missing on " + silent);
        for (String id : ours) {
            String parent = parents.get(id);
            helper.assertTrue(parent.isEmpty() || ours.contains(parent),
                    id + " must not hang off a trophy that does not exist, got \"" + parent + "\"");
            helper.assertTrue(reachesRoot(parents, id),
                    id + " must reach the root by walking parents, tree " + parents);
        }
        for (Map.Entry<String, String> entry : EVENT_TROPHIES.entrySet()) {
            var value = advancements.get(rl(entry.getKey())).value();
            Object instance = value.criteria().values().iterator().next().triggerInstance();
            helper.assertTrue(instance instanceof StorageEventTrigger.Instance existing
                            && entry.getValue().equals(existing.event()),
                    entry.getKey() + " must listen for " + entry.getValue() + ", got " + instance);
        }
        helper.succeed();
    }

    private static boolean reachesRoot(Map<String, String> parents, String id) {
        String current = id;
        for (int hop = 0; hop <= parents.size(); hop++) {
            String parent = parents.get(current);
            if (parent == null) {
                return false;
            }
            if (parent.isEmpty()) {
                return "root".equals(current);
            }
            current = parent;
        }
        return false;
    }

    private static ResourceLocation rl(String id) {
        return ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, id);
    }

    private static String shortName(ResourceLocation id) {
        String path = id.getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
