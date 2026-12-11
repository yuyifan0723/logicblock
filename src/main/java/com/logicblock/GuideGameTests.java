package com.logicblock;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The guide is the design's tutorial entry, self designed until a Ponder style one exists, and prose like
 * this goes stale quietly: a stage naming an item nobody registered sends a player off to craft something
 * that does not exist, and a route only an operator can read teaches nobody. These legs hold the table
 * against the registries and both language files, and pin which halves of the command tree need permission.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class GuideGameTests {

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void everyStageNamesThingsThatExist(GameTestHelper helper) {
        JsonObject english = read("logicblock/lang/en_us.json");
        JsonObject chinese = read("logicblock/lang/zh_cn.json");
        helper.assertTrue(english != null && chinese != null, "both language files must be readable");
        if (english == null || chinese == null) {
            return;
        }
        helper.assertTrue(PlayerGuide.stages().size() >= 4,
                "the route has to be staged, got " + PlayerGuide.stages().size() + " stages");
        helper.assertTrue(english.has("message.logicblock.guide_header")
                        && english.has("message.logicblock.guide_footer"),
                "the header and the closing line have to exist");

        int named = 0;
        for (PlayerGuide.Stage stage : PlayerGuide.stages()) {
            helper.assertTrue(english.has(stage.key()) && chinese.has(stage.key()),
                    "stage " + stage.key() + " needs a sentence in both languages");
            helper.assertTrue(stage.items().length > 0, "stage " + stage.key() + " names nothing");
            for (String id : stage.items()) {
                helper.assertTrue(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)) != Items.AIR,
                        "the guide sends a player to craft something that is not registered: " + id);
                named++;
            }
        }
        helper.assertTrue(named >= 15,
                "the route has to cover the machine families, not a handful, got " + named + " named items");
        helper.succeed();
    }

    /** The line a player actually reads: the stage sentence, then every item it names spelled out. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void aStageLineCarriesEveryItemItNames(GameTestHelper helper) {
        for (PlayerGuide.Stage stage : PlayerGuide.stages()) {
            String text = PlayerGuide.line(stage).getString();
            // A raw registry id in the line means the lookup failed and the fallback name was used.
            helper.assertTrue(!text.contains("logicblock:"),
                    "no raw id may survive into the sentence, got " + text);
            // Server side a translatable renders as its own key, which is the form to compare against.
            helper.assertTrue(text.startsWith(Component.translatable(stage.key()).getString()),
                    "the stage sentence has to lead the line, got " + text);
            for (String id : stage.items()) {
                Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
                helper.assertTrue(text.contains(item.getDescription().getString()),
                        "the line has to name " + id + ", got " + text);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theGuideRunsForAPlayerWhoIsNotAnOperator(GameTestHelper helper)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var root = dispatcher.getRoot().getChild("logicblock");
        helper.assertTrue(root != null, "the root command must exist");
        if (root == null) {
            return;
        }
        var guide = root.getChild("guide");
        helper.assertTrue(guide != null, "the guide has to be offered");
        var stranger = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var strangerSource = stranger.createCommandSourceStack();
        helper.assertTrue(guide.getRequirement().test(strangerSource),
                "a player who was never opped still has to be able to ask how this works");
        for (String group : new String[] {"cable", "storage", "disk", "chip", "computer"}) {
            var node = root.getChild(group);
            helper.assertTrue(node != null, "the " + group + " group has to be offered");
            helper.assertTrue(!node.getRequirement().test(strangerSource),
                    group + " changes shared state and must refuse that player");
            helper.assertTrue(node.getRequirement().test(
                            helper.getLevel().getServer().createCommandSourceStack()),
                    "while an operator may still use it");
        }
        helper.assertTrue(dispatcher.execute(dispatcher.parse("logicblock guide", strangerSource)) == 1,
                "and typing it runs");
        helper.succeed();
    }

    /** Off the class path under assets, the same way the language gate reads them. */
    private static JsonObject read(String path) {
        try (InputStream stream = GuideGameTests.class.getResourceAsStream("/assets/" + path)) {
            return stream == null ? null
                    : JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8))
                            .getAsJsonObject();
        } catch (IOException e) {
            return null;
        }
    }
}
