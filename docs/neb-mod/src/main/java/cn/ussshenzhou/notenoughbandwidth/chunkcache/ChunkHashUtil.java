package cn.ussshenzhou.notenoughbandwidth.chunkcache;

import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.registry.DynamicRegistryManager;

/** Complete snapshot hashing replaces the upstream terrain-only hash, which omitted lighting. */
public final class ChunkHashUtil {
    private ChunkHashUtil() {}
    public record Result(long hash, int dataBytes) {}
    public static byte[] snapshot(ChunkDataS2CPacket packet, DynamicRegistryManager registries) {
        var heap = Unpooled.buffer();
        try {
            var out = new RegistryByteBuf(heap, registries);
            packet.getChunkData().write(out); packet.getLightData().write(out);
            if (out.readableBytes() > CacheDigest.MAX_BODY) throw new IllegalArgumentException("Cache snapshot too large");
            byte[] bytes = new byte[out.readableBytes()]; out.readBytes(bytes); return bytes;
        } finally { heap.release(); }
    }
    public static Result computePacket(ChunkDataS2CPacket packet, DynamicRegistryManager registries) {
        byte[] bytes = snapshot(packet, registries); return new Result(CacheDigest.hash(bytes), bytes.length);
    }
}
