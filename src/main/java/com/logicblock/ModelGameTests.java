package com.logicblock;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeSet;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A block without a blockstate renders as a missing-model cube and an item without a model is invisible in
 * the inventory, yet neither shows up as an error in the log. These tests walk the registries and follow
 * the references: every block needs a blockstate, every state needs a model file, every item needs a model,
 * and a parent named in our own namespace has to exist too.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class ModelGameTests {

    /**
     * These are metal machines with a real hardness, and a pickaxe has to be the tool for them. Vanilla
     * decides that from the mineable tags rather than from anything the block itself says, so without
     * {@code minecraft:mineable/pickaxe} entries every one of them mines at hand speed and no tool tier
     * helps - which is invisible to every other gate here because the blocks still break and still drop.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void everyMachineIsPickaxeMineable(GameTestHelper helper) {
        java.util.List<String> missing = new java.util.ArrayList<>();
        int checked = 0;
        for (net.minecraft.resources.ResourceLocation id
                : net.minecraft.core.registries.BuiltInRegistries.BLOCK.keySet()) {
            if (!LogicBlockMod.MODID.equals(id.getNamespace())) {
                continue;
            }
            net.minecraft.world.level.block.Block block =
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(id);
            checked++;
            net.minecraft.world.level.block.state.BlockState state = block.defaultBlockState();
            if (!state.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_PICKAXE)) {
                missing.add(id.getPath());
                continue;
            }
        }
        helper.assertTrue(checked >= 16, "the audit has to see every registered block, got " + checked);
        // The tag is what vanilla consults for both the tool speed multiplier and the tool tier, so there
        // is nothing else to check: an entry here is a pickaxe that works, and its absence is hand speed.
        helper.assertTrue(missing.isEmpty(), "our machines should yield to a pickaxe, missing " + missing);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void everyBlockHasAStateAndAModel(GameTestHelper helper) {
        TreeSet<String> problems = new TreeSet<>();
        for (var entry : BuiltInRegistries.BLOCK.entrySet()) {
            var id = entry.getKey().location();
            if (!LogicBlockMod.MODID.equals(id.getNamespace())) {
                continue;
            }
            String path = id.getPath();
            JsonObject state = read("blockstates/" + path + ".json");
            if (state == null) {
                problems.add("blockstates/" + path + ".json");
                continue;
            }
            JsonObject variants = state.has("variants")
                    ? state.getAsJsonObject("variants")
                    : state.getAsJsonObject("multipart");
            if (variants == null) {
                problems.add("blockstates/" + path + ".json has no variants");
                continue;
            }
            collectModels(variants, problems);
        }
        helper.assertTrue(problems.isEmpty(), "unreferencable models: " + problems);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void everyItemHasAModel(GameTestHelper helper) {
        TreeSet<String> problems = new TreeSet<>();
        for (var entry : BuiltInRegistries.ITEM.entrySet()) {
            var id = entry.getKey().location();
            if (!LogicBlockMod.MODID.equals(id.getNamespace())) {
                continue;
            }
            JsonObject model = read("models/item/" + id.getPath() + ".json");
            if (model == null) {
                problems.add("models/item/" + id.getPath() + ".json");
                continue;
            }
            if (model.has("parent")) {
                require(model.get("parent").getAsString(), problems);
            }
        }
        helper.assertTrue(problems.isEmpty(), "items without a usable model: " + problems);
        helper.succeed();
    }

    /** Walk a blockstate document and check every model it names, at any nesting depth. */
    private static void collectModels(JsonObject node, TreeSet<String> problems) {
        for (Map.Entry<String, JsonElement> entry : node.entrySet()) {
            JsonElement value = entry.getValue();
            if (value.isJsonObject()) {
                JsonObject object = value.getAsJsonObject();
                if (object.has("model")) {
                    require(object.get("model").getAsString(), problems);
                }
                collectModels(object, problems);
            } else if (value.isJsonArray()) {
                for (JsonElement element : value.getAsJsonArray()) {
                    if (element.isJsonObject()) {
                        JsonObject object = element.getAsJsonObject();
                        if (object.has("model")) {
                            require(object.get("model").getAsString(), problems);
                        }
                        collectModels(object, problems);
                    }
                }
            }
        }
    }

    private static void require(String reference, TreeSet<String> problems) {
        int colon = reference.indexOf(':');
        if (colon < 0) {
            problems.add("malformed model reference " + reference);
            return;
        }
        String namespace = reference.substring(0, colon);
        if (!LogicBlockMod.MODID.equals(namespace)) {
            return;
        }
        String file = "models/" + reference.substring(colon + 1) + ".json";
        if (read(file) == null) {
            problems.add(file);
        }
    }

    private static JsonObject read(String path) {
        var url = ModelGameTests.class.getResource("/assets/" + LogicBlockMod.MODID + "/" + path);
        if (url == null) {
            return null;
        }
        try (var reader = new InputStreamReader(url.openStream(), StandardCharsets.UTF_8)) {
            return com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
        } catch (java.io.IOException | IllegalStateException e) {
            LogicBlockMod.LOGGER.warn("Could not read {}", path, e);
            return null;
        }
    }
}
