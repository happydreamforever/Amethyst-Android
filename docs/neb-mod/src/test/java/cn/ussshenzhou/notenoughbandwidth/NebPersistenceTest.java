package cn.ussshenzhou.notenoughbandwidth;

import cn.ussshenzhou.notenoughbandwidth.chunkcache.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class NebPersistenceTest {
    @TempDir Path directory;
    @BeforeEach void init() throws Exception { NebInteropTest.config(); }
    @AfterEach void close() { ChunkCacheManager.onClientDisconnect(); }
    @Test void compressedLevelDbSurvivesCloseAndReopen() throws Exception {
        byte[] body = new byte[10000]; new Random(42).nextBytes(body); long hash = CacheDigest.hash(body);
        try (var store = new ChunkCacheDatabase(directory, 1024 * 1024)) { store.put(hash, body); }
        try (var store = new ChunkCacheDatabase(directory, 1024 * 1024)) {
            assertTrue(store.getAllHashes().contains(hash)); assertArrayEquals(body, store.get(hash));
        }
    }
    @Test void invalidHashCannotEnterPersistentCache() throws Exception {
        try (var store = new ChunkCacheDatabase(directory, 1024 * 1024)) {
            assertThrows(IllegalArgumentException.class, () -> store.put(5, new byte[]{1,2,3}));
            assertTrue(store.getAllHashes().isEmpty());
        }
    }
    @Test void queuedSaveFromPreviousConnectionCannotWriteIntoNewServerCache() {
        ChunkCacheManager.setGameDir(directory); ChunkCacheManager.setPaperConnection(true);
        ChunkCacheManager.onClientConnect("server-A"); long old = ChunkCacheManager.generation();
        ChunkCacheManager.onClientDisconnect(); ChunkCacheManager.setPaperConnection(true);
        ChunkCacheManager.onClientConnect("server-B"); byte[] body = {1,2,3};
        assertFalse(ChunkCacheManager.cacheIfCurrent(old, CacheDigest.hash(body), body));
        assertNull(ChunkCacheManager.getClientCachedChunk(CacheDigest.hash(body)));
    }
    @Test void serverCacheNamespacesAreSeparate() {
        byte[] body = {4,5,6}; long hash = CacheDigest.hash(body);
        ChunkCacheManager.setGameDir(directory); ChunkCacheManager.onClientConnect("server-A");
        assertTrue(ChunkCacheManager.cacheIfCurrent(ChunkCacheManager.generation(), hash, body));
        ChunkCacheManager.onClientDisconnect(); ChunkCacheManager.onClientConnect("server-B"); assertNull(ChunkCacheManager.getClientCachedChunk(hash));
        ChunkCacheManager.onClientDisconnect(); ChunkCacheManager.onClientConnect("server-A"); assertArrayEquals(body, ChunkCacheManager.getClientCachedChunk(hash));
    }
    @Test void completedSavesUseTinyUpdatesAndInitialBloomFitsPaperLimit() {
        byte[] body = {7,8,9}; long hash = CacheDigest.hash(body);
        ChunkCacheManager.setGameDir(directory); ChunkCacheManager.setPaperConnection(true); ChunkCacheManager.onClientConnect("paper");
        assertTrue(ChunkCacheManager.cacheIfCurrent(ChunkCacheManager.generation(), hash, body));
        assertArrayEquals(new long[]{hash}, ChunkCacheManager.takeUpdates()); assertEquals(0, ChunkCacheManager.takeUpdates().length);
        assertTrue(ChunkCacheManager.getClientBloomFilterBytes().length < 24576);
    }
    @Test void earlyHandshakeCacheSurvivesLaterIndexSync() {
        ChunkCacheManager.setGameDir(directory); ChunkCacheManager.setPaperConnection(true); ChunkCacheManager.onClientConnect("same-server");
        long generation = ChunkCacheManager.generation(); byte[] early = {1,4,9}; long hash = CacheDigest.hash(early);
        assertTrue(ChunkCacheManager.cacheIfCurrent(generation, hash, early));
        ChunkCacheManager.onClientConnect("same-server"); assertEquals(generation, ChunkCacheManager.generation());
        assertArrayEquals(early, ChunkCacheManager.getClientCachedChunk(hash));
    }
    @Test void disconnectDisablesCaptureOnVanillaServerSwitch() {
        ChunkCacheManager.setGameDir(directory); ChunkCacheManager.onClientConnect("old-server");
        assertTrue(ChunkCacheManager.isClientEnabled()); ChunkCacheManager.resetConnection(); assertFalse(ChunkCacheManager.isClientEnabled());
    }
}
