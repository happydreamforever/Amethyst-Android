package cn.ussshenzhou.notenoughbandwidth.network;

import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import org.junit.jupiter.api.Test;

class ClientSessionLogTest {
    @Test void decodeCheckpointSurvivesTheRenderThreadSessionOpenAndClearsOnClose() {
        var connection = new ClientConnection(NetworkSide.CLIENTBOUND);
        ClientSessionLog.controlDecoded(connection, "handshake");
        ClientSessionLog.open(connection);
        var line = new com.google.gson.JsonObject();
        ClientSessionLog.addCallbackDelay(line, connection, "handshake");
        assertTrue(line.get("network_decode_checkpoint_available").getAsBoolean());
        assertTrue(line.get("network_decode_to_callback_ms").getAsDouble() >= 0);
        ClientSessionLog.close(connection);
        var after = new com.google.gson.JsonObject();
        ClientSessionLog.addCallbackDelay(after, connection, "handshake");
        assertFalse(after.get("network_decode_checkpoint_available").getAsBoolean());
    }
    @Test void countersDistinguishCacheReplayFromFullTransferAndResetForNextConnection() {
        var first = new ClientConnection(NetworkSide.CLIENTBOUND);
        var second = new ClientConnection(NetworkSide.CLIENTBOUND);
        ClientSessionLog.open(first);
        try {
            ClientSessionLog.enabled(first, "server-A");
            ClientSessionLog.aggregateOut(first, 1000, 100);
            ClientSessionLog.aggregateIn(first, 2000, 200);
            ClientSessionLog.fullChunk();
            ClientSessionLog.replay(ClientSessionLog::fullChunk);
            ClientSessionLog.cacheHit(); ClientSessionLog.cacheMiss(); ClientSessionLog.persisted(123);
            var stats = ClientSessionLog.snapshot("test");
            assertEquals(1, stats.get("full_chunks_received").getAsLong());
            assertEquals(1, stats.get("cache_replays").getAsLong());
            assertEquals(1, stats.get("cache_misses").getAsLong());
            assertEquals(1, stats.get("cache_snapshots_persisted").getAsLong());
            assertTrue(stats.get("byte_scope").getAsString().contains("excludes ordinary packets"));
            assertThrows(IllegalStateException.class, () -> ClientSessionLog.replay(() -> { throw new IllegalStateException(); }));
            assertFalse(ClientSessionLog.isReplaying());
            ClientSessionLog.open(second);
            ClientSessionLog.aggregateOut(first, 5000, 5000);
            ClientSessionLog.close(first);
            var next = ClientSessionLog.snapshot("test");
            assertFalse(next.get("enabled").getAsBoolean());
            assertEquals(0, next.get("tx_aggregate_body_bytes").getAsLong());
            assertEquals(0, next.get("cache_snapshots_persisted").getAsLong());
        } finally { ClientSessionLog.close(second); }
    }
}
