package net.solecraft.chunkcache;

import net.solecraft.chunkcache.protocol.CacheProtocol;
import net.solecraft.chunkcache.protocol.CacheProtocol.Entry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class ChunkCacheStoreTest {
    @TempDir Path directory;
    private static Entry entry(int x, byte[] body) { return new Entry(x, -7, CacheProtocol.hash(body)); }
    private static byte[] body(int seed) { byte[] data = new byte[16384]; new Random(seed).nextBytes(data); return data; }
    private Path onlyFile() throws Exception {
        try (var paths = Files.walk(directory.resolve("chunk-cache/v2"))) {
            return paths.filter(path -> path.toString().endsWith(".scc")).findFirst().orElseThrow();
        }
    }
    @Test void persistsAcrossCompleteStoreRestart() throws Exception {
        byte[] body = body(1); Entry entry = entry(-123, body);
        try (var store = new ChunkCacheStore(directory)) {
            assertTrue(store.write("world-A/overworld", entry, body).get(5, TimeUnit.SECONDS));
        }
        try (var reopened = new ChunkCacheStore(directory)) {
            assertEquals(List.of(entry), reopened.inventory("world-A/overworld", -123, -7, 4));
            assertArrayEquals(body, reopened.read("world-A/overworld", entry));
        }
    }
    @Test void corruptBodyBecomesMissAndIsRemoved() throws Exception {
        byte[] body = body(2); Entry entry = entry(1, body);
        try (var store = new ChunkCacheStore(directory)) {
            assertTrue(store.write("world", entry, body).get());
            byte[] damaged = Files.readAllBytes(onlyFile()); damaged[damaged.length / 2] ^= 0x7f;
            Files.write(onlyFile(), damaged);
            assertNull(store.read("world", entry)); assertEquals(0, store.totalEntries());
        }
    }
    @Test void deletedFileBecomesMiss() throws Exception {
        byte[] body = body(3); Entry entry = entry(1, body);
        try (var store = new ChunkCacheStore(directory)) {
            store.write("world", entry, body).get(); Files.delete(onlyFile());
            assertNull(store.read("world", entry)); assertEquals(0, store.totalEntries());
        }
    }
    @Test void sameCoordinatesInOtherWorldOrDimensionDoNotCollide() throws Exception {
        byte[] first = body(4), second = body(5);
        try (var store = new ChunkCacheStore(directory)) {
            store.write("world-A/overworld", entry(1, first), first).get();
            store.write("world-B/overworld", entry(1, second), second).get();
            store.write("world-A/nether", entry(1, second), second).get();
            assertArrayEquals(first, store.read("world-A/overworld", entry(1, first)));
            assertNull(store.read("world-B/overworld", entry(1, first)));
            assertEquals(3, store.totalEntries());
        }
    }
    @Test void terrainChangeReplacesPreviousSnapshot() throws Exception {
        byte[] oldBody = body(6), newBody = body(7);
        try (var store = new ChunkCacheStore(directory)) {
            store.write("world", entry(1, oldBody), oldBody).get();
            store.write("world", entry(1, newBody), newBody).get();
            assertNull(store.read("world", entry(1, oldBody)));
            assertArrayEquals(newBody, store.read("world", entry(1, newBody)));
            assertEquals(1, store.totalEntries());
        }
    }
    @Test void liveEntryQuotaEvictsLeastRecentlyUsed() throws Exception {
        byte[] body = body(8);
        try (var store = ChunkCacheStore.open(directory, 1024 * 1024, 2)) {
            store.write("world", entry(1, body), body).get(); store.write("world", entry(2, body), body).get();
            assertNotNull(store.read("world", entry(1, body)));
            store.write("world", entry(3, body), body).get();
            assertNotNull(store.read("world", entry(1, body))); assertNull(store.read("world", entry(2, body)));
            assertEquals(2, store.totalEntries());
        }
    }
    @Test void liveByteQuotaDoesNotAdvertiseUnretainedFile() throws Exception {
        byte[] body = body(9);
        try (var store = ChunkCacheStore.open(directory, 1024, 100)) {
            assertFalse(store.write("world", entry(1, body), body).get());
            assertEquals(0, store.totalEntries()); assertTrue(store.diskBytes() <= 1024);
        }
    }
    @Test void compressionActuallyReducesStorage() throws Exception {
        byte[] body = new byte[32768]; Arrays.fill(body, (byte) 5);
        try (var store = new ChunkCacheStore(directory)) {
            assertTrue(store.write("world", entry(1, body), body).get());
            assertTrue(store.diskBytes() < body.length / 10);
            assertArrayEquals(body, store.read("world", entry(1, body)));
        }
    }
    @Test void corruptHeaderAndInterruptedWriteDoNotSurviveRestart() throws Exception {
        byte[] body = body(10);
        try (var store = new ChunkCacheStore(directory)) { store.write("world", entry(1, body), body).get(); }
        Path file = onlyFile(); Files.write(file, new byte[]{1,2,3});
        Path partial = file.resolveSibling("chunk-interrupted.tmp"); Files.write(partial, body);
        try (var store = new ChunkCacheStore(directory)) {
            assertEquals(0, store.totalEntries()); assertFalse(Files.exists(partial));
        }
    }
    @Test void rejectsWrongDigestAndOversizedData() throws Exception {
        byte[] body = body(11);
        try (var store = new ChunkCacheStore(directory)) {
            assertFalse(store.write("world", entry(1, body(12)), body).get());
            byte[] huge = new byte[CacheProtocol.MAX_BODY + 1];
            assertFalse(store.write("world", entry(1, huge), huge).get());
            assertEquals(0, store.totalEntries());
        }
    }
    @Test void inventoryOnlyContainsNearbyChunks() throws Exception {
        byte[] body = body(13);
        try (var store = new ChunkCacheStore(directory)) {
            store.write("world", entry(1, body), body).get(); store.write("world", entry(1000, body), body).get();
            assertEquals(List.of(entry(1, body)), store.inventory("world", 0, -7, 32));
        }
    }
    @Test void disabledStoreAdvertisesNothing() throws Exception {
        try (var store = ChunkCacheStore.disabled()) {
            assertFalse(store.isActive()); assertFalse(store.write("world", entry(0, body(1)), body(1)).get());
            assertTrue(store.inventory("world", 0, 0, 32).isEmpty());
        }
    }
}
