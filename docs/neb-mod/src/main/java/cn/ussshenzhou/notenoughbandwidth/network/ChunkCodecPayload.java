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
public record ChunkCodecPayload(int chunkX, int chunkZ, long contentHash, byte[] body, ChunkDataS2CPacket packet)
        implements CustomPayload {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-ChunkCodec");
    public static final Id<ChunkCodecPayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "chunk_v2"));
    public static final PacketCodec<RegistryByteBuf, ChunkCodecPayload> CODEC =
        PacketCodec.of(ChunkCodecPayload::write, ChunkCodecPayload::read);

    private void write(RegistryByteBuf buf) {
        throw new UnsupportedOperationException("neb:chunk_v2 is sent by the Paper plugin only");
    }

    private static ChunkCodecPayload read(RegistryByteBuf buf) {
        int x = buf.readInt(), z = buf.readInt();
        long hash = buf.readLong();
        int zigzag = buf.readVarInt();
        int minY = (zigzag >>> 1) ^ -(zigzag & 1);
        byte[] encoded = new byte[buf.readableBytes()];
        buf.readBytes(encoded);
        try {
            ChunkCodecSupport support = ChunkCodecSupport.get();
            if (support == null) throw new IllegalStateException("terrain codec unavailable");
            byte[] body;
            if (usesBaseline(encoded)) {
                int[][] baseline = cn.ussshenzhou.notenoughbandwidth.genspike.BaselineClient.cells(x, z);
                if (baseline == null) throw new IllegalStateException("baseline region not held");
                body = support.decode(encoded, minY, baseline);
            } else body = support.decode(encoded, minY);
            if (CacheDigest.hash(body) != hash) throw new IllegalStateException("content hash mismatch");
            var heap = Unpooled.buffer(body.length + 8);
            try {
                var input = new RegistryByteBuf(heap, buf.getRegistryManager());
                input.writeInt(x); input.writeInt(z); input.writeBytes(body);
                ChunkDataS2CPacket packet = ChunkDataS2CPacket.CODEC.decode(input);
                if (input.isReadable()) throw new IllegalStateException("trailing chunk bytes");
                return new ChunkCodecPayload(x, z, hash, body, packet);
            } finally { heap.release(); }
        } catch (RuntimeException | LinkageError failure) {
            LOGGER.warn("Coded chunk ({}, {}) could not be rebuilt; requesting the ordinary packet: {}", x, z, failure.toString());
            return new ChunkCodecPayload(x, z, hash, null, null);
        }
    }

    /** The coded stream starts with a varint length of its verbatim part, then the format byte. */
    private static boolean usesBaseline(byte[] encoded) {
        int p = 0;
        while (p < encoded.length && (encoded[p++] & 0x80) != 0) { /* skip varint */ }
        return p < encoded.length && (encoded[p] & 0xFF) == cn.ussshenzhou.notenoughbandwidth.chunkcodec.ChunkBodyCodec.BASELINE_FORMAT;
    }

    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
