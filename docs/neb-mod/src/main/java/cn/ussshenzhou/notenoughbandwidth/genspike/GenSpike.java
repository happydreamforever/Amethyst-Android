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
        if (baselineSeed() != null) ServerLifecycleEvents.SERVER_STARTED.register(GenSpike::baselineProbe);
        if (requested() <= 0) return;
        ServerLifecycleEvents.SERVER_STARTED.register(GenSpike::run);
        LOGGER.info("[NEB-GEN] generation probe armed for {} chunks", requested());
    }

    static int requested() {
        int fromProperty = Integer.getInteger(PROP, 0);
        return fromProperty > 0 ? fromProperty : Math.max(0, NebConfig.get().debug.genSpikeChunks);
    }

    static String baselineSeed() {
        String p = System.getProperty("neb.baselineProbe");
        if (p != null && !p.isBlank()) return p.trim();
        String c = NebConfig.get().debug.genSpikeBaselineSeed;
        return c == null || c.isBlank() ? null : c.trim();
    }

    private static void baselineProbe(MinecraftServer outer) {
        if (outer instanceof BaselineServer) return; // the hidden server fires the same lifecycle events
        Thread t = new Thread(() -> {
            try {
                long seed = Long.parseLong(baselineSeed());
                int origin = Integer.getInteger("neb.genSpikeOrigin", 200) - 4;
                Runtime rt = Runtime.getRuntime();
                long t0 = System.nanoTime();
                BaselineServer server = BaselineServer.start(seed);
                while (true) { try { if (server.getOverworld() != null && server.isRunning()) break; } catch (RuntimeException notYet) {} Thread.sleep(200); }
                LOGGER.info("[NEB-BASE] hidden server up in {} ms, heap used {} MB", (System.nanoTime() - t0) / 1_000_000, (rt.totalMemory() - rt.freeMemory()) >> 20);
                int regions = Integer.getInteger("neb.baselineRegions", 3);
                BaselineFps fps = BaselineFps.create();
                for (int k = 0; k < regions; k++) {
                    java.util.concurrent.CompletableFuture<java.util.List<net.minecraft.world.chunk.Chunk>> done = new java.util.concurrent.CompletableFuture<>();
                    final int ox = origin + 8 * k;
                    long t1 = System.nanoTime();
                    fps.reset();
                    server.execute(() -> { try { done.complete(server.generateRegion(ox, origin)); } catch (Throwable e) { done.completeExceptionally(e); } });
                    java.util.List<net.minecraft.world.chunk.Chunk> chunks = done.get();
                    long ms = (System.nanoTime() - t1) / 1_000_000;
                    LOGGER.info("[NEB-BASE] region {} at chunk {},{} generated in {} ms ({} ms/chunk of 100), heap used {} MB of {} MB, fps {}",
                        k, ox, origin, ms, ms / 100, (rt.totalMemory() - rt.freeMemory()) >> 20, rt.maxMemory() >> 20, fps.summary());
                    if (k == 0 && Boolean.getBoolean("neb.baselineDump")) {
                        java.util.concurrent.CompletableFuture<Void> dumped = new java.util.concurrent.CompletableFuture<>();
                        server.execute(() -> { try { dump(server.getOverworld(), chunks); dumped.complete(null); } catch (Throwable e) { dumped.completeExceptionally(e); } });
                        dumped.get();
                    }
                }
                server.stop(false);
            } catch (Throwable e) { LOGGER.warn("[NEB-BASE] failed", e); }
        }, "neb-baseline-probe");
        t.setDaemon(true); t.start();
    }

    private static void run(MinecraftServer server) {
        if (server instanceof BaselineServer) return;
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
        boolean dump = NebConfig.get().debug.genSpikeDump || Boolean.getBoolean("neb.genSpikeDump");
        // Dump mode uses a fixed origin so the chunks can be compared with a server-side regeneration.
        int shift = Integer.getInteger("neb.genSpikeOrigin", 0);
        int originX = dump ? shift - (side / 2) : 300 + (int) (System.nanoTime() % 4000);
        int originZ = dump ? shift - (side / 2) : 300 + (int) ((System.nanoTime() >>> 7) % 4000);
        java.util.List<net.minecraft.world.chunk.Chunk> generated = new java.util.ArrayList<>();
        long[] callNanos = new long[side * side];
        Runtime runtime = Runtime.getRuntime();
        long heapBefore = runtime.totalMemory() - runtime.freeMemory();
        long started = System.nanoTime();
        int index = 0;
        if (dump && !Boolean.getBoolean("neb.genSpikeSequential")) {
            // Staged order: every chunk of a 10x10 block (the 8x8 under test plus a ring) to CARVERS first, then
            // FEATURES one chunk at a time in row-major order, then FULL. Which chunk decorates first decides who
            // wins where features overlap, so fixing the order makes the result repeatable.
            for (int dz = -1; dz <= side; dz++) for (int dx = -1; dx <= side; dx++)
                world.getChunkManager().getChunk(originX + dx, originZ + dz, ChunkStatus.CARVERS, true);
            for (int dz = -1; dz <= side; dz++) for (int dx = -1; dx <= side; dx++)
                world.getChunkManager().getChunk(originX + dx, originZ + dz, ChunkStatus.FEATURES, true);
        }
        for (int dz = 0; dz < side; dz++) {
            for (int dx = 0; dx < side; dx++) {
                long t0 = System.nanoTime();
                generated.add(world.getChunkManager().getChunk(originX + dx, originZ + dz, ChunkStatus.FULL, true));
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
        if (dump) dump(world, generated);
    }

    /** Writes every block state of the generated chunks to {@code <gameDir>/neb-gen-dump.bin} and logs one hash per chunk. */
    private static void dump(ServerWorld world, java.util.List<net.minecraft.world.chunk.Chunk> chunks) {
        java.nio.file.Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("neb-gen-dump.bin");
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(new java.io.BufferedOutputStream(
                new java.util.zip.DeflaterOutputStream(java.nio.file.Files.newOutputStream(file))))) {
            out.writeInt(0x4e474431); // "NGD1"
            out.writeLong(world.getSeed());
            out.writeInt(world.getBottomY());
            out.writeInt(chunks.size());
            java.security.MessageDigest all = java.security.MessageDigest.getInstance("SHA-256");
            for (net.minecraft.world.chunk.Chunk chunk : chunks) {
                java.util.Map<String, Integer> palette = new java.util.LinkedHashMap<>();
                int sections = chunk.getHeight() >> 4;
                short[] cells = new short[sections * 4096];
                java.util.Map<net.minecraft.block.BlockState, Integer> byState = new java.util.HashMap<>();
                int n = 0;
                net.minecraft.util.math.BlockPos.Mutable pos = new net.minecraft.util.math.BlockPos.Mutable();
                for (int s = 0; s < sections; s++) {
                    for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        net.minecraft.block.BlockState state = chunk.getBlockState(pos.set(x, world.getBottomY() + s * 16 + y, z));
                        Integer id = byState.get(state);
                        if (id == null) {
                            String name = stateName(state);
                            id = palette.computeIfAbsent(name, k -> palette.size());
                            byState.put(state, id);
                        }
                        cells[n++] = (short) (int) id;
                    }
                }
                out.writeInt(chunk.getPos().x); out.writeInt(chunk.getPos().z);
                out.writeShort(palette.size());
                for (String name : palette.keySet()) out.writeUTF(name);
                for (short c : cells) out.writeShort(c);
                // Hash of the cell names in order, independent of palette order.
                java.security.MessageDigest content = java.security.MessageDigest.getInstance("SHA-256");
                String[] names = palette.keySet().toArray(new String[0]);
                for (short c : cells) { content.update(names[c].getBytes(java.nio.charset.StandardCharsets.UTF_8)); content.update((byte) 10); }
                byte[] h = content.digest();
                all.update(h);
                LOGGER.info("[NEB-GEN-HASH] chunk {} {} {}", chunk.getPos().x, chunk.getPos().z, java.util.HexFormat.of().formatHex(h, 0, 6));
            }
            LOGGER.info("[NEB-GEN-HASH] all {} chunks {} dump={}", chunks.size(), java.util.HexFormat.of().formatHex(all.digest(), 0, 8), file);
        } catch (Exception e) {
            LOGGER.warn("[NEB-GEN] dump failed", e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static String stateName(net.minecraft.block.BlockState state) {
        StringBuilder sb = new StringBuilder(net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).toString());
        java.util.TreeMap<String, String> props = new java.util.TreeMap<>();
        for (net.minecraft.state.property.Property property : state.getProperties()) {
            props.put(property.getName(), property.name((Comparable) state.get(property)));
        }
        if (!props.isEmpty()) {
            sb.append('|');
            boolean first = true;
            for (java.util.Map.Entry<String, String> e : props.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(e.getKey()).append('=').append(e.getValue());
            }
        }
        return sb.toString();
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
