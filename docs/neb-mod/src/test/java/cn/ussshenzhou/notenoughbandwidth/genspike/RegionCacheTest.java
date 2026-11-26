package cn.ussshenzhou.notenoughbandwidth.genspike;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RegionCacheTest {
    private static byte[][] region(long seed) {
        Random random = new Random(seed);
        byte[][] bodies = new byte[64][];
        for (int i = 0; i < bodies.length; i++) {
            bodies[i] = new byte[100 + random.nextInt(400)];
            random.nextBytes(bodies[i]);
        }
        return bodies;
    }

    @Test void aRegionIsReadBackAfterReopeningAndOnlyForItsOwnWorld(@TempDir Path root) throws IOException {
        long key = BaselineClient.key(-3, 9);
        RegionCache.open(root, "one", 1_000_000).save(key, region(1));
        assertArrayEquals(region(1), RegionCache.open(root, "one", 1_000_000).load(key));
        assertNull(RegionCache.open(root, "two", 1_000_000).load(key));
        assertNull(RegionCache.open(root, "one", 1_000_000).load(BaselineClient.key(9, -3)));
    }

    @Test void theRegionsUsedLongestAgoMakeRoom(@TempDir Path root) throws IOException {
        RegionCache cache = RegionCache.open(root, "one", 50_000);
        for (int i = 0; i < 4; i++) {
            cache.save(BaselineClient.key(i, 0), region(i));
            Path file = root.resolve("one").resolve("r." + i + ".0.neb");
            if (Files.exists(file)) Files.setLastModifiedTime(file, FileTime.fromMillis(1_000_000L * (i + 1)));
        }
        assertTrue(cache.bytes() <= 50_000);
        assertNull(cache.load(BaselineClient.key(0, 0)));
        assertNotNull(cache.load(BaselineClient.key(3, 0)));
    }

    @Test void aDamagedFileIsDeleted(@TempDir Path root) throws IOException {
        long key = BaselineClient.key(0, 0);
        RegionCache cache = RegionCache.open(root, "one", 1_000_000);
        cache.save(key, region(2));
        Path file = root.resolve("one").resolve("r.0.0.neb");
        byte[] data = Files.readAllBytes(file);
        data[data.length / 2] ^= 1;
        Files.write(file, data);
        assertNull(cache.load(key));
        assertTrue(Files.notExists(file));
    }

    @Test void theNameChangesWithEverythingTheTerrainDependsOn() {
        String base = RegionCache.identity("g", 1, true, "1.21.11", 1);
        assertNotEquals(base, RegionCache.identity("h", 1, true, "1.21.11", 1));
        assertNotEquals(base, RegionCache.identity("g", 2, true, "1.21.11", 1));
        assertNotEquals(base, RegionCache.identity("g", 1, false, "1.21.11", 1));
        assertNotEquals(base, RegionCache.identity("g", 1, true, "1.21.12", 1));
        assertNotEquals(base, RegionCache.identity("g", 1, true, "1.21.11", 0));
    }
}
