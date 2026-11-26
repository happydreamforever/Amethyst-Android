package cn.ussshenzhou.notenoughbandwidth.genspike;

import cn.ussshenzhou.notenoughbandwidth.network.BaselineReadyPayload;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import cn.ussshenzhou.notenoughbandwidth.chunkcodec.BaselineReport;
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
 * <p>
 * The server generates only what is asked for here: this client reports which regions it wants and holds,
 * and a short fingerprint of each generated chunk shortly before the server may send that chunk.
 */
public final class BaselineClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-Baseline");
    public static final int REGION = 8;
    /** Only the nearest KEPT regions are generated and held, so a finished region is never evicted and rebuilt in a loop. */
    private static final int KEPT = 16;
    /** How far beyond the view distance, and how far towards the direction of travel, terrain is prepared (chunks). */
    private static final int AHEAD = 4;
    private static volatile BaselineClient active;
    private static final AtomicInteger generations = new AtomicInteger();

    /** Generation pauses while less than this much of the heap is left, so that it never exhausts the game's memory. */
    private static final long MEMORY_RESERVE = 160L << 20;

    private final long seed;
    private final boolean structures;
    private final Map<Long, byte[][]> store = new LinkedHashMap<>();
    /** The fingerprints of the held regions' chunks; guarded by {@link #store}. */
    private final Map<Long, byte[][]> prints = new java.util.HashMap<>();
    /**
     * The held regions and the one being generated, in the order their generation started; guarded by
     * {@link #store}. The server generates in this order: light and blocks along region edges depend on it.
     */
    private final java.util.LinkedHashSet<Long> order = new java.util.LinkedHashSet<>();
    /** Chunks of held regions already reported, and the region lists last sent. Client thread only. */
    private final java.util.Set<Long> reported = new java.util.HashSet<>();
    private java.util.Set<Long> reportedWanted = java.util.Set.of(), reportedHeld = java.util.Set.of();
    private volatile int serverDistance = 8;
    private int random;
    private volatile int playerChunkX, playerChunkZ, viewDistance = 8;
    /** The player is in another dimension: there is nothing to prepare, and positions mean nothing here. */
    private volatile boolean away;
    private long lastMemoryLog;
    private boolean leftLogged;
    /** Chunks by which preparation is shifted towards where the player is heading. */
    private volatile int aheadX, aheadZ;
    private double lastX = Double.NaN, lastZ, speedX, speedZ;
    private volatile boolean stopped;
    private Thread thread;
    private long regionsDone, regionNanos, lastIdleLog;

    private BaselineClient(long seed, boolean structures) { this.seed = seed; this.structures = structures; }

    public static long key(int rx, int rz) { return ((long) rz << 32) | (rx & 0xffffffffL); }
    public static int regionOf(int chunk) { return Math.floorDiv(chunk, REGION); }

    /** Server hello: start generating. A second hello for the same seed only updates the send distance. */
    public static synchronized void onHello(long seed, boolean structures, int sendDistance, int random) {
        BaselineClient current = active;
        if (current != null && current.seed == seed && !current.stopped && random == current.random) {
            current.serverDistance = sendDistance;
            // A new connection state on the server (it knows nothing yet): report everything again.
            current.forgetReports();
            return;
        }
        onDisconnect();
        ServerRandom.use(random); // before the hidden world builds its noise
        BaselineClient created = new BaselineClient(seed, structures);
        created.random = random;
        created.serverDistance = sendDistance;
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
        ServerRandom.use(0);
    }

    /** Called every client tick so the generator follows the player. */
    public static void tick(MinecraftClient client) {
        BaselineClient current = active;
        if (current == null || client.player == null || client.world == null) return;
        current.away = !net.minecraft.world.World.OVERWORLD.equals(client.world.getRegistryKey());
        if (current.away) return;
        current.playerChunkX = client.player.getChunkPos().x;
        current.playerChunkZ = client.player.getChunkPos().z;
        // What the server usually sends, not what it sends right now: it may hold far terrain back for a while.
        current.viewDistance = Math.max(2, Math.min(current.serverDistance, client.options.getViewDistance().getValue() + 1));
        current.follow(client.player.getX(), client.player.getZ());
        current.report();
    }

    private void forgetReports() {
        reported.clear();
        reportedWanted = java.util.Set.of();
        reportedHeld = java.util.Set.of();
    }

    /** Smooths the movement over a few seconds (called once per tick); a teleport starts afresh. */
    private void follow(double x, double z) {
        double dx = x - lastX, dz = z - lastZ;
        if (!(Math.abs(dx) + Math.abs(dz) < 32)) { dx = 0; dz = 0; speedX = 0; speedZ = 0; }
        lastX = x; lastZ = z;
        speedX += (dx - speedX) * 0.02;
        speedZ += (dz - speedZ) * 0.02;
        double speed = Math.hypot(speedX, speedZ);
        // Slower than one block per second counts as standing.
        aheadX = speed < 0.05 ? 0 : (int) Math.round(AHEAD * speedX / speed);
        aheadZ = speed < 0.05 ? 0 : (int) Math.round(AHEAD * speedZ / speed);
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
                Runtime runtime = Runtime.getRuntime();
                if (runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory()) < MEMORY_RESERVE) {
                    if (System.nanoTime() - lastMemoryLog > 60_000_000_000L) {
                        lastMemoryLog = System.nanoTime();
                        LOGGER.info("[NEB-BASE] waiting: little memory is free ({} MB heap limit)", runtime.maxMemory() >> 20);
                    }
                    Thread.sleep(1000); continue;
                }
                if (away) { Thread.sleep(500); continue; }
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
                synchronized (store) {
                    order.remove(key(next[0], next[1]));
                    order.add(key(next[0], next[1]));
                }
                try {
                    byte[][] region = s.submit(() -> generate(s, next[0], next[1])).join();
                    byte[][] fingerprints = new byte[region.length][];
                    for (int i = 0; i < region.length; i++) fingerprints[i] = ChunkCodecSupport.fingerprint(region[i]);
                    synchronized (store) {
                        store.put(key(next[0], next[1]), region);
                        prints.put(key(next[0], next[1]), fingerprints);
                        while (store.size() > KEPT) {
                            long evicted = farthest();
                            store.remove(evicted);
                            prints.remove(evicted);
                            order.remove(evicted);
                        }
                    }
                    regionsDone++; regionNanos += System.nanoTime() - started;
                    LOGGER.info("[NEB-BASE] region {},{} ready in {} ms (avg {} ms, {} regions)", next[0], next[1],
                        (System.nanoTime() - started) / 1_000_000, regionNanos / regionsDone / 1_000_000, regionsDone);
                } catch (RuntimeException failure) {
                    failed.add(key(next[0], next[1]));
                    synchronized (store) { order.remove(key(next[0], next[1])); }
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

    /**
     * The regions to hold, most urgent first: those that reach within the view distance plus {@link #AHEAD}
     * chunks of a point a little ahead of the player, nearest to that point first. Regions farther out would
     * mostly never be asked for, and each one costs both ends generation work.
     */
    private List<int[]> wanted() {
        int px = playerChunkX + aheadX, pz = playerChunkZ + aheadZ, reach = viewDistance + AHEAD;
        List<int[]> near = new ArrayList<>();
        for (int rz = regionOf(pz - reach); rz <= regionOf(pz + reach); rz++) {
            for (int rx = regionOf(px - reach); rx <= regionOf(px + reach); rx++) {
                // Distance in chunks from that point to the region's centre.
                int dx = rx * REGION + REGION / 2 - px, dz = rz * REGION + REGION / 2 - pz;
                near.add(new int[] {rx, rz, dx * dx + dz * dz});
            }
        }
        near.sort(java.util.Comparator.comparingInt(region -> region[2]));
        return near.size() > KEPT ? near.subList(0, KEPT) : near;
    }

    /** The first wanted region that is not held, or null. */
    private int[] nextRegion(java.util.Set<Long> failed) {
        List<int[]> near = wanted();
        synchronized (store) {
            for (int[] region : near) {
                long key = key(region[0], region[1]);
                if (!store.containsKey(key) && !failed.contains(key)) return region;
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
        drop(server); // what loading the world left behind
        List<Chunk> chunks = server.generateRegion(rx * REGION, rz * REGION);
        var world = server.getOverworld();
        byte[][] region = new byte[REGION * REGION][];
        for (int slot = 0; slot < region.length; slot++) {
            WorldChunk chunk = (WorldChunk) chunks.get(slot);
            region[slot] = ChunkCodecSupport.get().codec().canonical(serialize(server, world, chunk));
        }
        drop(server); // and nothing is held in memory until the next region
        return region;
    }

    private void drop(BaselineServer server) {
        int left = server.dropChunks();
        if (left > 0 && !leftLogged) {
            leftLogged = true;
            LOGGER.warn("[NEB-BASE] {} chunks of the hidden world stay loaded; terrain near them may be predicted less well", left);
        }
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

    /**
     * Tells the server what changed: the regions to generate (in order) and those held, and fingerprints of the held chunks that
     * came within reach, one chunk beyond the view distance, which is as far as the server sends. Client
     * thread, every tick; the packet goes out ahead of the movement that brings those chunks into view.
     */
    private void report() {
        if (!ClientPlayNetworking.canSend(BaselineReadyPayload.TYPE)) return;
        java.util.Set<Long> wantedNow, heldNow;
        List<BaselineReport.Chunk> fresh = new ArrayList<>();
        synchronized (store) {
            heldNow = new java.util.LinkedHashSet<>(store.keySet());
            wantedNow = new java.util.LinkedHashSet<>(order);
            // The server forgets a region's fingerprints when it leaves the held list.
            reported.removeIf(chunk -> !heldNow.contains(key(regionOf((int) (long) chunk), regionOf((int) (chunk >> 32)))));
            int reach = viewDistance + 1, px = playerChunkX, pz = playerChunkZ;
            for (int x = px - reach; x <= px + reach; x++) {
                for (int z = pz - reach; z <= pz + reach && fresh.size() < BaselineReport.MAX_CHUNKS; z++) {
                    byte[][] region = prints.get(key(regionOf(x), regionOf(z)));
                    if (region != null && reported.add(((long) z << 32) | (x & 0xffffffffL))) {
                        fresh.add(new BaselineReport.Chunk(x, z, region[Math.floorMod(z, REGION) * REGION + Math.floorMod(x, REGION)]));
                    }
                }
            }
        }
        // Before the hidden world has started: the region it will begin with, so that the server can begin too.
        if (wantedNow.isEmpty()) {
            int[] first = wanted().get(0);
            wantedNow = java.util.Set.of(key(first[0], first[1]));
        }
        boolean lists = !wantedNow.equals(reportedWanted) || !heldNow.equals(reportedHeld);
        if (!lists && fresh.isEmpty()) return;
        long[] wantedList = null, heldList = null;
        if (lists) {
            wantedList = wantedNow.stream().mapToLong(Long::longValue).toArray();
            heldList = heldNow.stream().mapToLong(Long::longValue).toArray();
            reportedWanted = wantedNow;
            reportedHeld = heldNow;
        }
        ClientPlayNetworking.send(new BaselineReadyPayload(new BaselineReport(wantedList, heldList, fresh).write()));
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
