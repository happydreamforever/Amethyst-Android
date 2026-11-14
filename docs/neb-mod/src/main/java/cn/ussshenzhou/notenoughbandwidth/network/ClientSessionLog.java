package cn.ussshenzhou.notenoughbandwidth.network;

import com.google.gson.JsonObject;
import java.util.UUID;
import java.util.Map;
import java.util.HashMap;
import java.util.WeakHashMap;
import net.minecraft.network.ClientConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client-only session diagnostics. Aggregate body counters are not total TCP traffic. */
public final class ClientSessionLog {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-Session");
    private static final ThreadLocal<Boolean> REPLAYING = ThreadLocal.withInitial(() -> false);
    private static ClientConnection active;
    private static String session, serverId;
    private static boolean enabled, compact;
    private static long started, lastSummary;
    private static long txBody, rxBody, txRaw, rxRaw, previousTx, previousRx;
    private static long txAggregates, rxAggregates;
    private static long fullChunks, cacheHits, cacheMisses, persistedChunks, persistedBytes, existingEntries;
    private static final Map<ClientConnection, Map<String, Long>> CONTROL_ARRIVALS = new WeakHashMap<>();

    private ClientSessionLog() {}

    public static synchronized void open(ClientConnection connection) {
        if (active != null) close(active);
        active = connection;
        session = UUID.randomUUID().toString(); serverId = ""; enabled = false;
        compact = false;
        started = lastSummary = System.nanoTime();
        txBody = rxBody = txRaw = rxRaw = previousTx = previousRx = 0;
        txAggregates = rxAggregates = 0;
        fullChunks = cacheHits = cacheMisses = persistedChunks = persistedBytes = existingEntries = 0;
        emit("session_open");
    }

    public static synchronized void offer(ClientConnection connection, String id, int version) {
        if (active != connection) return;
        serverId = id;
        JsonObject line = snapshot("handshake_offer"); line.addProperty("version", version);
        addCallbackDelay(line, connection, "handshake"); log(line);
    }

    /** Called on the network decoder before Fabric queues its render-thread callback. */
    public static synchronized void controlDecoded(ClientConnection connection, String control) {
        CONTROL_ARRIVALS.computeIfAbsent(connection, ignored -> new HashMap<>()).putIfAbsent(control, System.nanoTime());
    }

    public static synchronized void indexSyncStarted(ClientConnection connection) {
        if (active != connection) return;
        JsonObject line = snapshot("index_sync_callback");
        addCallbackDelay(line, connection, "index"); log(line);
    }

    static void addCallbackDelay(JsonObject line, ClientConnection connection, String control) {
        Map<String, Long> arrivals = CONTROL_ARRIVALS.get(connection);
        Long arrived = arrivals == null ? null : arrivals.get(control);
        line.addProperty("network_decode_checkpoint_available", arrived != null);
        if (arrived != null) line.addProperty("network_decode_to_callback_ms", (System.nanoTime() - arrived) / 1_000_000.0);
    }

    public static synchronized void handshakeReply(ClientConnection connection) {
        if (active == connection) emit("handshake_reply");
    }

    public static synchronized void nativeUnavailable(ClientConnection connection) {
        if (active == connection) emit("native_unavailable");
    }

    public static synchronized void enabled(ClientConnection connection, String id) {
        if (active != connection) return;
        serverId = id; enabled = true; compact = NebConnectionRegistry.isCompact(connection);
        emit("transport_enabled");
    }

    public static synchronized void cacheOpened(String id, long entries) {
        if (active == null) return;
        serverId = id; existingEntries = entries; emit("cache_opened");
    }

    public static synchronized void aggregateOut(ClientConnection connection, long raw, long body) {
        if (active != connection) return;
        txRaw += raw; txBody += body;
        txAggregates++;
    }

    public static synchronized void aggregateIn(ClientConnection connection, long raw, long body) {
        if (active != connection) return;
        rxRaw += raw; rxBody += body;
        rxAggregates++;
    }

    public static synchronized void fullChunk() {
        if (active != null && !REPLAYING.get()) fullChunks++;
    }
    public static boolean isReplaying() { return REPLAYING.get(); }

    public static synchronized void cacheHit() { if (active != null) cacheHits++; }
    public static synchronized void cacheMiss() { if (active != null) cacheMisses++; }
    public static synchronized void persisted(long bytes) {
        if (active != null) { persistedChunks++; persistedBytes += bytes; }
    }

    /** Replay enters the same vanilla chunk handler; do not count it as a full transfer. */
    public static void replay(Runnable apply) {
        boolean previous = REPLAYING.get(); REPLAYING.set(true);
        try { apply.run(); }
        finally { REPLAYING.set(previous); }
    }

    public static synchronized void tick() {
        if (active == null) return;
        long now = System.nanoTime();
        if (now - lastSummary < 10_000_000_000L) return;
        JsonObject line = snapshot("session_summary");
        double seconds = (now - lastSummary) / 1_000_000_000.0;
        line.addProperty("interval_seconds", seconds);
        line.addProperty("tx_aggregate_body_Bps", (txBody - previousTx) / seconds);
        line.addProperty("rx_aggregate_body_Bps", (rxBody - previousRx) / seconds);
        log(line); previousTx = txBody; previousRx = rxBody; lastSummary = now;
    }

    public static synchronized void close(ClientConnection connection) {
        if (active != connection) return;
        emit("session_closed"); active = null; CONTROL_ARRIVALS.remove(connection);
    }

    static synchronized JsonObject snapshot(String event) {
        JsonObject line = new JsonObject();
        line.addProperty("event", event); line.addProperty("session", session);
        line.addProperty("server_id", serverId); line.addProperty("enabled", enabled);
        line.addProperty("byte_scope", "NEB aggregate bodies only; excludes ordinary packets, framing, encryption and TCP/IP");
        line.addProperty("session_seconds", (System.nanoTime() - started) / 1_000_000_000.0);
        line.addProperty("tx_aggregate_body_bytes", txBody); line.addProperty("rx_aggregate_body_bytes", rxBody);
        line.addProperty("tx_aggregate_raw_bytes", txRaw); line.addProperty("rx_aggregate_raw_bytes", rxRaw);
        line.addProperty("compact_headers", compact);
        line.addProperty("field_codec", active != null && NebConnectionRegistry.isFieldCodec(active));
        line.addProperty("aggregate_channel", compact ? "neb:a" : "neb:packet_aggregation_packet");
        line.addProperty("tx_aggregate_packets", txAggregates); line.addProperty("rx_aggregate_packets", rxAggregates);
        line.addProperty("aggregate_identifier_bytes_avoided", compact ? 24 * (txAggregates + rxAggregates) : 0);
        line.addProperty("full_chunks_received", fullChunks); line.addProperty("cache_replays", cacheHits);
        line.addProperty("cache_misses", cacheMisses); line.addProperty("cache_entries_at_open", existingEntries);
        line.addProperty("cache_snapshots_persisted", persistedChunks);
        line.addProperty("cache_snapshot_raw_bytes_persisted", persistedBytes);
        return line;
    }

    private static void emit(String event) { log(snapshot(event)); }
    private static void log(JsonObject line) { LOGGER.info("[neb-client] {}", line); }
}
