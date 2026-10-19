package net.solecraft.chunkcache;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.ChunkPos;
import io.netty.buffer.Unpooled;

/**
 * Disk layout: {@code chunk-cache/<server>/<dim>/<x>_<z>_<hash16hex>.chunk}
 * where the file holds exactly the serialized packet body the server hashed.
 * The in-memory index maps server+dim -> (packed chunk pos -> hash) and is
 * rebuilt at startup by parsing file names, so a truncated/corrupt file can
 * never poison an announce - it fails hash verification at replay time and the
 * chunk is re-requested in full.
 *
 * All writes happen on a single daemon IO thread, bounded by a queue cap so a
 * burst of chunk packets can never grow memory without limit. Inner maps are
 * replaced copy-on-write because they are read from the netty thread while the
 * IO thread mutates them.
 */
public final class ChunkCacheStore {
    /** Same constants as the server's SolecraftChunkCache. */
    private static final long FNV_OFFSET = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;

    private static final Pattern FILE_NAME = Pattern.compile("(-?\\d+)_(-?\\d+)_([0-9a-f]{16})\\.chunk");
    private static final int MAX_CACHED_FILES = 4000;
    private static final int MAX_WRITE_QUEUE = 256;
    /** Serverbound custom payload limit is 32767 bytes; keep batches far below. */
    private static final int ANNOUNCE_BATCH = 1000;

    private final Path root;
    /** canonical "serverDir/dimDir" -> pos -> hash; copy-on-write values. */
    private final Map<String, Long2LongMap> index = new ConcurrentHashMap<>();
    private final AtomicInteger queued = new AtomicInteger();
    private boolean warnedDrop;
    private boolean warnedIo;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "solecraft-chunk-cache-io");
        thread.setDaemon(true);
        return thread;
    });

    public static ChunkCacheStore disabled() {
        return new ChunkCacheStore();
    }

    private ChunkCacheStore() {
        this.root = null;
    }

    public ChunkCacheStore(Path gameDir) {
        this.root = gameDir.resolve("chunk-cache");
        scan();
    }

    public Path root() {
        return this.root;
    }

    public int totalEntries() {
        int total = 0;
        for (Long2LongMap map : this.index.values()) {
            total += map.size();
        }
        return total;
    }

    public boolean isActive() {
        return this.root != null;
    }

    /** FNV-1a 64 over the packet body - matches the server-side hash. */
    public static long fnv(byte[] bytes) {
        long hash = FNV_OFFSET;
        for (byte b : bytes) {
            hash ^= (b & 0xFFL);
            hash *= FNV_PRIME;
        }
        return hash;
    }

    // ---- announce -----------------------------------------------------------

    /**
     * Wire payloads for the chunks we hold for one dimension, one byte[] per
     * packet: UTF dimension, VarInt count, then (int x, int z, long hash).
     * Empty when nothing is cached (vanilla-equivalent behavior).
     */
    public List<byte[]> announcePayloads(String serverKey, String dimension) {
        Long2LongMap entries = this.index.get(canonicalKey(serverKey, dimension));
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        List<byte[]> payloads = new ArrayList<>();
        List<long[]> buffer = new ArrayList<>(ANNOUNCE_BATCH);
        for (Long2LongMap.Entry entry : entries.long2LongEntrySet()) {
            buffer.add(new long[]{entry.getLongKey(), entry.getLongValue()});
            if (buffer.size() == ANNOUNCE_BATCH) {
                payloads.add(announcePayload(dimension, buffer));
                buffer.clear();
            }
        }
        if (!buffer.isEmpty()) {
            payloads.add(announcePayload(dimension, buffer));
        }
        return payloads;
    }

    private static byte[] announcePayload(String dimension, List<long[]> entries) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeUtf(dimension, 256);
        buf.writeVarInt(entries.size());
        for (long[] entry : entries) {
            buf.writeInt(ChunkPos.getX(entry[0]));
            buf.writeInt(ChunkPos.getZ(entry[0]));
            buf.writeLong(entry[1]);
        }
        byte[] data = new byte[buf.readableBytes()];
        buf.readBytes(data);
        buf.release();
        return data;
    }

    // ---- read / write -------------------------------------------------------

    /** Verified cache body for a chunk, or null when absent/corrupt (caller requests a miss). */
    public byte[] read(String serverKey, String dimension, int x, int z) {
        if (this.root == null) {
            return null;
        }
        String key = canonicalKey(serverKey, dimension);
        Long2LongMap entries = this.index.get(key);
        if (entries == null) {
            return null;
        }
        long pos = ChunkPos.asLong(x, z);
        if (!entries.containsKey(pos)) {
            return null;
        }
        long hash = entries.get(pos);
        Path file = file(key, x, z, hash);
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            return null;
        }
        if (fnv(bytes) != hash) {
            drop(key, pos);
            return null;
        }
        // keep LRU order fresh without blocking the netty thread
        this.io.execute(() -> file.toFile().setLastModified(System.currentTimeMillis()));
        return bytes;
    }

    public void write(String serverKey, String dimension, int x, int z, long hash, byte[] bytes) {
        if (this.root == null) {
            return;
        }
        if (this.queued.incrementAndGet() > MAX_WRITE_QUEUE) {
            this.queued.decrementAndGet();
            if (!this.warnedDrop) {
                this.warnedDrop = true;
                System.err.println("[solecraft-chunk-cache] write queue full; dropping cache writes");
            }
            return; // disk is behind; skipping a cache write only costs a future full send
        }
        String key = canonicalKey(serverKey, dimension);
        long pos = ChunkPos.asLong(x, z);
        this.io.execute(() -> {
            try {
                Path file = file(key, x, z, hash);
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.write(tmp, bytes);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                // remove a stale copy of this chunk cached from different content
                Long2LongMap entries = this.index.get(key);
                if (entries != null && entries.containsKey(pos) && entries.get(pos) != hash) {
                    Path stale = file(key, x, z, entries.get(pos));
                    Files.deleteIfExists(stale);
                }
                this.index.compute(key, (k, existing) -> {
                    Long2LongMap updated = existing == null ? new Long2LongOpenHashMap() : new Long2LongOpenHashMap(existing);
                    updated.put(pos, hash);
                    return updated;
                });
            } catch (Exception e) {
                // cache write failed (FUSE storage rejects ATOMIC_MOVE, I/O error, ...) -
                // the chunk was received fine, next login just re-downloads it
                if (!this.warnedIo) {
                    this.warnedIo = true;
                    System.err.println("[solecraft-chunk-cache] cache write failed:");
                    e.printStackTrace();
                }
            } finally {
                this.queued.decrementAndGet();
            }
        });
    }

    private void drop(String key, long pos) {
        Long2LongMap entries = this.index.get(key);
        if (entries == null || !entries.containsKey(pos)) {
            return;
        }
        long hash = entries.get(pos);
        this.index.compute(key, (k, existing) -> {
            if (existing == null) {
                return null;
            }
            Long2LongMap updated = new Long2LongOpenHashMap(existing);
            updated.remove(pos);
            return updated;
        });
        this.io.execute(() -> {
            try {
                Files.deleteIfExists(file(key, ChunkPos.getX(pos), ChunkPos.getZ(pos), hash));
            } catch (IOException ignored) {
            }
        });
    }

    // ---- layout helpers -----------------------------------------------------

    private static String canonicalKey(String serverKey, String dimension) {
        return sanitize(serverKey) + "/" + sanitize(dimension);
    }

    private static String sanitize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.\\-]", "_");
    }

    private Path file(String canonicalKey, int x, int z, long hash) {
        int slash = canonicalKey.indexOf('/');
        return this.root.resolve(canonicalKey.substring(0, slash))
            .resolve(canonicalKey.substring(slash + 1))
            .resolve(x + "_" + z + "_" + String.format(Locale.ROOT, "%016x", hash) + ".chunk");
    }

    // ---- startup scan + LRU -------------------------------------------------

    private void scan() {
        record FileRecord(Path path, String key, long pos, long hash, long mtime) {}
        List<FileRecord> records = new ArrayList<>();
        if (Files.isDirectory(this.root)) {
            try (Stream<Path> servers = Files.list(this.root)) {
                for (Path serverDir : (Iterable<Path>) servers::iterator) {
                    try (Stream<Path> dims = Files.list(serverDir)) {
                        for (Path dimDir : (Iterable<Path>) dims::iterator) {
                            String key = serverDir.getFileName() + "/" + dimDir.getFileName();
                            try (Stream<Path> files = Files.list(dimDir)) {
                                for (Path file : (Iterable<Path>) files::iterator) {
                                    Matcher m = FILE_NAME.matcher(file.getFileName().toString());
                                    if (!m.matches()) {
                                        continue;
                                    }
                                    records.add(new FileRecord(file, key,
                                        ChunkPos.asLong(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))),
                                        Long.parseUnsignedLong(m.group(3), 16),
                                        mtimeOf(file)));
                                }
                            }
                        }
                    }
                }
            } catch (IOException e) {
                System.err.println("[solecraft-chunk-cache] cache scan failed: " + e);
                return;
            }
        }
        // newest file wins per (key, pos)
        Map<String, Map<Long, Long>> best = new java.util.HashMap<>();
        Map<String, FileRecord> bestFile = new java.util.HashMap<>();
        for (FileRecord record : records) {
            String id = record.key() + "@" + record.pos();
            FileRecord winner = bestFile.get(id);
            if (winner == null || record.mtime() > winner.mtime()) {
                bestFile.put(id, record);
                if (winner != null) {
                    Path stale = winner.path();
                    this.io.execute(() -> {
                        try {
                            Files.deleteIfExists(stale);
                        } catch (IOException ignored) {
                        }
                    });
                }
            }
        }
        for (FileRecord record : bestFile.values()) {
            best.computeIfAbsent(record.key(), k -> new java.util.HashMap<>()).put(record.pos(), record.hash());
        }
        for (Map.Entry<String, Map<Long, Long>> entry : best.entrySet()) {
            Long2LongOpenHashMap map = new Long2LongOpenHashMap(entry.getValue().size());
            entry.getValue().forEach(map::put);
            this.index.put(entry.getKey(), map);
        }
        // LRU trim by mtime
        if (bestFile.size() > MAX_CACHED_FILES) {
            List<FileRecord> byAge = new ArrayList<>(bestFile.values());
            byAge.sort(Comparator.comparingLong(FileRecord::mtime));
            int toDelete = bestFile.size() - MAX_CACHED_FILES;
            for (FileRecord record : byAge) {
                if (toDelete-- <= 0) {
                    break;
                }
                this.index.compute(record.key(), (k, existing) -> {
                    if (existing == null) {
                        return null;
                    }
                    Long2LongMap updated = new Long2LongOpenHashMap(existing);
                    updated.remove(record.pos());
                    return updated;
                });
                Path dead = record.path();
                this.io.execute(() -> {
                    try {
                        Files.deleteIfExists(dead);
                    } catch (IOException ignored) {
                    }
                });
            }
        }
    }

    private static long mtimeOf(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }
}
