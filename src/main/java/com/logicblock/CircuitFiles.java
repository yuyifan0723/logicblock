package com.logicblock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import net.neoforged.fml.loading.FMLPaths;

/**
 * Reading saved designs from the server, which is what {@code /logicblock chip view} needs: a chip
 * placed weeks ago may be in a chunk nobody loads any more, but the file it was saved from is still
 * on disk and can be drawn.
 */
public final class CircuitFiles {
    private static Path overrideDirectory;

    private CircuitFiles() {
    }

    public static Path directory() {
        return overrideDirectory != null
                ? overrideDirectory
                : FMLPaths.GAMEDIR.get().resolve("config").resolve("logicblock").resolve("circuits");
    }

    /** Tests point at a scratch folder rather than a real config directory. */
    static void useDirectory(Path scratch) {
        overrideDirectory = scratch;
    }

    /**
     * The JSON of a stored design, found by the UUID inside the file first and then by name. Null
     * when nothing matches, which the command reports rather than opening an empty window.
     */
    public static String readDesign(String uuid, String name) {
        Path dir = directory();
        if (!Files.isDirectory(dir)) {
            return null;
        }
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> paths = files.filter(path -> path.getFileName().toString().endsWith(".logicblock"))
                    .sorted()
                    .toList();
            String byName = null;
            for (Path path : paths) {
                String text;
                try {
                    text = Files.readString(path);
                } catch (IOException e) {
                    continue;
                }
                if (uuid != null && text.contains("\"uuid\": \"" + uuid + "\"")) {
                    return text;
                }
                if (byName == null && name != null && text.contains("\"name\": \"" + name + "\"")) {
                    byName = text;
                }
            }
            return byName;
        } catch (IOException e) {
            LogicBlockMod.LOGGER.warn("Could not list the saved designs", e);
            return null;
        }
    }
}
