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
    static final String BASELINE_GENERATOR = "1.21.11/staged-8x8-canonical-mixed/v8";

    /** Must equal the server's baselineCapability(): advertised only by clients that generate the identical baseline. */
    public Identifier baselineCapability() {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(capability.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            sha.update((byte) ChunkBodyCodec.BASELINE_FORMAT);
            sha.update(BASELINE_GENERATOR.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return Identifier.of("neb", "baseline_v1/" + HexFormat.of().formatHex(Arrays.copyOf(sha.digest(), 8)));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    public byte[] decode(byte[] encoded, int minY, byte[] baseline) { return codec.decode(encoded, minY, baseline); }

    /** Fixed part of a chunk fingerprint: two bytes over the light and a 24-bit mask of mixed sections. */
    public static final int FINGERPRINT_HEAD = 5;
    private static final int FINGERPRINT_SECTIONS = 24;

    /**
     * What both ends compare before relying on a baseline chunk: two bytes over everything after the
     * sections (mostly light), a mask of the sections holding more than one block state, and one byte over
     * each of those. Sections of a single state, mostly sky, are assumed equal when both ends see them so;
     * the content hash of the rebuilt chunk still covers them.
     */
    public static byte[] fingerprint(byte[] baseline) {
        ChunkBodyCodec.Parsed parsed = ChunkBodyCodec.parse(baseline);
        byte[] out = new byte[FINGERPRINT_HEAD + FINGERPRINT_SECTIONS];
        int tail = fold(baseline, parsed.tailStart, parsed.end), mask = 0, length = FINGERPRINT_HEAD;
        for (int i = 0; i < parsed.sections.size() && i < FINGERPRINT_SECTIONS; i++) {
            var section = parsed.sections.get(i);
            if (section.block.bits == 0) continue;
            mask |= 1 << i;
            int hash = fold(baseline, section.start, section.end);
            out[length++] = (byte) (hash ^ (hash >>> 8));
        }
        out[0] = (byte) (tail >>> 8);
        out[1] = (byte) tail;
        out[2] = (byte) (mask >>> 16);
        out[3] = (byte) (mask >>> 8);
        out[4] = (byte) mask;
        return Arrays.copyOf(out, length);
    }

    private static int fold(byte[] bytes, int from, int to) {
        int hash = 0x811c9dc5;
        for (int i = from; i < to; i++) hash = (hash ^ (bytes[i] & 0xff)) * 0x01000193;
        return (hash ^ (hash >>> 16)) & 0xffff;
    }

    /** Rebuilds the chunk body (everything after X/Z); throws when the data is malformed. */
    public byte[] decode(byte[] encoded, int minY) { return codec.decode(encoded, minY); }

    public ChunkBodyCodec codec() { return codec; }
}
