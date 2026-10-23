package net.solecraft.chunkcache;

import net.solecraft.chunkcache.protocol.CacheProtocol;
import net.solecraft.chunkcache.protocol.CacheProtocol.Entry;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.*;
import java.util.stream.Stream;
import java.util.zip.*;

/** Persistent, compressed packet snapshots. Only completed files are advertised. */
public final class ChunkCacheStore implements AutoCloseable {
    private static final int MAGIC = 0x53434332;
    private static final int FILE_HEADER = 40;
    private static final long MAX_QUEUED_BYTES = 16L * 1024 * 1024;
    private static final Pattern FILE_NAME = Pattern.compile("(-?\\d+)_(-?\\d+)\\.scc");
    private record Key(String namespace, long position) {}
    private record Record(Path path, Entry entry, long size) {}
    private final Path root;
    private final long maxBytes;
    private final int maxEntries;
    private final LinkedHashMap<Key, Record> files = new LinkedHashMap<>(256, .75f, true);
    private long diskBytes;
    private final AtomicLong queuedBytes = new AtomicLong();
    private final ThreadPoolExecutor io = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(128), runnable -> {
            Thread thread = new Thread(runnable, "solecraft-chunk-cache-io");
            thread.setDaemon(true); return thread;
        }, new ThreadPoolExecutor.AbortPolicy());
    private boolean warnedIo;

    public static ChunkCacheStore disabled() { return new ChunkCacheStore(null, 0, 0); }
    private ChunkCacheStore(Path root, long maxBytes, int maxEntries) {
        this.root = root; this.maxBytes = maxBytes; this.maxEntries = maxEntries;
    }
    public ChunkCacheStore(Path gameDir) throws IOException {
        Properties settings = new Properties();
        Path config = gameDir.resolve("config/solecraft-chunk-cache.properties");
        if (Files.exists(config)) {
            try (InputStream input = Files.newInputStream(config)) { settings.load(input); }
        } else {
            settings.setProperty("enabled", "true");
            settings.setProperty("max-disk-mib", "256");
            settings.setProperty("max-entries", "16384");
            Files.createDirectories(config.getParent());
            try (OutputStream output = Files.newOutputStream(config)) {
                settings.store(output, "Persistent terrain cache. Clearing chunk-cache/v2 is always safe.");
            }
        }
        this.root = Boolean.parseBoolean(settings.getProperty("enabled", "true")) ? gameDir.resolve("chunk-cache/v2") : null;
        this.maxBytes = bounded(settings, "max-disk-mib", 256, 1, 4096) * 1024L * 1024;
        this.maxEntries = (int) bounded(settings, "max-entries", 16384, 1, 65536);
        if (isActive()) { Files.createDirectories(root); scan(); }
    }
    /** Test/embedded constructor with explicit limits. */
    public static ChunkCacheStore open(Path gameDir, long maxBytes, int maxEntries) throws IOException {
        if (maxBytes < 1 || maxEntries < 1) throw new IllegalArgumentException("Invalid cache quota");
        ChunkCacheStore store = new ChunkCacheStore(gameDir.resolve("chunk-cache/v2"), maxBytes, maxEntries);
        Files.createDirectories(store.root); store.scan(); return store;
    }
    private static long bounded(Properties properties, String key, long fallback, long min, long max) {
        try { return Math.max(min, Math.min(max, Long.parseLong(properties.getProperty(key, "")))); }
        catch (NumberFormatException e) { return fallback; }
    }
    public Path root() { return root; }
    public boolean isActive() { return root != null; }
    public synchronized int totalEntries() { return files.size(); }
    public synchronized long diskBytes() { return diskBytes; }
    private static String namespace(String value) { return CacheProtocol.hash(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    private Key key(String namespace, Entry entry) { return new Key(namespace(namespace), entry.position()); }

    /** Recent nearby snapshots only: do not upload an inventory of the whole map at login. */
    public synchronized List<Entry> inventory(String namespace, int x, int z, int radius) {
        String directory = namespace(namespace);
        List<Entry> result = new ArrayList<>();
        for (Map.Entry<Key, Record> item : files.entrySet()) {
            Entry entry = item.getValue().entry();
            if (item.getKey().namespace().equals(directory)
                && Math.abs((long) entry.x() - x) <= radius && Math.abs((long) entry.z() - z) <= radius) result.add(entry);
        }
        result.sort(Comparator.comparingLong(entry -> Math.abs((long) entry.x() - x) + Math.abs((long) entry.z() - z)));
        return List.copyOf(result.subList(0, Math.min(result.size(), CacheProtocol.MAX_ENTRIES)));
    }
    public synchronized byte[] read(String namespace, Entry expected) {
        if (!isActive()) return null;
        Key key = key(namespace, expected); Record record = files.get(key);
        if (record == null || !record.entry().hash().equals(expected.hash())) return null;
        try {
            if (Files.size(record.path()) != record.size()) throw new IOException("Cache file changed");
            try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(record.path())))) {
                int size = readHeader(input, expected.hash());
                try (InflaterInputStream inflated = new InflaterInputStream(input)) {
                    byte[] bytes = inflated.readNBytes(size + 1);
                    if (bytes.length != size || !CacheProtocol.hash(bytes).equals(expected.hash())) throw new IOException("Corrupt cache body");
                    Files.setLastModifiedTime(record.path(), FileTime.fromMillis(System.currentTimeMillis()));
                    return bytes;
                }
            }
        } catch (IOException | RuntimeException e) {
            remove(key); return null;
        }
    }
    /** ACK must be sent only when this future completes true (after durable file replacement). */
    public CompletableFuture<Boolean> write(String namespace, Entry entry, byte[] body) {
        if (!isActive() || body.length == 0 || body.length > CacheProtocol.MAX_BODY
            || !CacheProtocol.hash(body).equals(entry.hash())) return CompletableFuture.completedFuture(false);
        long pending = queuedBytes.addAndGet(body.length);
        if (pending > MAX_QUEUED_BYTES) {
            queuedBytes.addAndGet(-body.length); return CompletableFuture.completedFuture(false);
        }
        byte[] snapshot = body.clone();
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        try {
            io.execute(() -> {
                try { result.complete(save(namespace, entry, snapshot)); }
                catch (IOException | RuntimeException e) {
                    if (!warnedIo) { warnedIo = true; System.err.println("[solecraft-chunk-cache] disk write skipped: " + e); }
                    result.complete(false);
                } finally { queuedBytes.addAndGet(-snapshot.length); }
            });
        } catch (RejectedExecutionException e) { queuedBytes.addAndGet(-body.length); result.complete(false); }
        return result;
    }
    private synchronized boolean save(String namespace, Entry entry, byte[] body) throws IOException {
        Key key = key(namespace, entry);
        Path directory = root.resolve(key.namespace()); Files.createDirectories(directory);
        Path file = directory.resolve(entry.x() + "_" + entry.z() + ".scc");
        Path temporary = Files.createTempFile(directory, "chunk-", ".tmp");
        try {
            try (FileOutputStream fileOut = new FileOutputStream(temporary.toFile());
                 DataOutputStream header = new DataOutputStream(fileOut)) {
                header.writeInt(MAGIC); header.writeInt(body.length); header.write(HexFormat.of().parseHex(entry.hash()));
                Deflater deflater = new Deflater(Deflater.BEST_SPEED);
                try {
                    DeflaterOutputStream compressed = new DeflaterOutputStream(header, deflater);
                    compressed.write(body); compressed.finish(); compressed.flush(); fileOut.getFD().sync();
                } finally { deflater.end(); }
            }
            try { Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (IOException | UnsupportedOperationException atomicUnavailable) {
                // Android shared storage/FUSE may not support ATOMIC_MOVE. The old file remains until rename.
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            Record previous = files.put(key, new Record(file, entry, Files.size(file)));
            if (previous != null) diskBytes -= previous.size();
            diskBytes += Files.size(file); evict();
            return files.containsKey(key);
        } finally { Files.deleteIfExists(temporary); }
    }
    public synchronized void invalidate(String namespace, Entry entry) {
        Key key = key(namespace, entry); Record existing = files.get(key);
        if (existing != null && existing.entry().hash().equals(entry.hash())) remove(key);
    }
    private void remove(Key key) {
        Record record = files.remove(key);
        if (record != null) {
            diskBytes -= record.size();
            try { Files.deleteIfExists(record.path()); }
            catch (IOException e) { System.err.println("[solecraft-chunk-cache] could not delete " + record.path() + ": " + e); }
        }
    }
    private void evict() { while (files.size() > maxEntries || diskBytes > maxBytes) remove(files.keySet().iterator().next()); }
    private static int readHeader(DataInputStream input, String expectedHash) throws IOException {
        if (input.readInt() != MAGIC) throw new IOException("Unknown cache format");
        int size = input.readInt(); byte[] hash = input.readNBytes(CacheProtocol.DIGEST_BYTES);
        if (size <= 0 || size > CacheProtocol.MAX_BODY || hash.length != CacheProtocol.DIGEST_BYTES
            || (expectedHash != null && !HexFormat.of().formatHex(hash).equals(expectedHash))) throw new IOException("Invalid cache header");
        return size;
    }
    private synchronized void scan() throws IOException {
        List<Path> found = new ArrayList<>();
        try (Stream<Path> directories = Files.list(root)) {
            for (Path directory : directories.toList()) {
                if (!directory.getFileName().toString().matches("[0-9a-f]{64}") || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) continue;
                try (Stream<Path> children = Files.list(directory)) {
                    for (Path path : children.toList()) {
                        if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                            if (path.toString().endsWith(".tmp")) Files.deleteIfExists(path);
                            else if (FILE_NAME.matcher(path.getFileName().toString()).matches()) found.add(path);
                        }
                    }
                }
            }
        }
        found.sort(Comparator.comparingLong(path -> path.toFile().lastModified()));
        for (Path path : found) {
            Matcher match = FILE_NAME.matcher(path.getFileName().toString()); match.matches();
            try (DataInputStream input = new DataInputStream(Files.newInputStream(path))) {
                long size = Files.size(path);
                if (size < FILE_HEADER || size > CacheProtocol.MAX_BODY + 4096) throw new IOException("Invalid cache file size");
                if (input.readInt() != MAGIC) throw new IOException("Old cache format");
                int length = input.readInt(); byte[] hash = input.readNBytes(CacheProtocol.DIGEST_BYTES);
                if (length <= 0 || length > CacheProtocol.MAX_BODY || hash.length != 32) throw new IOException("Invalid cache header");
                Entry entry = new Entry(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)), HexFormat.of().formatHex(hash));
                files.put(new Key(path.getParent().getFileName().toString(), entry.position()), new Record(path, entry, size));
                diskBytes += size;
            } catch (IOException | RuntimeException invalid) { Files.deleteIfExists(path); }
            evict();
        }
    }
    @Override public void close() {
        io.shutdown();
        try { if (!io.awaitTermination(10, TimeUnit.SECONDS)) io.shutdownNow(); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); io.shutdownNow(); }
    }
}
