package com.logicblock;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A registration without a translation shows up in game as its raw key, which is the sort of defect
 * nobody notices until a player screenshots it. These tests make the registries and the language files
 * agree with each other, in both languages, instead of trusting anybody to remember.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class LocalizationGameTests {

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void everyRegisteredThingHasAName(GameTestHelper helper) {
        JsonObject english = read("logicblock/lang/en_us.json");
        JsonObject chinese = read("logicblock/lang/zh_cn.json");
        if (english == null || chinese == null) {
            helper.fail("both language files must be readable on the class path");
            return;
        }

        TreeSet<String> absent = new TreeSet<>();
        for (var entry : BuiltInRegistries.BLOCK.entrySet()) {
            var id = entry.getKey().location();
            if (!LogicBlockMod.MODID.equals(id.getNamespace())) {
                continue;
            }
            // Ask the object which key it uses rather than guessing from the registry name: a block item
            // is named through its block, and several cable items share one block.
            check(entry.getValue().getDescriptionId(), english, chinese, absent);
        }
        for (var entry : BuiltInRegistries.ITEM.entrySet()) {
            var id = entry.getKey().location();
            if (!LogicBlockMod.MODID.equals(id.getNamespace())) {
                continue;
            }
            check(entry.getValue().getDescriptionId(), english, chinese, absent);
        }
        helper.assertTrue(absent.isEmpty(),
                "every block and item needs a name in both languages, missing " + absent);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void bothLanguagesCarryTheSameKeys(GameTestHelper helper) {
        JsonObject english = read("logicblock/lang/en_us.json");
        JsonObject chinese = read("logicblock/lang/zh_cn.json");
        if (english == null || chinese == null) {
            helper.fail("the language files must load");
            return;
        }
        TreeSet<String> onlyEnglish = new TreeSet<>();
        for (Map.Entry<String, JsonElement> entry : english.entrySet()) {
            if (!chinese.has(entry.getKey())) {
                onlyEnglish.add(entry.getKey());
            }
        }
        TreeSet<String> onlyChinese = new TreeSet<>();
        for (Map.Entry<String, JsonElement> entry : chinese.entrySet()) {
            if (!english.has(entry.getKey())) {
                onlyChinese.add(entry.getKey());
            }
        }
        helper.assertTrue(onlyEnglish.isEmpty(), "Chinese is missing " + onlyEnglish);
        helper.assertTrue(onlyChinese.isEmpty(), "English is missing " + onlyChinese);
        helper.succeed();
    }

    private static void check(String key, JsonObject english, JsonObject chinese, Set<String> absent) {
        if (!key.startsWith(LogicBlockMod.MODID + ".") && !key.startsWith("block." + LogicBlockMod.MODID)
                && !key.startsWith("item." + LogicBlockMod.MODID)) {
            return;
        }
        if (!english.has(key) || !chinese.has(key)) {
            absent.add(key);
        }
    }

    /**
     * The mod list text is the one description a player reads before loading a world, and it had drifted
     * back to the original template: it still promised a latch, which the design deliberately removed, and
     * named none of the cable, clock, storage or display machines. This fails rather than passing quietly
     * when the file cannot be read, so the gate cannot go vacuous.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 100)
    public static void theShippedMetadataDescribesWhatShips(GameTestHelper helper) {
        String toml;
        try (var stream = LocalizationGameTests.class.getResourceAsStream("/META-INF/neoforge.mods.toml")) {
            helper.assertTrue(stream != null, "the expanded mod metadata must be on the class path");
            if (stream == null) {
                return;
            }
            toml = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            helper.fail("could not read the mod metadata: " + e);
            return;
        }
        helper.assertTrue(toml.contains("modId=\"" + LogicBlockMod.MODID + "\""), "the id must be ours");
        helper.assertTrue(toml.contains("license=\"MIT\""), "and the licence the project chose");
        helper.assertTrue(toml.contains("authors=") && toml.contains("displayURL="),
                "the mod list should say who made it and where it lives");
        helper.assertTrue(!toml.contains("change.me") && !toml.toLowerCase(java.util.Locale.ROOT)
                        .contains("examplemod"),
                "template placeholders must not survive into a release");
        for (String system : new String[] {"cable box", "oscillator", "memory bank", "disk rack",
                "screen", "terminal", "microscope"}) {
            helper.assertTrue(toml.toLowerCase(java.util.Locale.ROOT).contains(system),
                    "the description has to mention the " + system);
        }
        helper.assertTrue(!toml.toLowerCase(java.util.Locale.ROOT).contains("latch"),
                "and must not promise a latch, which the design removed from chips");
        helper.succeed();
    }

    /**
     * Read a language file off the class path. The server resource manager only assembles data packs, so
     * asking it for an asset quietly returns nothing and this gate would pass on an empty set.
     */
    private static JsonObject read(String path) {
        var url = LocalizationGameTests.class.getResource("/assets/" + path);
        if (url == null) {
            return null;
        }
        try (var reader = new InputStreamReader(url.openStream(), StandardCharsets.UTF_8)) {
            return com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException | IllegalStateException e) {
            LogicBlockMod.LOGGER.warn("Could not read {}", path, e);
            return null;
        }
    }
}
