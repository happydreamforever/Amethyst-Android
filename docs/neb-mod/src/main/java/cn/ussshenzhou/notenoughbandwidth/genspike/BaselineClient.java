package cn.ussshenzhou.notenoughbandwidth.genspike;

import cn.ussshenzhou.notenoughbandwidth.network.BaselineReadyPayload;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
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
    private static final int KEPT = 12, SPAWN_EXCLUSION = 1;
    private static volatile BaselineClient active;
    private static final AtomicInteger generations = new AtomicInteger();

    private final long seed;
    private final boolean structures;
    private final Map<Long, short[][][]> store = new LinkedHashMap<>(16, 0.75f, true);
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

    /** The baseline block-state ids per section for this chunk, or null when its region is not held. */
    public static int[][] cells(int chunkX, int chunkZ) {
        BaselineClient current = active;
        if (current == null) return null;
        short[][] chunk;
        synchronized (current.store) {
            short[][][] region = current.store.get(key(regionOf(chunkX), regionOf(chunkZ)));
            if (region == null) return null;
            chunk = region[Math.floorMod(chunkZ, REGION) * REGION + Math.floorMod(chunkX, REGION)];
        }
        if (chunk == null) return null;
        int[][] out = new int[chunk.length][];
        for (int s = 0; s < chunk.length; s++) {
            short[] section = chunk[s];
            int[] cells = new int[4096];
            if (section.length == 1) java.util.Arrays.fill(cells, section[0]);
            else for (int i = 0; i < 4096; i++) cells[i] = section[i];
            out[s] = cells;
        }
        return out;
    }

    private void run() {
        BaselineServer server = null;
        try {
            server = BaselineServer.start(seed, structures);
            long deadline = System.nanoTime() + 120_000_000_000L;
            while ((server.getOverworld() == null || !server.isRunning()) && !stopped && System.nanoTime() < deadline) Thread.sleep(100);
            if (stopped || server.getOverworld() == null) return;
            var spawn = server.getOverworld().getSpawnPoint().getPos();
            int spawnRx = regionOf(spawn.getX() >> 4), spawnRz = regionOf(spawn.getZ() >> 4);
            LOGGER.info("[NEB-BASE] hidden world ready (seed {}); spawn region {},{} is not used", seed, spawnRx, spawnRz);
            java.util.Set<Long> failed = new java.util.HashSet<>();
            while (!stopped) {
                int[] next = nextRegion(spawnRx, spawnRz, failed);
                if (next == null) {
                    if (System.nanoTime() - lastIdleLog > 30_000_000_000L) {
                        lastIdleLog = System.nanoTime();
                        LOGGER.info("[NEB-BASE] nothing to generate near region {},{} (spawn region {},{}; {} regions held)", regionOf(playerChunkX), regionOf(playerChunkZ), spawnRx, spawnRz, store.size());
                    }
                    Thread.sleep(500); continue;
                }
                long started = System.nanoTime();
                BaselineServer s = server;
                try {
                    short[][][] region = s.submit(() -> generate(s, next[0], next[1])).join();
                    synchronized (store) {
                        store.put(key(next[0], next[1]), region);
                        while (store.size() > KEPT) { var it = store.keySet().iterator(); it.next(); it.remove(); }
                    }
                    regionsDone++; regionNanos += System.nanoTime() - started;
                    LOGGER.info("[NEB-BASE] region {},{} ready in {} ms (avg {} ms, {} regions)", next[0], next[1],
                        (System.nanoTime() - started) / 1_000_000, regionNanos / regionsDone / 1_000_000, regionsDone);
                    report();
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

    private int[] nextRegion(int spawnRx, int spawnRz, java.util.Set<Long> failed) {
        int prx = regionOf(playerChunkX), prz = regionOf(playerChunkZ);
        int best = Integer.MAX_VALUE; int[] pick = null;
        for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) {
            int rx = prx + dx, rz = prz + dz;
            if (Math.abs(rx - spawnRx) <= SPAWN_EXCLUSION && Math.abs(rz - spawnRz) <= SPAWN_EXCLUSION) continue;
            long k = key(rx, rz);
            if (failed.contains(k)) continue;
            synchronized (store) { if (store.containsKey(k)) continue; }
            int distance = dx * dx + dz * dz;
            if (distance < best) { best = distance; pick = new int[] {rx, rz}; }
        }
        return pick;
    }

    private short[][][] generate(BaselineServer server, int rx, int rz) {
        List<Chunk> chunks = server.generateRegion(rx * REGION, rz * REGION);
        short[][][] region = new short[REGION * REGION][][];
        for (int slot = 0; slot < region.length; slot++) region[slot] = extract(chunks.get(slot));
        return region;
    }

    private static short[][] extract(Chunk chunk) {
        ChunkSection[] sections = chunk.getSectionArray();
        short[][] out = new short[sections.length][];
        for (int s = 0; s < sections.length; s++) {
            short[] cells = new short[4096];
            boolean uniform = true;
            int i = 0;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                cells[i] = (short) Block.STATE_IDS.getRawId(sections[s].getBlockState(x, y, z));
                if (cells[i] != cells[0]) uniform = false;
                i++;
            }
            out[s] = uniform ? new short[] {cells[0]} : cells;
        }
        return out;
    }

    /** Tells the server which regions are held now. */
    private void report() {
        List<Integer> flat = new ArrayList<>();
        synchronized (store) {
            for (long k : store.keySet()) { flat.add((int) k); flat.add((int) (k >> 32)); }
        }
        int[] regions = flat.stream().mapToInt(Integer::intValue).toArray();
        MinecraftClient.getInstance().execute(() -> {
            if (!stopped && ClientPlayNetworking.canSend(BaselineReadyPayload.TYPE)) ClientPlayNetworking.send(new BaselineReadyPayload(regions));
        });
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
