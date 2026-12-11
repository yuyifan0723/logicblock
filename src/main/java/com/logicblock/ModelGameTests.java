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
    public static void everyBlockHasItsTool(GameTestHelper helper) {
        java.util.List<String> untagged = new java.util.ArrayList<>();
        java.util.List<String> wrongTool = new java.util.ArrayList<>();
        int checked = 0;
        for (net.minecraft.resources.ResourceLocation id
                : net.minecraft.core.registries.BuiltInRegistries.BLOCK.keySet()) {
            if (!LogicBlockMod.MODID.equals(id.getNamespace())) {
                continue;
            }
            net.minecraft.world.level.block.state.BlockState state =
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(id).defaultBlockState();
            checked++;
            boolean pickaxe = state.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_PICKAXE);
            boolean shovel = state.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_SHOVEL);
            if (!pickaxe && !shovel) {
                untagged.add(id.getPath());
                continue;
            }
            // One tool per block, and the tool that matches the material: the conductive dust block sounds
            // like sand and digs like sand, while everything with a machine inside it is pickaxe work. A
            // block listed under both would pass a check that only asks "is the right tag there", so the
            // wrong tag is an error too.
            boolean dust = "glittering_redstone".equals(id.getPath());
            boolean rightTool = dust ? (shovel && !pickaxe) : (pickaxe && !shovel);
            if (!rightTool) {
                wrongTool.add(id.getPath() + " under " + (pickaxe ? "pickaxe" : "")
                        + (pickaxe && shovel ? " and " : "") + (shovel ? "shovel" : "")
                        + (pickaxe || shovel ? "" : "no tag"));
            }
        }
        helper.assertTrue(checked >= 16, "the audit has to see every registered block, got " + checked);
        helper.assertTrue(untagged.isEmpty(),
                "a block with no mineable tag mines at hand speed forever, found " + untagged);
        helper.assertTrue(wrongTool.isEmpty(), "and the tool has to match the material, mismatched " + wrongTool);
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
