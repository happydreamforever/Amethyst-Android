package cn.ussshenzhou.notenoughbandwidth.chunkcodec;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import net.minecraft.util.Identifier;

/**
 * Client side of the terrain codec: the shipped prior, this client's block registry and the channel
 * name it advertises. The server only sends coded chunks to a client whose channel name equals its own,
 * which means both ends hold the same prior file, codec version and block-state facts.
 */
public final class ChunkCodecSupport {
    private static final String PRIOR_RESOURCE = "/cn/ussshenzhou/notenoughbandwidth/chunkcodec/prior-1.21.11.bin";
    private static volatile ChunkCodecSupport instance;
    private static volatile boolean failed;

    private final ChunkBodyCodec codec;
    private final Identifier capability;

    private ChunkCodecSupport(ChunkBodyCodec codec, Identifier capability) {
        this.codec = codec; this.capability = capability;
    }

    /** The shared instance, or null when the codec is unavailable (nothing is advertised then). */
    public static ChunkCodecSupport get() {
        ChunkCodecSupport current = instance;
        if (current != null || failed) return current;
        synchronized (ChunkCodecSupport.class) {
            if (instance == null && !failed) {
                try { instance = load(new YarnBlockInfo()); }
                catch (IOException | RuntimeException | LinkageError unavailable) { failed = true; }
            }
            return instance;
        }
    }

    static ChunkCodecSupport load(BlockInfo info) throws IOException {
        byte[] priorBytes;
        try (InputStream in = ChunkCodecSupport.class.getResourceAsStream(PRIOR_RESOURCE)) {
            if (in == null) throw new IOException("Missing chunk prior");
            priorBytes = in.readAllBytes();
        }
        Prior prior = Prior.read(new ByteArrayInputStream(priorBytes));
        return new ChunkCodecSupport(new ChunkBodyCodec(prior, info), Identifier.of("neb", "chunk_codec_v1/" + digest(priorBytes, info)));
    }

    /** Must stay identical to the server's digest: format, prior file bytes, registry fingerprint. */
    static String digest(byte[] priorBytes, BlockInfo info) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update((byte) ChunkBodyCodec.FORMAT);
            sha.update(priorBytes);
            sha.update(ByteBuffer.allocate(8).putLong(info.fingerprint()).array());
            return HexFormat.of().formatHex(Arrays.copyOf(sha.digest(), 8));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    public Identifier capability() { return capability; }

    /** Bump together with the server's value when generation order or region layout changes. */
    static final String BASELINE_GENERATOR = "1.21.11/fresh-8x8-canonical-mixed/v15";

    /** Must equal the server's baselineCapability(): advertised only by clients that generate the identical baseline. */
    public Identifier baselineCapability() {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(capability.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            sha.update((byte) ChunkBodyCodec.BASELINE_FORMAT);
            sha.update(BASELINE_GENERATOR.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return Identifier.of("neb", "baseline_v2/" + HexFormat.of().formatHex(Arrays.copyOf(sha.digest(), 8)));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    public byte[] decode(byte[] encoded, int minY, byte[] baseline) { return codec.decode(encoded, minY, baseline); }

    public static String baselineGenerator() { return BASELINE_GENERATOR; }

    /** Bytes at the front of a fingerprint that are checked chunk by chunk: those over light and block entities. */
    public static final int CHECKED_BY_CHUNK = 2;

    /**
     * One value for the block terrain of a whole region: its chunks' fingerprints without their first
     * {@link #CHECKED_BY_CHUNK} bytes, row by row, each preceded by its length. Blocks and biomes come out the
     * same on both ends; light and block entities differ in some chunks, so those are told one by one
     * ({@link #regionParts}).
     */
    public static long regionDigest(byte[][] fingerprints) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            for (byte[] fingerprint : fingerprints) {
                sha.update((byte) fingerprint.length);
                sha.update(fingerprint, CHECKED_BY_CHUNK, fingerprint.length - CHECKED_BY_CHUNK);
            }
            return ByteBuffer.wrap(sha.digest()).getLong();
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    /** The first {@link #CHECKED_BY_CHUNK} bytes of each fingerprint, row by row. */
    public static byte[] regionParts(byte[][] fingerprints) {
        byte[] parts = new byte[fingerprints.length * CHECKED_BY_CHUNK];
        for (int i = 0; i < fingerprints.length; i++) System.arraycopy(fingerprints[i], 0, parts, i * CHECKED_BY_CHUNK, CHECKED_BY_CHUNK);
        return parts;
    }

    /**
     * Fixed part of a chunk fingerprint: one byte over the light arrays, one over the block entities and light
     * masks, a 24-bit mask of mixed sections and one byte over the other sections.
     */
    public static final int FINGERPRINT_HEAD = 6;
    private static final int FINGERPRINT_SECTIONS = 24, SINGLES = 5;

    /**
     * What both ends compare before relying on a baseline chunk: one byte over the light arrays that hold more
     * than one value, one over the block entities and light masks, a mask of the sections holding more than one
     * block state, one byte over all sections of a single state together (mostly sky, but their biomes can differ
     * too), and one byte over each mixed section.
     */
    public static byte[] fingerprint(byte[] baseline) {
        ChunkBodyCodec.Parsed parsed = ChunkBodyCodec.parse(baseline);
        byte[] out = new byte[FINGERPRINT_HEAD + FINGERPRINT_SECTIONS];
        LightModel.Tail tail = LightModel.parse(baseline, parsed.tailStart, parsed.end);
        int light = START, rest = START, mask = 0, length = FINGERPRINT_HEAD, singles = START;
        if (tail == null) light = rest = hash(START, baseline, parsed.tailStart, parsed.end);
        else {
            rest = hash(START, baseline, tail.beStart, tail.masksEnd);
            int array = 0;
            for (int kind = 0; kind < LightModel.KINDS; kind++) {
                long arrays = kind == 0 ? tail.skyMask : tail.blockMask;
                for (int bit = 0; bit < 64; bit++) {
                    if ((arrays >>> bit & 1) == 0) continue;
                    int at = tail.arrayStart[array++];
                    if (LightModel.uniform(baseline, at)) continue;
                    light = (light ^ (kind * 64 + bit)) * 0x01000193;
                    light = hash(light, baseline, at, at + LightModel.ARRAY_BYTES);
                }
            }
        }
        for (int i = 0; i < parsed.sections.size() && i < FINGERPRINT_SECTIONS; i++) {
            var section = parsed.sections.get(i);
            if (section.block.bits == 0) {
                singles = hash(singles, baseline, section.start, section.end);
                continue;
            }
            mask |= 1 << i;
            out[length++] = (byte) fold(baseline, section.start, section.end);
        }
        out[SINGLES] = (byte) mix(singles);
        out[0] = (byte) mix(light);
        out[1] = (byte) mix(rest);
        out[2] = (byte) (mask >>> 16);
        out[3] = (byte) (mask >>> 8);
        out[4] = (byte) mask;
        return Arrays.copyOf(out, length);
    }

    private static final int START = 0x811c9dc5;

    /** Sixteen bits over a part of a body. */
    private static int fold(byte[] bytes, int from, int to) { return mix(hash(START, bytes, from, to)); }

    private static int hash(int hash, byte[] bytes, int from, int to) {
        for (int i = from; i < to; i++) hash = (hash ^ (bytes[i] & 0xff)) * 0x01000193;
        return hash;
    }

    /**
     * The final mixing matters: without it a single changed block went unnoticed in a one-byte check about
     * one time in 25 instead of one in 256.
     */
    private static int mix(int hash) {
        hash = (hash ^ (hash >>> 16)) * 0x85ebca6b;
        hash = (hash ^ (hash >>> 13)) * 0xc2b2ae35;
        return (hash ^ (hash >>> 16)) & 0xffff;
    }

    /** Rebuilds the chunk body (everything after X/Z); throws when the data is malformed. */
    public byte[] decode(byte[] encoded, int minY) { return codec.decode(encoded, minY); }

    public ChunkBodyCodec codec() { return codec; }
}
