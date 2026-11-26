package cn.ussshenzhou.notenoughbandwidth.chunkcache;

import cn.ussshenzhou.notenoughbandwidth.config.NebConfig;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import cn.ussshenzhou.notenoughbandwidth.network.ChunkCacheManifestPayload;
import net.minecraft.client.MinecraftClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Saves received chunk bodies to the persistent terrain cache without blocking the render or network thread. */
public final class ChunkCacheWriter {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-ChunkCacheWriter");
    private static final AtomicLong QUEUED = new AtomicLong();
    private static final ThreadPoolExecutor CACHE_WRITER = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        // Room for a whole view distance of chunks arriving at once: the server assumes each one gets stored.
        new ArrayBlockingQueue<>(1024), runnable -> { Thread thread = new Thread(runnable, "NEB-ChunkCacheWriter"); thread.setDaemon(true); return thread; });

    private ChunkCacheWriter() {}

    /** Queues {@code body} (the exact bytes after the chunk X/Z) for the cache; dropped silently when full or disabled. */
    public static void save(byte[] body) {
        if (body == null || !NebConfig.get().cache.enabled || !ChunkCacheManager.isClientEnabled()) return;
        long generation = ChunkCacheManager.generation();
        if (QUEUED.addAndGet(body.length) > 16L * 1024 * 1024) { QUEUED.addAndGet(-body.length); return; }
        try {
            CACHE_WRITER.execute(() -> {
                try {
                    long hash = CacheDigest.hash(body);
                    if (generation != ChunkCacheManager.generation() || ChunkCacheManager.getClientCachedChunk(hash) != null) return;
                    if (!ChunkCacheManager.cacheIfCurrent(generation, hash, body)) return;
                    ChunkCacheManager.evictAndRebuildIfNeeded();
                    if (ChunkCacheManager.drainAndShouldResend()) {
                        MinecraftClient.getInstance().execute(() -> {
                            if (generation != ChunkCacheManager.generation()) return;
                            byte[] bloom = ChunkCacheManager.getClientBloomFilterBytes();
                            if (bloom != null) ClientPlayNetworking.send(new ChunkCacheManifestPayload(bloom));
                        });
                    }
                } catch (RuntimeException failure) { LOGGER.warn("Optional cache save skipped", failure); }
                finally { QUEUED.addAndGet(-body.length); }
            });
        } catch (RejectedExecutionException full) { QUEUED.addAndGet(-body.length); }
    }
}
