package cn.ussshenzhou.notenoughbandwidth.genspike;

import cn.ussshenzhou.notenoughbandwidth.network.BaselineReadyPayload;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import cn.ussshenzhou.notenoughbandwidth.chunkcodec.ChunkCodecSupport;
import io.netty.buffer.Unpooled;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.WorldChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Stage 2: while connected to a capable server, a hidden vanilla world with the server's seed generates the
 * 8x8-chunk regions around the player (nearest first). Chunks the server sends for a finished region arrive
 * as differences from that terrain. Regions are on the same fixed grid as the server's baseline world and
 * are generated in the same staged order, so both ends hold (nearly) the same blocks.
 */
public final class BaselineClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-Baseline");
    public static final int REGION = 8;
    /** Only the nearest KEPT regions are generated and held, so a finished region is never evicted and rebuilt in a loop. */
    private static final int KEPT = 16;
    private static volatile BaselineClient active;
    private static final AtomicInteger generations = new AtomicInteger();

    private final long seed;
    private final boolean structures;
    private final Map<Long, byte[][]> store = new LinkedHashMap<>();
    private volatile int playerChunkX, playerChunkZ;
    private volatile boolean stopped;
    private Thread thread;
    private long regionsDone, regionNanos, lastIdleLog;

    private BaselineClient(long seed, boolean structures) { this.seed = seed; this.structures = structures; }

    public static long key(int rx, int rz) { return ((long) rz << 32) | (rx & 0xffffffffL); }
    public static int regionOf(int chunk) { return Math.floorDiv(chunk, REGION); }

    /** Server hello: start generating. A second hello for the same seed is ignored. */
    public static synchronized void onHello(long seed, boolean structures) {
        BaselineClient current = active;
        if (current != null && current.seed == seed && !current.stopped) return;
        onDisconnect();
        BaselineClient created = new BaselineClient(seed, structures);
        active = created;
        created.thread = new Thread(created::run, "neb-baseline-client-" + generations.incrementAndGet());
        created.thread.setDaemon(true);
        created.thread.setPriority(Thread.MIN_PRIORITY);
        created.thread.start();
    }

    public static synchronized void onDisconnect() {
        BaselineClient current = active;
        active = null;
        if (current != null) current.stopped = true;
    }

    /** Called every client tick so the generator follows the player. */
    public static void tick(MinecraftClient client) {
        BaselineClient current = active;
        if (current == null || client.player == null) return;
        current.playerChunkX = client.player.getChunkPos().x;
        current.playerChunkZ = client.player.getChunkPos().z;
    }

    /** The baseline chunk body for this chunk, or null when its region is not held. */
    public static byte[] body(int chunkX, int chunkZ) {
        BaselineClient current = active;
        if (current == null) return null;
        synchronized (current.store) {
            byte[][] region = current.store.get(key(regionOf(chunkX), regionOf(chunkZ)));
            return region == null ? null : region[Math.floorMod(chunkZ, REGION) * REGION + Math.floorMod(chunkX, REGION)];
        }
    }

    private void run() {
        BaselineServer server = null;
        try {
            server = BaselineServer.start(seed, structures);
            long deadline = System.nanoTime() + 120_000_000_000L;
            while ((server.getOverworld() == null || !server.isRunning()) && !stopped && System.nanoTime() < deadline) Thread.sleep(100);
            if (stopped || server.getOverworld() == null) return;
            LOGGER.info("[NEB-BASE] hidden world ready (seed {})", seed);
            java.util.Set<Long> failed = new java.util.HashSet<>();
            while (!stopped) {
                int[] next = nextRegion(failed);
                if (next == null) {
                    if (System.nanoTime() - lastIdleLog > 30_000_000_000L) {
                        lastIdleLog = System.nanoTime();
                        LOGGER.info("[NEB-BASE] nothing to generate near region {},{} ({} regions held)", regionOf(playerChunkX), regionOf(playerChunkZ), store.size());
                    }
                    Thread.sleep(500); continue;
                }
                long started = System.nanoTime();
                BaselineServer s = server;
                try {
                    byte[][] region = s.submit(() -> generate(s, next[0], next[1])).join();
                    synchronized (store) {
                        store.put(key(next[0], next[1]), region);
                        while (store.size() > KEPT) store.remove(farthest());
                    }
                    regionsDone++; regionNanos += System.nanoTime() - started;
                    LOGGER.info("[NEB-BASE] region {},{} ready in {} ms (avg {} ms, {} regions)", next[0], next[1],
                        (System.nanoTime() - started) / 1_000_000, regionNanos / regionsDone / 1_000_000, regionsDone);
                    report(key(next[0], next[1]), region);
                } catch (RuntimeException failure) {
                    failed.add(key(next[0], next[1]));
                    LOGGER.warn("[NEB-BASE] region {},{} failed: {}", next[0], next[1], failure.toString());
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception | LinkageError failure) {
            LOGGER.warn("[NEB-BASE] baseline generation unavailable: {}", failure.toString());
        } finally {
            if (server != null) {
                try {
                    // The world is throwaway: saving thousands of chunks only delays the next connection.
                    for (var world : server.getWorlds()) world.savingDisabled = true;
                    server.stop(true);
                } catch (RuntimeException ignored) { }
                deleteTree(server.directory().toFile());
            }
        }
    }

    /** The first missing region among the KEPT nearest usable ones around the player, or null. */
    private int[] nextRegion(java.util.Set<Long> failed) {
        int prx = regionOf(playerChunkX), prz = regionOf(playerChunkZ);
        List<int[]> near = new ArrayList<>();
        for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) {
            int rx = prx + dx, rz = prz + dz;
            if (!failed.contains(key(rx, rz))) near.add(new int[] {rx, rz, dx * dx + dz * dz});
        }
        near.sort(java.util.Comparator.comparingInt(region -> region[2]));
        synchronized (store) {
            for (int[] region : near.subList(0, Math.min(KEPT, near.size()))) {
                if (!store.containsKey(key(region[0], region[1]))) return region;
            }
        }
        return null;
    }

    /** The held region farthest from the player; callers hold the store lock. */
    private long farthest() {
        int prx = regionOf(playerChunkX), prz = regionOf(playerChunkZ);
        long pick = 0, best = -1;
        for (long k : store.keySet()) {
            long dx = (int) k - prx, dz = (int) (k >> 32) - prz;
            long distance = dx * dx + dz * dz;
            if (distance > best) { best = distance; pick = k; }
        }
        return pick;
    }

    private byte[][] generate(BaselineServer server, int rx, int rz) {
        List<Chunk> chunks = server.generateRegion(rx * REGION, rz * REGION);
        var world = server.getOverworld();
        byte[][] region = new byte[REGION * REGION][];
        for (int slot = 0; slot < region.length; slot++) {
            WorldChunk chunk = (WorldChunk) chunks.get(slot);
            region[slot] = ChunkCodecSupport.get().codec().canonical(serialize(server, world, chunk));
        }
        return region;
    }

    /** The body of the chunk packet after its coordinates, as the server would send this chunk. */
    private static byte[] serialize(BaselineServer server, ServerWorld world, WorldChunk chunk) {
        RegistryByteBuf buffer = new RegistryByteBuf(Unpooled.buffer(), server.getRegistryManager());
        try {
            ChunkDataS2CPacket.CODEC.encode(buffer, new ChunkDataS2CPacket(chunk, world.getLightingProvider(), null, null));
            buffer.skipBytes(8);
            byte[] body = new byte[buffer.readableBytes()];
            buffer.readBytes(body);
            return body;
        } finally { buffer.release(); }
    }

    /** Tells the server which regions are held now, with chunk fingerprints for the new one. */
    private void report(long added, byte[][] region) {
        byte[] hashes = new byte[region.length * ChunkCodecSupport.FINGERPRINT_BYTES];
        for (int slot = 0; slot < region.length; slot++) {
            System.arraycopy(ChunkCodecSupport.fingerprint(region[slot]), 0, hashes,
                slot * ChunkCodecSupport.FINGERPRINT_BYTES, ChunkCodecSupport.FINGERPRINT_BYTES);
        }
        List<Long> held;
        synchronized (store) { held = new ArrayList<>(store.keySet()); }
        long[] regions = held.stream().mapToLong(Long::longValue).toArray();
        MinecraftClient.getInstance().execute(() -> {
            if (!stopped && ClientPlayNetworking.canSend(BaselineReadyPayload.TYPE)) {
                ClientPlayNetworking.send(new BaselineReadyPayload(regions, added, hashes));
            }
        });
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
