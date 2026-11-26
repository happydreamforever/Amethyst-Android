package cn.ussshenzhou.notenoughbandwidth.genspike;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LastPlacesTest {
    @Test void eachServersPlaceIsRememberedAndTheOldestForgotten(@TempDir Path folder) {
        Path file = folder.resolve("deeper").resolve("last.json");
        LastPlaces places = new LastPlaces(file);
        assertNull(places.get("a"));
        var place = new LastPlaces.Place(-5L, true, 3, 4, -7, 120);
        places.put("a", place);
        assertEquals(place, new LastPlaces(file).get("a"));
        for (int i = 0; i < 19; i++) places.put("server" + i, place);
        places.put("a", place);
        places.put("one-more", place);
        assertNotNull(places.get("a"), "visited again, so not the oldest");
        assertNull(places.get("server0"));
    }

    @Test void aDamagedFileIsIgnored(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("last.json");
        Files.writeString(file, "{ not json");
        assertNull(new LastPlaces(file).get("a"));
    }
}
