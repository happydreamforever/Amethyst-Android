package cn.ussshenzhou.notenoughbandwidth.mixin;

import cn.ussshenzhou.notenoughbandwidth.NotEnoughBandwidthConfig;
import cn.ussshenzhou.notenoughbandwidth.chunkcache.*;
import cn.ussshenzhou.notenoughbandwidth.network.ChunkCacheManifestPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.slf4j.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

@Mixin(ClientPlayNetworkHandler.class)
public class ClientChunkCacheMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-ChunkCacheWriter");
    private static final AtomicLong QUEUED = new AtomicLong();
    private static final ThreadPoolExecutor CACHE_WRITER = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(64), runnable -> { Thread thread = new Thread(runnable, "NEB-ChunkCacheWriter"); thread.setDaemon(true); return thread; });

    @Inject(method = "onChunkData", at = @At("TAIL"))
    private void nebCacheChunk(ChunkDataS2CPacket packet, CallbackInfo callback) {
        cn.ussshenzhou.notenoughbandwidth.network.ClientSessionLog.fullChunk();
        if (cn.ussshenzhou.notenoughbandwidth.network.ClientSessionLog.isReplaying()) return;
        byte[] body = ExactChunkSnapshots.take(packet);
        if (!NotEnoughBandwidthConfig.get().chunkCacheEnabled || !ChunkCacheManager.isClientEnabled()) return;
        long generation = ChunkCacheManager.generation();
        // A dropped optional capture must not become a differently ordered re-encoding.
        if (body == null) return;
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
