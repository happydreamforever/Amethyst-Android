package cn.ussshenzhou.notenoughbandwidth.genspike;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Where the player last was on each server, with what the terrain there depends on. With it, the regions kept on
 * this device can be at hand again before the server has said anything, in time for the first chunks of a rejoin.
 */
final class LastPlaces {
    private static final int MAX_SERVERS = 20;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** @param x chunk coordinates, in the overworld @param view the server's send distance in chunks */
    record Place(long seed, boolean structures, int random, int view, int x, int z) {}

    private final Path file;

    LastPlaces(Path file) { this.file = file; }

    /** The place remembered for this server, or null. */
    synchronized Place get(String server) { return read().get(server); }

    synchronized void put(String server, Place place) {
        Map<String, Place> all = read();
        // Newest last, so that the one visited longest ago is forgotten first.
        all.remove(server);
        all.put(server, place);
        while (all.size() > MAX_SERVERS) all.remove(all.keySet().iterator().next());
        Path partial = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(partial, GSON.toJson(all), StandardCharsets.UTF_8);
            Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            org.slf4j.LoggerFactory.getLogger("NEB-Baseline").warn("[NEB-BASE] could not remember this place: {}", failure.toString());
        }
    }

    private Map<String, Place> read() {
        try {
            if (Files.isRegularFile(file)) {
                Map<String, Place> all = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeToken<LinkedHashMap<String, Place>>() {}.getType());
                if (all != null) {
                    all.values().removeIf(java.util.Objects::isNull);
                    return all;
                }
            }
        } catch (IOException | RuntimeException damaged) {
            org.slf4j.LoggerFactory.getLogger("NEB-Baseline").warn("[NEB-BASE] forgetting the last places: {}", damaged.toString());
        }
        return new LinkedHashMap<>();
    }
}
