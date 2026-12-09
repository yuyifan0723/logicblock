package com.logicblock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonElement;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Every programmed circuit the server has seen, by design UUID, with the last time it actually
 * evaluated.
 *
 * This exists because a placed chip is otherwise invisible to an operator: it is a block in a chunk
 * that might never load again, holding a design somebody spent an hour on. The registry lets
 * {@code /logicblock chip} list, inspect, forget and find the ones nobody has used in weeks.
 *
 * Writes are batched. Touching the registry happens whenever a chip changes state, which on a busy
 * server is many times a second, so the file is only rewritten on a timer and only when something
 * actually moved.
 */
@EventBusSubscriber(modid = LogicBlockMod.MODID)
public final class ChipRegistry {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int FLUSH_TICKS = 200;

    /** One remembered chip. */
    public record Entry(String uuid, String name, String dimension, int x, int y, int z,
            long lastUsed, int nodes, int wires) {
    }

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
    private static volatile boolean dirty;
    private static int ticksSinceFlush;
    private static Path overrideDirectory;

    private ChipRegistry() {
    }

    public static Path file() {
        return directory().resolve("chips.json");
    }

    private static Path directory() {
        return overrideDirectory != null
                ? overrideDirectory
                : FMLPaths.GAMEDIR.get().resolve("config").resolve("logicblock");
    }

    /** Tests point the registry at a scratch folder so they never touch a real config. */
    static void useDirectory(Path scratch) {
        overrideDirectory = scratch;
        ENTRIES.clear();
        dirty = false;
    }

    static Path directoryForTests() {
        return directory();
    }

    public static synchronized void touch(String uuid, String name, Level level, BlockPos pos,
            int nodes, int wires) {
        if (uuid == null || uuid.isBlank()) {
            return;
        }
        String dimension = level == null || level.dimension() == null
                ? "minecraft:overworld" : level.dimension().location().toString();
        ENTRIES.put(uuid, new Entry(uuid, name, dimension,
                pos == null ? 0 : pos.getX(), pos == null ? 0 : pos.getY(), pos == null ? 0 : pos.getZ(),
                System.currentTimeMillis(), nodes, wires));
        dirty = true;
    }

    public static synchronized Entry find(String uuid) {
        return ENTRIES.get(uuid);
    }

    /**
     * Resolves a full or partial UUID, or a design name, because an operator remembers what they
     * called a circuit far better than the identifier it was given. An exact UUID wins; anything
     * else has to be unique to resolve at all.
     */
    public static synchronized Entry resolve(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        Entry exact = ENTRIES.get(token);
        if (exact != null) {
            return exact;
        }
        Entry byPrefix = null;
        int prefixHits = 0;
        List<Entry> byName = new ArrayList<>();
        for (Entry entry : ENTRIES.values()) {
            if (entry.uuid().startsWith(token)) {
                prefixHits++;
                byPrefix = entry;
            }
            if (token.equalsIgnoreCase(entry.name())) {
                byName.add(entry);
            }
        }
        if (prefixHits == 1) {
            return byPrefix;
        }
        return byName.size() == 1 ? byName.get(0) : null;
    }

    public static synchronized List<Entry> all() {
        return new ArrayList<>(ENTRIES.values());
    }

    public static synchronized List<String> uuids() {
        List<String> ids = new ArrayList<>(ENTRIES.keySet());
        ids.sort(Comparator.naturalOrder());
        return ids;
    }

    /** Entries whose last activity is older than {@code days}, oldest first. */
    public static synchronized List<Entry> unusedFor(int days) {
        long cutoff = System.currentTimeMillis() - (long) days * 24L * 60L * 60L * 1000L;
        List<Entry> stale = new ArrayList<>();
        for (Entry entry : ENTRIES.values()) {
            if (entry.lastUsed() <= cutoff) {
                stale.add(entry);
            }
        }
        stale.sort(Comparator.comparingLong(Entry::lastUsed));
        return stale;
    }

    /** Rewrites an entry with a different activity time, which is what a cleanup report needs. */
    static synchronized void replace(Entry entry, long lastUsed) {
        ENTRIES.put(entry.uuid(), new Entry(entry.uuid(), entry.name(), entry.dimension(),
                entry.x(), entry.y(), entry.z(), lastUsed, entry.nodes(), entry.wires()));
        dirty = true;
    }

    public static synchronized boolean forget(String uuid) {
        if (!ENTRIES.containsKey(uuid)) {
            return false;
        }
        ENTRIES.remove(uuid);
        dirty = true;
        return true;
    }

    public static synchronized void load() {
        Path path = file();
        if (!Files.exists(path)) {
            return;
        }
        try {
            JsonElement root = JsonParser.parseString(Files.readString(path));
            if (!root.isJsonObject()) {
                return;
            }
            ENTRIES.clear();
            for (Map.Entry<String, JsonElement> line : root.getAsJsonObject().entrySet()) {
                if (!line.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject value = line.getValue().getAsJsonObject();
                ENTRIES.put(line.getKey(), new Entry(line.getKey(),
                        opt(value, "name"), opt(value, "dimension"),
                        optInt(value, "x"), optInt(value, "y"), optInt(value, "z"),
                        value.has("lastUsed") ? value.get("lastUsed").getAsLong() : 0L,
                        optInt(value, "nodes"), optInt(value, "wires")));
            }
        } catch (RuntimeException | IOException e) {
            LogicBlockMod.LOGGER.warn("Could not read the chip registry", e);
        }
    }

    public static synchronized void flush() {
        if (!dirty) {
            return;
        }
        try {
            Files.createDirectories(directory());
            JsonObject root = new JsonObject();
            for (Entry entry : ENTRIES.values()) {
                JsonObject value = new JsonObject();
                value.addProperty("name", entry.name());
                value.addProperty("dimension", entry.dimension());
                value.addProperty("x", entry.x());
                value.addProperty("y", entry.y());
                value.addProperty("z", entry.z());
                value.addProperty("lastUsed", entry.lastUsed());
                value.addProperty("nodes", entry.nodes());
                value.addProperty("wires", entry.wires());
                root.add(entry.uuid(), value);
            }
            Files.writeString(file(), GSON.toJson(root));
            dirty = false;
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Could not write the chip registry", e);
        }
    }

    private static String opt(JsonObject object, String key) {
        return object.has(key) ? object.get(key).getAsString() : "";
    }

    private static int optInt(JsonObject object, String key) {
        return object.has(key) ? object.get(key).getAsInt() : 0;
    }

    public static synchronized int size() {
        return ENTRIES.size();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (ticksSinceFlush++ < FLUSH_TICKS) {
            return;
        }
        ticksSinceFlush = 0;
        flush();
    }
}
