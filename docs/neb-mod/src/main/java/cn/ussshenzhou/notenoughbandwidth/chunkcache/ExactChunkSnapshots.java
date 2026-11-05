package cn.ussshenzhou.notenoughbandwidth.chunkcache;

import io.netty.buffer.ByteBuf;
import java.util.WeakHashMap;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;

/** Carries received bytes to the vanilla chunk handler without reordering heightmap maps. */
public final class ExactChunkSnapshots {
    private static final int MAX_PENDING_BYTES = 16 * 1024 * 1024;
    private static final WeakHashMap<ChunkDataS2CPacket, byte[]> PENDING = new WeakHashMap<>();

    private ExactChunkSnapshots() {}

    /** Ordinary decoder input also includes the variable-width vanilla packet ID. */
    public static void captureOrdinary(ChunkDataS2CPacket packet, ByteBuf bytes, int start, int end) {
        int body = start;
        for (int i = 0; i < 5 && body < end; i++) {
            if ((bytes.getByte(body++) & 0x80) == 0) {
                capture(packet, bytes, body, end - body);
                return;
            }
        }
    }

    /** start/length describe the complete encoded packet body, including its eight x/z bytes. */
    public static void capture(ChunkDataS2CPacket packet, ByteBuf bytes, int start, int length) {
        // Netty can decode the first chunks before the main thread has handled
        // the offer/index sync and opened LevelDB. Keep those bytes bounded here;
        // the vanilla handler decides whether the negotiated cache may save them.
        if (length <= 8 || length - 8 > CacheDigest.MAX_BODY) return;
        synchronized (PENDING) {
            int pendingBytes = PENDING.values().stream().mapToInt(value -> value.length).sum();
            if (PENDING.size() >= 64 || pendingBytes + length - 8 > MAX_PENDING_BYTES) return;
            byte[] exact = new byte[length - 8];
            bytes.getBytes(start + 8, exact);
            PENDING.put(packet, exact);
        }
    }

    public static byte[] take(ChunkDataS2CPacket packet) {
        synchronized (PENDING) { return PENDING.remove(packet); }
    }

    public static void clear() { synchronized (PENDING) { PENDING.clear(); } }
}
