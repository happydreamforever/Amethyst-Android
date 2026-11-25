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
        assertEquals("neb:chunk_codec_v1/c4d5d936ed0c072f", support.capability().toString());
    }

    /** Both repositories build the same baseline from a fixture, so the client can decode the server's golden file. */
    static int[][] goldenBaseline(byte[] body) {
        Random random = new Random(11);
        ChunkBodyCodec.Parsed parsed = ChunkBodyCodec.parse(body);
        int[][] baseline = new int[parsed.sections.size()][];
        for (int i = 0; i < baseline.length; i++) {
            int[] cells = parsed.sections.get(i).cells;
            if (cells == null || i % 7 == 3) continue;
            baseline[i] = cells.clone();
            int[] set = ChunkBodyCodec.sortedDistinct(cells);
            for (int k = 0; k < 40 && set.length > 1; k++) baseline[i][random.nextInt(4096)] = set[random.nextInt(set.length)];
        }
        return baseline;
    }

    @Test void serverBaselineEncodingRebuildsByteForByte() throws Exception {
        var support = ChunkCodecSupport.get();
        byte[] body = resource("chunk-0.bin");
        assertArrayEquals(body, support.decode(resource("chunk-0.benc"), -64, goldenBaseline(body)));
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
