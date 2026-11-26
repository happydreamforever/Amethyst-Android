package cn.ussshenzhou.notenoughbandwidth.chunkcodec;

import static org.junit.jupiter.api.Assertions.*;

import cn.ussshenzhou.notenoughbandwidth.chunkcache.CacheDigest;
import cn.ussshenzhou.notenoughbandwidth.network.ChunkCodecPayload;
import io.netty.buffer.Unpooled;
import java.io.InputStream;
import java.util.Random;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.DynamicRegistryManager;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The server repository produced the .enc files; this client must rebuild its .bin files exactly. */
class ChunkCodecClientTest {
    static final int FIXTURES = 6;
    static final int MIN_Y = 0; // the server test ran with a mocked world whose minimum height is 0

    static boolean ready;

    /** Registries need Loom's access wideners, which a plain JUnit run lacks; those tests then skip. */
    @BeforeAll static void bootstrap() {
        try {
            var method = Class.forName("net.minecraft.Bootstrap").getDeclaredMethod("initialize");
            method.setAccessible(true);
            method.invoke(null);
            ready = true;
        } catch (Throwable unavailable) { ready = false; }
    }

    @BeforeEach void requireRegistries() { assumeTrue(ready, "block registry unavailable in this test environment"); }

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = ChunkCodecClientTest.class.getResourceAsStream("/cn/ussshenzhou/notenoughbandwidth/chunkcodec/" + name)) {
            assertNotNull(in, name);
            return in.readAllBytes();
        }
    }

    @Test void capabilityMatchesTheServerNameForTheSameModelAndRegistry() {
        var support = ChunkCodecSupport.get();
        assertNotNull(support, "codec must load with a bootstrapped registry");
        assertEquals("neb:chunk_codec_v1/ab5f046a112e90e4", support.capability().toString());
    }

    /**
     * Both repositories derive the same baseline body from a fixture: every other section has some of its
     * blocks moved and every third light array some nibbles changed.
     */
    static byte[] goldenBaseline(byte[] body) {
        Random random = new Random(11);
        byte[] out = body.clone();
        ChunkBodyCodec.Parsed parsed = ChunkBodyCodec.parse(body);
        for (int i = 0; i < parsed.sections.size(); i += 2) {
            var section = parsed.sections.get(i);
            if (section.cells == null || section.block.bits == 0) continue;
            int per = 64 / section.block.bits, longs = (4096 + per - 1) / per;
            for (int k = 0; k < 3; k++) {
                int from = random.nextInt(longs - 1), to = random.nextInt(longs - 1);
                System.arraycopy(body, section.block.dataStart + from * 8, out, section.block.dataStart + to * 8, 8);
            }
        }
        var tail = LightModel.parse(body, parsed.tailStart, parsed.end);
        for (int a = 0; a < tail.arrayStart.length; a += 3) {
            for (int k = 0; k < 5; k++) out[tail.arrayStart[a] + random.nextInt(2048)] ^= 0x11;
        }
        return out;
    }

    @Test void serverBaselineEncodingRebuildsByteForByte() throws Exception {
        var support = ChunkCodecSupport.get();
        byte[] body = resource("chunk-0.bin");
        assertArrayEquals(body, support.decode(resource("chunk-0.benc"), serverMinY(), goldenBaseline(body)));
    }

    @Test void serverEncodedChunksRebuildByteForByte() throws Exception {
        var support = ChunkCodecSupport.get();
        for (int i = 0; i < FIXTURES; i++) {
            // Encoded by the server with its own (Mojang-mapped) registry facts, decoded with this client's.
            assertArrayEquals(resource("chunk-" + i + ".bin"), support.decode(resource("chunk-" + i + ".enc"), serverMinY()), "fixture " + i);
        }
    }

    /** The golden files were produced with the server test world's minimum height. */
    private static int serverMinY() { return 0; }

    @Test void clientEncodingEqualsServerEncoding() throws Exception {
        var support = ChunkCodecSupport.get();
        for (int i = 0; i < FIXTURES; i++) {
            assertArrayEquals(resource("chunk-" + i + ".enc"), support.codec().encodeVerified(resource("chunk-" + i + ".bin"), serverMinY()), "fixture " + i);
        }
    }

    private static ChunkCodecPayload decodeFrame(int x, int z, long hash, int minY, byte[] encoded) {
        var buffer = Unpooled.buffer();
        try {
            var frame = new RegistryByteBuf(buffer, DynamicRegistryManager.EMPTY);
            frame.writeInt(x); frame.writeInt(z); frame.writeLong(hash);
            frame.writeVarInt((minY << 1) ^ (minY >> 31));
            frame.writeBytes(encoded);
            return ChunkCodecPayload.CODEC.decode(frame);
        } finally { buffer.release(); }
    }

    @Test void payloadRebuildsTheVanillaPacketOnTheNetworkThread() throws Exception {
        byte[] body = resource("chunk-2.bin");
        var payload = decodeFrame(7, -9, CacheDigest.hash(body), serverMinY(), resource("chunk-2.enc"));
        assertNotNull(payload.packet());
        assertArrayEquals(body, payload.body());
        assertEquals(7, payload.chunkX()); assertEquals(-9, payload.chunkZ());
        assertEquals(7, payload.packet().getChunkX()); assertEquals(-9, payload.packet().getChunkZ());
    }

    @Test void wrongHashOrDamagedDataFallsBackToARequest() throws Exception {
        byte[] body = resource("chunk-3.bin"), encoded = resource("chunk-3.enc");
        assertNull(decodeFrame(1, 1, CacheDigest.hash(body) ^ 1, serverMinY(), encoded).packet(), "hash mismatch");
        byte[] damaged = encoded.clone();
        damaged[damaged.length - 5] ^= 0x7F;
        assertNull(decodeFrame(1, 1, CacheDigest.hash(body), serverMinY(), damaged).packet(), "damaged data never reaches the vanilla handler");
        assertNull(decodeFrame(1, 1, 0, serverMinY(), new byte[] {1, 2, 3}).packet(), "garbage");
    }
}
