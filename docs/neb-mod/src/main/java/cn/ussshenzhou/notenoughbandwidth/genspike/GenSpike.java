package cn.ussshenzhou.notenoughbandwidth.genspike;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import cn.ussshenzhou.notenoughbandwidth.config.NebConfig;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.chunk.ChunkStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;

/**
 * Stage 2 feasibility probe. When enabled, it generates a square of fresh overworld chunks as soon as a
 * server (the integrated one, when you open a singleplayer world with the seed of interest) has started,
 * and logs how long that took and how much memory it used. It changes no packets and does nothing by
 * default. Enable with {@code debug.genSpikeChunks} in the config or {@code -Dneb.genSpike=N}.
 */
public final class GenSpike {
    private static final Logger LOGGER = LoggerFactory.getLogger(ModConstants.MOD_ID);
    public static final String PROP = "neb.genSpike";

    private GenSpike() {}

    public static void install() {
        if (requested() <= 0) return;
        ServerLifecycleEvents.SERVER_STARTED.register(GenSpike::run);
        LOGGER.info("[NEB-GEN] generation probe armed for {} chunks", requested());
    }

    static int requested() {
        int fromProperty = Integer.getInteger(PROP, 0);
        return fromProperty > 0 ? fromProperty : Math.max(0, NebConfig.get().debug.genSpikeChunks);
    }

    private static void run(MinecraftServer server) {
        int wanted = Math.min(requested(), 1024);
        // Run off the thread that started the server so the world finishes loading first.
        Thread worker = new Thread(() -> server.execute(() -> probe(server, wanted)), "neb-gen-probe");
        worker.setDaemon(true);
        worker.start();
    }

    private static void probe(MinecraftServer server, int wanted) {
        ServerWorld world = server.getOverworld();
        int side = gridSide(wanted);
        // A random far-away origin so a repeated run generates new chunks instead of reading saved ones.
        int originX = 300 + (int) (System.nanoTime() % 4000), originZ = 300 + (int) ((System.nanoTime() >>> 7) % 4000);
        long[] callNanos = new long[side * side];
        Runtime runtime = Runtime.getRuntime();
        long heapBefore = runtime.totalMemory() - runtime.freeMemory();
        long started = System.nanoTime();
        int index = 0;
        for (int dz = 0; dz < side; dz++) {
            for (int dx = 0; dx < side; dx++) {
                long t0 = System.nanoTime();
                world.getChunkManager().getChunk(originX + dx, originZ + dz, ChunkStatus.FULL, true);
                callNanos[index++] = System.nanoTime() - t0;
            }
        }
        long total = System.nanoTime() - started;
        long heapAfter = runtime.totalMemory() - runtime.freeMemory();
        LOGGER.info("[NEB-GEN] seed={} chunks={} ({}x{} at chunk {},{}) total={} ms ({} ms/chunk) call-ms p50={} p95={} max={} | heap before={} MB after={} MB max={} MB | cpus={}",
            world.getSeed(), callNanos.length, side, side, originX, originZ,
            total / 1_000_000L, String.format("%.1f", total / 1e6 / callNanos.length),
            String.format("%.1f", percentile(callNanos, 0.50) / 1e6), String.format("%.1f", percentile(callNanos, 0.95) / 1e6),
            String.format("%.1f", percentile(callNanos, 1.0) / 1e6),
            heapBefore >> 20, heapAfter >> 20, runtime.maxMemory() >> 20, runtime.availableProcessors());
    }

    static int gridSide(int chunks) {
        return Math.max(1, (int) Math.ceil(Math.sqrt(chunks)));
    }

    /** Nearest-rank percentile of {@code values} (0 < q <= 1). */
    static long percentile(long[] values, double q) {
        if (values.length == 0) return 0;
        long[] sorted = values.clone();
        Arrays.sort(sorted);
        int rank = (int) Math.ceil(q * sorted.length);
        return sorted[Math.max(0, Math.min(sorted.length - 1, rank - 1))];
    }
}
