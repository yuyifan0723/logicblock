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
            if (state.has("multipart")) {
                // A cable applies one part per joined face, so its models live inside an array of cases.
                for (var part : state.getAsJsonArray("multipart")) {
                    collectModels(part.getAsJsonObject(), problems);
                }
                continue;
            }
            if (!state.has("variants")) {
                problems.add("blockstates/" + path + ".json has neither variants nor multipart");
                continue;
            }
            collectModels(state.getAsJsonObject("variants"), problems);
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

    /**
     * A blockstate that lists one variant while the block has properties is a silent hole: the game renders the
     * missing combinations as nothing at all, and the only symptom in the log is nothing at all. So every state
     * a block can actually be in has to have a variant, and this asks the file for each key.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void everyVariantHasAModel(GameTestHelper helper) {
        TreeSet<String> missing = new TreeSet<>();
        int checked = 0;
        for (var entry : BuiltInRegistries.BLOCK.entrySet()) {
            var id = entry.getKey().location();
            if (!LogicBlockMod.MODID.equals(id.getNamespace())) {
                continue;
            }
            JsonObject state = read("blockstates/" + id.getPath() + ".json");
            if (state == null) {
                missing.add(id.getPath() + " (no blockstate)");
                continue;
            }
            if (state.has("multipart")) {
                // A multipart file applies parts by condition, which is how a cable draws one arm per joined
                // face. It has no variant table to walk, but its models still have to exist.
                checked++;
                for (var part : state.getAsJsonArray("multipart")) {
                    JsonObject apply = part.getAsJsonObject().has("apply")
                            ? part.getAsJsonObject().getAsJsonObject("apply") : null;
                    if (apply != null && !apply.has("model")) {
                        missing.add(id.getPath() + " (multipart part with no model)");
                    }
                }
                continue;
            }
            if (!state.has("variants")) {
                missing.add(id.getPath() + " (neither variants nor multipart)");
                continue;
            }
            var variants = state.getAsJsonObject("variants");
            if (variants.has("")) {
                checked++;
                continue;
            }
            for (var blockstate : entry.getValue().getStateDefinition().getPossibleStates()) {
                checked++;
                StringBuilder key = new StringBuilder();
                for (var property : blockstate.getValues().keySet()) {
                    if (key.length() > 0) {
                        key.append(',');
                    }
                    key.append(property.getName()).append('=').append(blockstate.getValue(property));
                }
                if (!variants.has(key.toString())) {
                    missing.add(id.getPath() + " [" + key + "]");
                }
            }
        }
        helper.assertTrue(checked >= 20, "the walk has to see the states, counted " + checked);
        helper.assertTrue(missing.isEmpty(), "every block state needs a variant, absent " + missing);
        helper.succeed();
    }

    /**
     * A model that quietly falls back to a cube with one picture on it still loads, still resolves and still
     * shows a texture, so nothing here today notices the difference. Since the machines are built from parts
     * now - inset body, corner brackets, sockets, slots - this walks each model and refuses anything that went
     * back to being a painted box, and it follows every texture reference the elements use to confirm the
     * image is there and was actually drawn rather than flooded with one colour.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void everyMachineIsBuiltFromParts(GameTestHelper helper) {
        java.util.Set<String> fromParts = new java.util.TreeSet<>(java.util.List.of("cable_box", "chip_table",
                "disk_rack", "input_controller", "output_controller", "keyboard", "memory_bank", "mouse",
                "oscillator", "screen", "shift_register", "signal_repeater", "terminal"));
        String[] models = {"cable", "circuit_block", "glittering_redstone"};
        java.util.List<String> all = new java.util.ArrayList<>(fromParts);
        all.addAll(java.util.List.of(models));

        TreeSet<String> paintedBoxes = new TreeSet<>();
        TreeSet<String> outOfBounds = new TreeSet<>();
        TreeSet<String> missing = new TreeSet<>();
        TreeSet<String> flatArt = new TreeSet<>();
        TreeSet<String> unresolved = new TreeSet<>();
        int checkedElements = 0;
        for (String name : all) {
            JsonObject model = read("models/block/" + name + ".json");
            int minimum = fromParts.contains(name) ? 2 : 1;
            if (model == null || !model.has("elements") || model.getAsJsonArray("elements").size() < minimum) {
                paintedBoxes.add(name + " (" + (model == null ? "no model" : parts(model)) + ")");
                continue;
            }
            for (JsonElement part : model.getAsJsonArray("elements")) {
                JsonObject box = part.getAsJsonObject();
                checkedElements++;
                for (String key : new String[] {"from", "to"}) {
                    for (JsonElement value : box.getAsJsonArray(key)) {
                        float coordinate = value.getAsFloat();
                        if (coordinate < 0F || coordinate > 16F) {
                            outOfBounds.add(name + " at " + coordinate);
                        }
                    }
                }
                for (Map.Entry<String, JsonElement> face : box.getAsJsonObject("faces").entrySet()) {
                    String reference = face.getValue().getAsJsonObject().get("texture").getAsString();
                    if (reference.startsWith("#") && !declares(model, reference.substring(1))) {
                        // A face names an alias the model never declares. The game cannot resolve that and
                        // draws the missing-texture cube, so it is a defect even when the id looks complete.
                        unresolved.add(name + " -> " + reference);
                        continue;
                    }
                    String asset = texture(model, reference);
                    if (asset == null) {
                        continue;
                    }
                    int colours = colours(asset);
                    if (colours < 0) {
                        missing.add(name + " -> " + asset);
                    } else if (colours < 3) {
                        flatArt.add(name + " -> " + asset + " (" + colours + " colours)");
                    }
                }
            }
        }
        helper.assertTrue(checkedElements >= 60,
                "the walk has to actually see the parts, counted " + checkedElements + " elements");
        helper.assertTrue(paintedBoxes.isEmpty(),
                "every machine is built from parts, and these are a painted cube again: " + paintedBoxes);
        helper.assertTrue(outOfBounds.isEmpty(), "no element may leave the block: " + outOfBounds);
        helper.assertTrue(unresolved.isEmpty(),
                "every face has to name an alias its model declares: " + unresolved);
        helper.assertTrue(missing.isEmpty(), "every referenced texture has to ship: " + missing);
        helper.assertTrue(flatArt.isEmpty(), "and none of them may be a flat fill: " + flatArt);
        helper.succeed();
    }

    /**
     * Icons are the other half of the same problem: an item whose texture is one flood of colour is invisible
     * as a defect until somebody screenshots an inventory. Every item model under our own namespace is walked
     * and each texture it names has to exist and hold at least a handful of colours, so a placeholder that
     * never got drawn fails by name.
     */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void everyIconIsDrawn(GameTestHelper helper) {
        TreeSet<String> missing = new TreeSet<>();
        TreeSet<String> thin = new TreeSet<>();
        int checked = 0;
        for (var entry : BuiltInRegistries.ITEM.entrySet()) {
            var id = entry.getKey().location();
            if (!LogicBlockMod.MODID.equals(id.getNamespace())) {
                continue;
            }
            JsonObject model = read("models/item/" + id.getPath() + ".json");
            if (model == null) {
                // The block items are covered by the blockstate walk; only a name with no file at all is new.
                continue;
            }
            checked++;
            if (model.has("textures")) {
                for (Map.Entry<String, JsonElement> layer : model.getAsJsonObject("textures").entrySet()) {
                    String reference = layer.getValue().getAsString();
                    if (!reference.startsWith(LogicBlockMod.MODID + ":")) {
                        continue;
                    }
                    String asset = "textures/" + reference.substring(reference.indexOf(':') + 1) + ".png";
                    int colours = colours(asset);
                    if (colours < 0) {
                        missing.add(id.getPath() + " -> " + asset);
                    } else if (colours < 3) {
                        thin.add(id.getPath() + " -> " + asset + " (" + colours + " colours)");
                    }
                }
            }
        }
        helper.assertTrue(checked >= 13,
                "the walk has to see the hand held icons, got " + checked + " item models with layers");
        helper.assertTrue(missing.isEmpty(), "every icon has to ship: " + missing);
        helper.assertTrue(thin.isEmpty(), "and none of them may be a flat fill: " + thin);
        helper.succeed();
    }

    /** Whether the model's own textures map declares this alias. */
    private static boolean declares(JsonObject model, String alias) {
        return model.has("textures") && model.getAsJsonObject("textures").has(alias);
    }

    private static String parts(JsonObject model) {
        return model.has("elements") ? model.getAsJsonArray("elements").size() + " elements" : "no elements";
    }

    /** Resolve a face's texture through the model's own texture map, or null when it is not ours to check. */
    private static String texture(JsonObject model, String reference) {
        String id = reference;
        if (id.startsWith("#")) {
            String key = id.substring(1);
            JsonObject textures = model.has("textures") ? model.getAsJsonObject("textures")
                    : new JsonObject();
            if (textures.has(key)) {
                id = textures.get(key).getAsString();
            } else {
                // An alias inherited from a parent model, which is vanilla's file to resolve.
                return null;
            }
        }
        if (!id.startsWith(LogicBlockMod.MODID + ":")) {
            return null;
        }
        return "textures/" + id.substring(id.indexOf(':') + 1) + ".png";
    }

    /** How many different colours an image holds, or -1 when it cannot be read at all. */
    private static int colours(String asset) {
        var url = ModelGameTests.class.getResource("/assets/" + LogicBlockMod.MODID + "/" + asset);
        if (url == null) {
            return -1;
        }
        try (var stream = url.openStream()) {
            var image = javax.imageio.ImageIO.read(stream);
            if (image == null) {
                return -1;
            }
            TreeSet<Integer> seen = new TreeSet<>();
            for (int x = 0; x < image.getWidth(); x++) {
                for (int y = 0; y < image.getHeight(); y++) {
                    seen.add(image.getRGB(x, y));
                }
            }
            return seen.size();
        } catch (java.io.IOException e) {
            return -1;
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
