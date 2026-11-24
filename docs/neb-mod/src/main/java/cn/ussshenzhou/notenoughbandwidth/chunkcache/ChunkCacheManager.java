package cn.ussshenzhou.notenoughbandwidth.chunkcache;

import cn.ussshenzhou.notenoughbandwidth.config.NebConfig;
import cn.ussshenzhou.notenoughbandwidth.network.ClientSessionLog;
import com.google.common.hash.BloomFilter;
import com.google.common.hash.Funnels;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.network.ClientConnection;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.WeakHashMap;

/**
 * Central coordinator for the chunk content-hash cache.
 *
 * CLIENT SIDE: one active DB per server session, bloom filter built from DB keys on connect.
 * SERVER SIDE: per-connection bloom filter received from the client on join.
 */
public class ChunkCacheManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-ChunkCache");
    /**
     * The manifest filter is sized to the hashes it actually holds, plus room for chunks cached
     * later in the session (servers older than 1.2.0 add those to the same filter). A fixed
     * 16,384-entry filter cost 19.6 KB (about 6.7 KB on the wire) on every join, whatever the
     * cache size; 1.2.0 servers track session additions exactly instead.
     */
    static final int BLOOM_MIN_INSERTIONS = 512;
    static final int BLOOM_SESSION_HEADROOM = 512;
    /** The Paper plugin rejects filters over 3,071 longs (about 20,500 entries at 1%). */
    static final int BLOOM_MAX_INSERTIONS = 20_000;
    private static final double BLOOM_FPR = 0.01;

    // --- Client state ---
    @Nullable private static ChunkCacheDatabase clientDb;
    /** Hashes stored in the client DB; the manifest filter is built from these when sent. */
    @Nullable private static LongOpenHashSet clientHashes;
    @Nullable private static Path gameDir;

    // How many new chunks must be cached before we push an updated bloom filter to the server.
    private static final int RESEND_THRESHOLD = 64;
    private static int pendingNewChunks = 0;
    private static long generation;
    private static String activeServer;
    private static boolean manifestRefresh;
    private static long lastManifest;
    public static synchronized byte[] takeManifestRefresh() {
        if (!paperConnection || !manifestRefresh || System.nanoTime() - lastManifest < 30_000_000_000L) return null;
        manifestRefresh = false; lastManifest = System.nanoTime(); return getClientBloomFilterBytes();
    }
    private static boolean paperConnection;
    private static final java.util.LinkedHashSet<Long> updates = new java.util.LinkedHashSet<>();
    public static synchronized long generation() { return generation; }
    public static synchronized void setPaperConnection(boolean value) { paperConnection = value; }
    public static synchronized void resetConnection() {
        ExactChunkSnapshots.clear();
        generation++; paperConnection = false; updates.clear(); pendingNewChunks = 0;
        if (clientDb != null) { clientDb.close(); clientDb = null; }
        clientHashes = null; activeServer = null;
    }
    public static synchronized boolean cacheIfCurrent(long expected, long hash, byte[] bytes) {
        if (expected != generation || clientDb == null) return false;
        cacheChunk(hash, bytes); return true;
    }
    public static synchronized long[] takeUpdates() {
        if (!paperConnection || updates.isEmpty()) return new long[0];
        long[] batch = updates.stream().limit(128).mapToLong(Long::longValue).toArray();
        for (long hash : batch) updates.remove(hash);
        return batch;
    }

    // --- Server state ---
    // Separate lock object so server-side bloom filter operations don't contend
    // with client-side DB operations (which hold the class monitor).
    private static final Object SERVER_LOCK = new Object();
    private static final WeakHashMap<ClientConnection, BloomFilter<Long>> SERVER_BLOOM_FILTERS =
            new WeakHashMap<>();

    // -------------------------------------------------------------------------
    // Client-side API
    // -------------------------------------------------------------------------

    public static void setGameDir(Path dir) {
        gameDir = dir;
    }

    /**
     * Called when the client connects to a server. Opens the DB and builds the bloom filter.
     * serverAddress is used to namespace the cache directory.
     */
    public static synchronized void onClientConnect(String serverAddress) {
        if (clientDb != null && serverAddress.equals(activeServer)) return;
        activeServer = serverAddress;
        generation++; updates.clear(); manifestRefresh = false; lastManifest = System.nanoTime();
        if (gameDir == null) {
            LOGGER.error("Game dir not set, chunk cache disabled");
            return;
        }
        // Close any leftover DB from a previous session (e.g. Velocity server switch
        // where DISCONNECT may not fire before the new INIT).
        if (clientDb != null) {
            clientDb.close();
            clientDb = null;
        }
        clientHashes = null;
        pendingNewChunks = 0;

        var cfg = NebConfig.get().cache;
        if (!cfg.enabled) return;

        try {
            Path cacheDir = gameDir.resolve("neb_cache").resolve(addressHash(serverAddress));
            Files.createDirectories(cacheDir);
            long maxBytes = cfg.maxBytes();
            clientDb = new ChunkCacheDatabase(cacheDir, maxBytes);

            // Build bloom filter from all stored hashes.
            LongSet hashes = clientDb.getAllHashes();
            clientHashes = new LongOpenHashSet(hashes);
            LOGGER.info("Chunk cache opened: {} entries in bloom filter for {}", hashes.size(), serverAddress);
            ClientSessionLog.cacheOpened(serverAddress, hashes.size());
        } catch (IOException e) {
            LOGGER.error("Failed to open chunk cache for {}", serverAddress, e);
            clientDb = null;
            clientHashes = null;
        }
    }

    public static synchronized void onClientDisconnect() {
        resetConnection();
        if (clientDb != null) {
            clientDb.close();
            clientDb = null;
        }
        clientHashes = null;
    }

    /** Returns bloom filter bytes to send to the server, or null if cache is disabled/empty. */
    @Nullable
    public static synchronized byte[] getClientBloomFilterBytes() {
        if (clientHashes == null) return null;
        try {
            var out = new ByteArrayOutputStream();
            manifestFilter(clientHashes).writeTo(out);
            return out.toByteArray();
        } catch (IOException e) {
            LOGGER.error("Failed to serialize bloom filter", e);
            return null;
        }
    }

    /** Bloom filter holding {@code hashes}, sized to them plus session headroom. */
    static BloomFilter<Long> manifestFilter(LongSet hashes) {
        int expected = Math.min(BLOOM_MAX_INSERTIONS, Math.max(BLOOM_MIN_INSERTIONS, hashes.size() + BLOOM_SESSION_HEADROOM));
        BloomFilter<Long> filter = BloomFilter.create(Funnels.longFunnel(), expected, BLOOM_FPR);
        hashes.forEach((long h) -> filter.put(h));
        return filter;
    }

    @Nullable
    public static synchronized byte[] getClientCachedChunk(long hash) {
        if (clientDb == null) return null;
        try { return clientDb.get(hash); }
        catch (RuntimeException corrupt) { clientDb.delete(hash); if (clientHashes != null) clientHashes.remove(hash); return null; }
    }

    public static synchronized void deleteClientCachedChunk(long hash) {
        if (clientDb != null) clientDb.delete(hash);
        if (clientHashes != null) clientHashes.remove(hash);
    }

    public static synchronized void cacheChunk(long hash, byte[] data) {
        if (clientDb == null) return;
        clientDb.put(hash, data);
        ClientSessionLog.persisted(data.length);
        if (paperConnection) {
            updates.add(hash);
            // At most the writer's bounded burst is waiting between the one-second update flushes.
            if (updates.size() > 512) updates.remove(updates.iterator().next());
        }
        if (clientHashes != null) {
            clientHashes.add(hash);
            pendingNewChunks++;
        }
    }

    /**
     * Returns true (and resets the counter) when enough new chunks have been cached
     * to warrant pushing an updated bloom filter to the server.
     * Called from the cache-writer background thread; the caller is responsible for
     * dispatching the actual packet send to the main thread.
     */
    public static synchronized boolean drainAndShouldResend() {
        if (paperConnection || pendingNewChunks < RESEND_THRESHOLD) return false;
        pendingNewChunks = 0;
        return true;
    }

    /**
     * Runs DB eviction and rebuilds the bloom filter so it no longer contains
     * hashes for entries that were deleted.
     *
     * Synchronized to prevent new cache writes from racing between eviction
     * and bloom filter rebuild, which would leave the filter in an
     * inconsistent state (stale entries present, new entries missing).
     */
    public static synchronized void evictAndRebuildIfNeeded() {
        if (clientDb == null) return;

        boolean evicted = clientDb.evictIfNeeded();

        if (evicted) {
            refreshClientHashes(); manifestRefresh = true;
        }
    }

    private static void refreshClientHashes() {
        clientHashes = new LongOpenHashSet(clientDb.getAllHashes());
        LOGGER.info("Refreshed cache manifest after eviction: {} entries", clientHashes.size());
    }

    public static synchronized boolean isClientEnabled() {
        return clientDb != null;
    }

    // -------------------------------------------------------------------------
    // Server-side API
    // -------------------------------------------------------------------------

    /** Stores the bloom filter received from the client for a given connection. */
    public static void setServerBloomFilter(ClientConnection connection, byte[] bloomFilterBytes) {
        try {
            BloomFilter<Long> filter = BloomFilter.readFrom(
                    new ByteArrayInputStream(bloomFilterBytes), Funnels.longFunnel());
            synchronized (SERVER_LOCK) {
                SERVER_BLOOM_FILTERS.put(connection, filter);
            }
            LOGGER.debug("Stored bloom filter for {}", connection.getAddress());
        } catch (IOException e) {
            LOGGER.error("Failed to deserialize client bloom filter", e);
        }
    }

    /**
     * Returns true if the client has likely cached a chunk with this hash.
     * Returns false conservatively when no bloom filter is available.
     */
    public static boolean serverMightHaveChunk(ClientConnection connection, long hash) {
        BloomFilter<Long> filter;
        synchronized (SERVER_LOCK) {
            filter = SERVER_BLOOM_FILTERS.get(connection);
        }
        return filter != null && filter.mightContain(hash);
    }

    public static void removeServerBloomFilter(ClientConnection connection) {
        synchronized (SERVER_LOCK) {
            SERVER_BLOOM_FILTERS.remove(connection);
        }
    }

    // -------------------------------------------------------------------------
    // Internals
    // -------------------------------------------------------------------------

    private static String addressHash(String address) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(address.getBytes(StandardCharsets.UTF_8));
            // Use first 8 bytes → 16 hex chars as directory name
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is always available
            throw new AssertionError(e);
        }
    }
}
