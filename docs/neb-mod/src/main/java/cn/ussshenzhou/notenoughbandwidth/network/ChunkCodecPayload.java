package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import cn.ussshenzhou.notenoughbandwidth.chunkcache.CacheDigest;
import cn.ussshenzhou.notenoughbandwidth.chunkcodec.ChunkCodecSupport;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A chunk in the lossless terrain coding (server to client only). The coded bytes are expanded and
 * parsed while the packet is decoded, on the network thread, so the render thread never waits for it.
 * {@code packet} is null when decoding or the content-hash check failed; the handler then asks the
 * server for the ordinary chunk packet.
 *
 * @param body the exact vanilla chunk body (everything after X/Z), kept for the terrain cache
 */
public record ChunkCodecPayload(int chunkX, int chunkZ, byte[] body, ChunkDataS2CPacket packet)
        implements CustomPayload {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-ChunkCodec");
    public static final Id<ChunkCodecPayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "chunk_v2"));
    public static final PacketCodec<RegistryByteBuf, ChunkCodecPayload> CODEC =
        PacketCodec.of(ChunkCodecPayload::write, ChunkCodecPayload::read);

    private void write(RegistryByteBuf buf) {
        throw new UnsupportedOperationException("neb:chunk_v2 is sent by the Paper plugin only");
    }

    private static ChunkCodecPayload read(RegistryByteBuf buf) {
        // Zigzag coordinates, the first half of the body's content hash, and the minimum build height in sections.
        int zigzagX = buf.readVarInt(), zigzagZ = buf.readVarInt();
        int x = (zigzagX >>> 1) ^ -(zigzagX & 1), z = (zigzagZ >>> 1) ^ -(zigzagZ & 1);
        int hash = buf.readInt();
        int minY = buf.readByte() * 16;
        byte[] encoded = new byte[buf.readableBytes()];
        buf.readBytes(encoded);
        try {
            ChunkCodecSupport support = ChunkCodecSupport.get();
            if (support == null) throw new IllegalStateException("terrain codec unavailable");
            byte[] body;
            if (cn.ussshenzhou.notenoughbandwidth.chunkcodec.ChunkBodyCodec.usesBaseline(encoded)) {
                byte[] baseline = cn.ussshenzhou.notenoughbandwidth.genspike.BaselineClient.body(x, z);
                if (baseline == null) throw new IllegalStateException("baseline region not held");
                body = support.decode(encoded, minY, baseline);
            } else body = support.decode(encoded, minY);
            if ((int) (CacheDigest.hash(body) >>> 32) != hash) throw new IllegalStateException("content hash mismatch");
            var heap = Unpooled.buffer(body.length + 8);
            try {
                var input = new RegistryByteBuf(heap, buf.getRegistryManager());
                input.writeInt(x); input.writeInt(z); input.writeBytes(body);
                ChunkDataS2CPacket packet = ChunkDataS2CPacket.CODEC.decode(input);
                if (input.isReadable()) throw new IllegalStateException("trailing chunk bytes");
                return new ChunkCodecPayload(x, z, body, packet);
            } finally { heap.release(); }
        } catch (RuntimeException | LinkageError failure) {
            LOGGER.warn("Coded chunk ({}, {}) could not be rebuilt; asking for it again: {}", x, z, failure.toString());
            return new ChunkCodecPayload(x, z, null, null);
        }
    }

    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
