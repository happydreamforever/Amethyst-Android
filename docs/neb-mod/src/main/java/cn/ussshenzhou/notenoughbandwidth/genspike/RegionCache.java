package cn.ussshenzhou.notenoughbandwidth.genspike;

import com.github.luben.zstd.ZstdCompressCtx;
import com.github.luben.zstd.ZstdDecompressCtx;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * Generated regions kept on the device, so that returning to a place, or rejoining, needs no new generation.
 * <p>
 * One file per region, the chunk bodies compressed together (the plugin keeps its own copies the same way), in
 * a folder named after everything the terrain depends on. Beyond the size limit the regions used longest ago
 * are deleted, whichever world they belong to. Used by the generator thread only.
 */
final class RegionCache {
    private static final int MAGIC = 0x4E425247, VERSION = 1, HEADER = 9, LEVEL = 3;
    private static final int CHUNKS = BaselineClient.REGION * BaselineClient.REGION;
    private static final int MAX_RAW = 64 * 1024 * 1024;

    private final Path root, folder;
    private final long limit;
    private long bytes;

    private RegionCache(Path root, Path folder, long limit) {
        this.root = root; this.folder = folder; this.limit = limit;
    }

    /** Names everything a region's content depends on: copies under another name belong to other terrain. */
    static String identity(String generator, long seed, boolean structures, String minecraftVersion, int randomFlags) {
        try {
            String all = generator + "|" + seed + "|" + structures + "|" + minecraftVersion + "|" + randomFlags;
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(all.getBytes(StandardCharsets.UTF_8)), 0, 8);
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    static RegionCache open(Path root, String identity, long limitBytes) throws IOException {
        Path folder = root.resolve(identity);
        Files.createDirectories(folder);
        RegionCache cache = new RegionCache(root, folder, limitBytes);
        for (Path file : cache.files()) {
            if (file.toString().endsWith(".neb")) cache.bytes += Files.size(file);
            else Files.deleteIfExists(file); // an unfinished write
        }
        cache.trim();
        return cache;
    }

    boolean has(long key) { return Files.isRegularFile(file(key)); }

    /** The chunk bodies of a stored region, or null when there is none that can be read. */
    byte[][] load(long key) {
        Path file = file(key);
        try {
            if (!Files.isRegularFile(file)) return null;
            byte[][] bodies = decode(Files.readAllBytes(file));
            Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis()));
            return bodies;
        } catch (IOException | RuntimeException damaged) {
            delete(file);
            return null;
        }
    }

    /** Keeps a region, deleting older ones to stay within the limit. Failing to keep it costs only its regeneration. */
    void save(long key, byte[][] bodies) {
        Path file = file(key), partial = folder.resolve(file.getFileName() + ".tmp");
        try {
            byte[] data = encode(bodies);
            if (data.length > limit) return;
            if (Files.isRegularFile(file)) bytes -= Files.size(file);
            Files.write(partial, data);
            Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
            bytes += data.length;
            trim();
        } catch (IOException | RuntimeException failure) {
            org.slf4j.LoggerFactory.getLogger("NEB-Baseline").warn("[NEB-BASE] could not keep a region: {}", failure.toString());
            delete(partial);
        }
    }

    long bytes() { return bytes; }

    private Path file(long key) { return folder.resolve("r." + (int) key + "." + (int) (key >> 32) + ".neb"); }

    private List<Path> files() throws IOException {
        try (Stream<Path> all = Files.walk(root, 2)) {
            return new ArrayList<>(all.filter(Files::isRegularFile).toList());
        }
    }

    private void trim() throws IOException {
        if (bytes <= limit) return;
        List<Path> files = files();
        files.sort(Comparator.comparingLong(file -> file.toFile().lastModified()));
        // A tenth below the limit, so that this does not happen for every region from now on.
        for (int i = 0; i < files.size() && bytes > limit - limit / 10; i++) delete(files.get(i));
    }

    private void delete(Path file) {
        try {
            long size = Files.isRegularFile(file) && file.toString().endsWith(".neb") ? Files.size(file) : 0;
            if (Files.deleteIfExists(file)) bytes -= size;
        } catch (IOException ignored) { /* tried again later */ }
    }

    static byte[] encode(byte[][] bodies) {
        if (bodies.length != CHUNKS) throw new IllegalArgumentException("a region has " + CHUNKS + " chunks");
        int length = 0;
        for (byte[] body : bodies) length = Math.addExact(length, 4 + body.length);
        if (length > MAX_RAW) throw new IllegalArgumentException("region too large: " + length);
        ByteBuffer raw = ByteBuffer.allocate(length);
        for (byte[] body : bodies) raw.putInt(body.length).put(body);
        try (ZstdCompressCtx compressor = new ZstdCompressCtx()) {
            compressor.setLevel(LEVEL);
            compressor.setChecksum(true);
            byte[] packed = compressor.compress(raw.array());
            return ByteBuffer.allocate(HEADER + packed.length).putInt(MAGIC).put((byte) VERSION).putInt(length).put(packed).array();
        }
    }

    /** Throws on damaged data. */
    static byte[][] decode(byte[] data) {
        ByteBuffer in = ByteBuffer.wrap(data);
        if (data.length <= HEADER || in.getInt() != MAGIC || in.get() != VERSION) throw new IllegalArgumentException("not a terrain copy");
        int length = in.getInt();
        if (length < CHUNKS * 4 || length > MAX_RAW) throw new IllegalArgumentException("terrain copy length " + length);
        byte[] packed = new byte[in.remaining()];
        in.get(packed);
        ByteBuffer raw;
        try (ZstdDecompressCtx decompressor = new ZstdDecompressCtx()) {
            byte[] unpacked = decompressor.decompress(packed, length);
            if (unpacked.length != length) throw new IllegalArgumentException("terrain copy is cut short");
            raw = ByteBuffer.wrap(unpacked);
        }
        byte[][] bodies = new byte[CHUNKS][];
        for (int i = 0; i < CHUNKS; i++) {
            int size = raw.getInt();
            if (size < 1 || size > raw.remaining()) throw new IllegalArgumentException("chunk length " + size);
            bodies[i] = new byte[size];
            raw.get(bodies[i]);
        }
        if (raw.hasRemaining()) throw new IllegalArgumentException("trailing bytes in a terrain copy");
        return bodies;
    }
}
