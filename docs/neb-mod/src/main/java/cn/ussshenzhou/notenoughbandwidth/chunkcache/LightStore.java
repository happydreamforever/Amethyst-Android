package cn.ussshenzhou.notenoughbandwidth.chunkcache;

import io.netty.buffer.Unpooled;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.LightData;

/**
 * The light arrays the server last sent for each loaded chunk, kept so that a {@code neb:light} frame can
 * leave out the ones that did not change. This is the server's data, not the client's light engine, which
 * may recompute on its own. Used on the client thread only.
 */
public final class LightStore {
    private static final int ARRAY_BYTES = 2048;
    /** Per chunk position, arrays keyed by {@code kind * 64 + mask bit}. */
    private static final Map<Long, Map<Integer, byte[]>> CHUNKS = new HashMap<>();

    private LightStore() {}

    public static void clear() { CHUNKS.clear(); }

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
     * The complete masks and arrays of a shortened update. An array this client does not hold (its chunk is
     * being sent again) is dropped from its mask, which leaves that light untouched.
     */
    public static byte[] restore(int x, int z, byte[] data) {
        Map<Integer, byte[]> known = CHUNKS.getOrDefault(position(x, z), Map.of());
        PacketByteBuf in = new PacketByteBuf(Unpooled.wrappedBuffer(data));
        PacketByteBuf out = new PacketByteBuf(Unpooled.buffer(data.length + 8 * ARRAY_BYTES));
        BitSet[] masks = new BitSet[4];
        for (int m = 0; m < 4; m++) masks[m] = in.readBitSet();
        byte[][][] arrays = new byte[2][64][];
        for (int kind = 0; kind < 2; kind++) {
            int count = in.readVarInt();
            if (count != masks[kind].cardinality() || masks[kind].length() > 64) throw new IllegalArgumentException("light arrays");
            for (int bit = masks[kind].nextSetBit(0); bit >= 0; bit = masks[kind].nextSetBit(bit + 1)) {
                int length = in.readVarInt();
                if (length == ARRAY_BYTES) {
                    arrays[kind][bit] = new byte[ARRAY_BYTES];
                    in.readBytes(arrays[kind][bit]);
                } else if (length == 0) arrays[kind][bit] = known.get(kind * 64 + bit);
                else throw new IllegalArgumentException("light array length");
            }
        }
        if (in.isReadable()) throw new IllegalArgumentException("trailing light data");
        for (int kind = 0; kind < 2; kind++) {
            for (int bit = 0; bit < 64; bit++) if (masks[kind].get(bit) && arrays[kind][bit] == null) masks[kind].clear(bit);
        }
        for (BitSet mask : masks) out.writeBitSet(mask);
        for (int kind = 0; kind < 2; kind++) {
            out.writeVarInt(masks[kind].cardinality());
            for (int bit = masks[kind].nextSetBit(0); bit >= 0; bit = masks[kind].nextSetBit(bit + 1)) out.writeByteArray(arrays[kind][bit]);
        }
        byte[] full = new byte[out.readableBytes()];
        out.readBytes(full);
        return full;
    }
}
