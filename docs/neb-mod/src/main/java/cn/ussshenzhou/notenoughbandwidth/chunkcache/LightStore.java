package cn.ussshenzhou.notenoughbandwidth.chunkcache;

import cn.ussshenzhou.notenoughbandwidth.chunkcodec.LightFrame;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.network.packet.s2c.play.LightData;

/**
 * The light arrays the server last sent for each loaded chunk, kept so that a {@code neb:light_batch} frame
 * only has to carry what changed. This is the server's data, not the client's light engine, which may
 * recompute on its own. Used on the client thread only.
 */
public final class LightStore {
    private static final int ARRAY_BYTES = 2048;
    /** Per chunk position, arrays keyed by {@code kind * 64 + mask bit}. */
    private static final Map<Long, Map<Integer, byte[]>> CHUNKS = new HashMap<>();
    /** The probabilities carried from batch to batch of this connection. */
    private static LightFrame.Receiver receiver = new LightFrame.Receiver();

    private LightStore() {}

    public static void clear() {
        CHUNKS.clear();
        // The server starts its next batch afresh as well.
        receiver = new LightFrame.Receiver();
    }

    public static void forget(long chunk) { CHUNKS.remove(chunk); }

    private static long position(int x, int z) { return ((long) z << 32) | (x & 0xffffffffL); }

    /** A chunk packet replaces what was known about its chunk. */
    public static void chunk(int x, int z, LightData data) {
        CHUNKS.put(position(x, z), new HashMap<>());
        update(x, z, data);
    }

    /** A light update changes some arrays of a chunk that is already known. */
    public static void update(int x, int z, LightData data) {
        Map<Integer, byte[]> known = CHUNKS.get(position(x, z));
        if (known == null) return;
        apply(known, 0, data.getInitedSky(), data.getUninitedSky(), data.getSkyNibbles());
        apply(known, 1, data.getInitedBlock(), data.getUninitedBlock(), data.getBlockNibbles());
    }

    private static void apply(Map<Integer, byte[]> known, int kind, BitSet inited, BitSet empty, List<byte[]> arrays) {
        for (int bit = empty.nextSetBit(0); bit >= 0; bit = empty.nextSetBit(bit + 1)) known.remove(kind * 64 + bit);
        Iterator<byte[]> next = arrays.iterator();
        for (int bit = inited.nextSetBit(0); bit >= 0 && next.hasNext(); bit = inited.nextSetBit(bit + 1)) {
            known.put(kind * 64 + bit, next.next().clone());
        }
    }

    /**
     * The updates a neb:light_batch frame stands for, rebuilt from what is held.
     *
     * @throws IllegalArgumentException when it cannot be followed, see {@link LightFrame.Receiver#read}
     */
    public static List<LightFrame.Entry> read(byte[] frame) { return receiver.read(frame, LightStore::held); }

    /** What is held for one chunk, in the form a batch is decoded against. */
    public static LightFrame.Held held(int x, int z) {
        Map<Integer, byte[]> known = CHUNKS.getOrDefault(position(x, z), Map.of());
        return (kind, bit) -> known.get(kind * 64 + bit);
    }
}
