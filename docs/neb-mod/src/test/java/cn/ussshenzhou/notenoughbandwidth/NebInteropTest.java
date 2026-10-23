package cn.ussshenzhou.notenoughbandwidth;

import cn.ussshenzhou.notenoughbandwidth.config.ConfigHelper;
import cn.ussshenzhou.notenoughbandwidth.indextype.*;
import cn.ussshenzhou.notenoughbandwidth.network.*;
import cn.ussshenzhou.notenoughbandwidth.zstd.Context;
import cn.ussshenzhou.notenoughbandwidth.chunkcache.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import net.solecraft.neb.wire.NebCompression;
import org.junit.jupiter.api.*;
import java.nio.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class NebInteropTest {
    @BeforeAll static void config() throws Exception {
        var field = ConfigHelper.class.getDeclaredField("CACHE"); field.setAccessible(true);
        ((Map) field.get(null)).put(NotEnoughBandwidthConfig.class, new NotEnoughBandwidthConfig());
    }
    private static ByteBuffer direct(byte[] bytes) { ByteBuffer buffer = ByteBuffer.allocateDirect(bytes.length); buffer.put(bytes).flip(); return buffer; }
    private static byte[] bytes(ByteBuffer buffer) { byte[] bytes = new byte[buffer.remaining()]; buffer.get(bytes); return bytes; }
    @Test void actualUpstreamContextInteroperatesWithPaperInBothDirections() {
        try (Context fabric = new Context(null); NebCompression paper = new NebCompression()) {
            Random random = new Random(1);
            for (int i = 1; i <= 100; i++) {
                byte[] raw = new byte[i * 149]; random.nextBytes(raw);
                byte[] fromFabric = bytes(fabric.compress(direct(raw)));
                assertArrayEquals(raw, paper.decompress(fromFabric, raw.length));
                assertArrayEquals(raw, bytes(fabric.decompress(direct(paper.compress(raw)), raw.length)));
            }
        }
    }
    @Test void upstreamIndexedHeaderMatchesPaperFixture() {
        NamespaceIndexManager.init(List.of(Identifier.of("neb", "paper_handshake"), Identifier.of("neb", "ack")));
        var buffer = new PacketByteBuf(Unpooled.buffer());
        try {
            CustomPacketPrefixHelper.write(Identifier.ofVanilla("add_entity"), buffer);
            assertEquals(1, buffer.readVarInt()); assertEquals(2, buffer.readVarInt());
            CustomPacketPrefixHelper.write(Identifier.of("other", "payload"), buffer);
            assertEquals(0, buffer.readVarInt()); assertEquals(Identifier.of("other", "payload"), buffer.readIdentifier());
        } finally { buffer.release(); }
    }
    @Test void completeSnapshotDigestMatchesPaperAndIncludesLightBytes() {
        byte[] body = {1,2,3,4}; assertEquals(-6961255196836397293L, CacheDigest.hash(body));
        byte[] changedLight = body.clone(); changedLight[3]++;
        assertNotEquals(CacheDigest.hash(body), CacheDigest.hash(changedLight));
    }
    @Test void actualMinecraftChunkCodecMatchesPaperLightBearingFixture() throws Exception {
        byte[] fixture;
        try (var input = getClass().getResourceAsStream("/neb-light-bearing-chunk.fixture")) { fixture = input.readAllBytes(); }
        var heap = Unpooled.wrappedBuffer(fixture);
        try {
            var input = new net.minecraft.network.RegistryByteBuf(heap, net.minecraft.registry.DynamicRegistryManager.EMPTY);
            var chunk = net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket.CODEC.decode(input);
            assertEquals(12, chunk.getChunkX()); assertEquals(-9, chunk.getChunkZ());
            byte[] snapshot = ChunkHashUtil.snapshot(chunk, net.minecraft.registry.DynamicRegistryManager.EMPTY);
            assertArrayEquals(Arrays.copyOfRange(fixture,8,fixture.length), snapshot);
        } finally { heap.release(); }
    }
    @Test void handshakeAndIncrementalHashPayloadAreBoundedAndRoundTrip() {
        var buffer = new PacketByteBuf(Unpooled.buffer());
        try {
            var hello = new PaperHandshakePayload(1, 12345, true); PaperHandshakePayload.CODEC.encode(buffer, hello);
            assertEquals(hello, PaperHandshakePayload.CODEC.decode(buffer));
            var offer = new PaperHandshakePayload(1, 12345, false, "stable-world-uuid"); PaperHandshakePayload.CODEC.encode(buffer, offer);
            assertEquals(offer, PaperHandshakePayload.CODEC.decode(buffer));
            ChunkCacheUpdatePayload.CODEC.encode(buffer, new ChunkCacheUpdatePayload(new long[]{5,6,7}));
            assertArrayEquals(new long[]{5,6,7}, ChunkCacheUpdatePayload.CODEC.decode(buffer).hashes());
            assertThrows(IllegalArgumentException.class, () -> ChunkCacheUpdatePayload.CODEC.encode(buffer, new ChunkCacheUpdatePayload(new long[129])));
        } finally { buffer.release(); }
    }
}
