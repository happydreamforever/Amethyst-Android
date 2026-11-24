package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.config.NebConfig;
import cn.ussshenzhou.notenoughbandwidth.logging.DebugLog;
import cn.ussshenzhou.notenoughbandwidth.metrics.ClientWireCounter;
import cn.ussshenzhou.notenoughbandwidth.metrics.TrafficMeter;
import cn.ussshenzhou.notenoughbandwidth.metrics.TrafficUnits;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.util.UUID;
import java.util.Map;
import java.util.HashMap;
import java.util.WeakHashMap;
import net.minecraft.network.ClientConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client session reporting. Production output is a few readable lines in the game log
 * (activation, missing natives, one summary per session); JSON events and periodic summaries go
 * to the optional debug file ({@code debug.fileLogging}). Aggregate counters cover NEB bodies
 * only; whole-connection bytes and peaks come from {@link ClientWireCounter}.
 */
public final class ClientSessionLog {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-Session");
    private static final ThreadLocal<Boolean> REPLAYING = ThreadLocal.withInitial(() -> false);
    private static volatile DebugLog debugLog = DebugLog.DISABLED;
    private static ClientConnection active;
    private static ClientWireCounter wire;
    private static String session, serverId;
    private static boolean enabled, compact;
    private static long started, lastSummary;
    private static long txBody, rxBody, txRaw, rxRaw, previousTx, previousRx;
    private static long txAggregates, rxAggregates;
    private static long fullChunks, cacheHits, cacheMisses, persistedChunks, persistedBytes, existingEntries;
    private static long codecChunks, codecBodyBytes, codecFailures;
    private static final Map<ClientConnection, Map<String, Long>> CONTROL_ARRIVALS = new WeakHashMap<>();

    private ClientSessionLog() {}

    /** Opens {@code <gameDir>/neb-debug/neb-client-*.jsonl} when debug file logging is on. */
    public static synchronized void configure(NebConfig.Debug debug, Path gameDir) {
        debugLog.close();
        debugLog = debug.fileLogging
            ? DebugLog.files(gameDir.resolve("neb-debug"), "neb-client", debug.maxFileBytes()) : DebugLog.DISABLED;
        if (debug.fileLogging) LOGGER.info("[NEB] debug file logging is on: {}", gameDir.resolve("neb-debug"));
    }

    public static synchronized void open(ClientConnection connection) {
        if (active != null) close(active);
        active = connection;
        wire = ClientWireCounter.install(connection.channel);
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
        if (active != connection) return;
        LOGGER.warn("[NEB] Zstd native library unavailable; this server connection stays uncompressed");
        emit("native_unavailable");
    }

    public static synchronized void enabled(ClientConnection connection, String id) {
        if (active != connection) return;
        serverId = id; enabled = true; compact = NebConnectionRegistry.isCompact(connection);
        LOGGER.info("[NEB] compression active (protocol {}{}{})", NebConnectionRegistry.isFieldCodec(connection) ? 3 : compact ? 2 : 1,
            compact ? ", compact headers" : "", NebConnectionRegistry.isFieldCodec(connection) ? ", field codec" : "");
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
    public static synchronized void chunkCodec(long bodyBytes) { if (active != null) { codecChunks++; codecBodyBytes += bodyBytes; } }
    public static synchronized void chunkCodecFailed() { if (active != null) codecFailures++; }
    public static synchronized void persisted(long bytes) {
        if (active != null) { persistedChunks++; persistedBytes += bytes; }
    }

    /** Replay enters the same vanilla chunk handler; do not count it as a full transfer. */
    public static void replay(Runnable apply) {
        boolean previous = REPLAYING.get(); REPLAYING.set(true);
        try { apply.run(); }
        finally { REPLAYING.set(previous); }
    }

    /** Render-thread tick: periodic JSON summaries for the debug file. */
    public static synchronized void tick() {
        if (active == null || !debugLog.enabled()) return;
        long now = System.nanoTime();
        if (now - lastSummary < NebConfig.get().debug.summaryIntervalSeconds() * 1_000_000_000L) return;
        JsonObject line = snapshot("session_summary");
        double seconds = (now - lastSummary) / 1_000_000_000.0;
        line.addProperty("interval_seconds", seconds);
        line.addProperty("tx_aggregate_body_Bps", (txBody - previousTx) / seconds);
        line.addProperty("rx_aggregate_body_Bps", (rxBody - previousRx) / seconds);
        log(line); previousTx = txBody; previousRx = rxBody; lastSummary = now;
    }

    public static synchronized void close(ClientConnection connection) {
        if (active != connection) return;
        emit("session_closed");
        if (wire != null && wire.isInstalled() && NebConfig.get().logging.sessionSummary) LOGGER.info("[NEB] {}", summaryLine());
        active = null; wire = null; CONTROL_ARRIVALS.remove(connection);
    }

    /** One readable line: whole-connection totals and peaks plus NEB cache counters. */
    static String summaryLine() {
        TrafficMeter.Snapshot traffic = wire.snapshot();
        long since = wire.startedMillis();
        return "session " + TrafficUnits.duration(traffic.sessionSeconds()) + ": down " + TrafficUnits.bytes(traffic.rxBytes())
            + ", up " + TrafficUnits.bytes(traffic.txBytes()) + ", avg " + TrafficUnits.rate(traffic.averageBytesPerSecond())
            + " | peak 1s " + TrafficUnits.peak(traffic, 1, since, false) + ", 10s " + TrafficUnits.peak(traffic, 10, since, true)
            + ", 60s " + TrafficUnits.peak(traffic, 60, since, true)
            + " | ~" + traffic.segments() + " TCP packets (+" + TrafficUnits.bytes(traffic.estimatedHeaderBytes()) + " headers est.)"
            + " | " + (enabled ? "compression active" : "uncompressed") + ", cache replays " + cacheHits
            + ", full chunks " + fullChunks + ", misses " + cacheMisses
            + (codecChunks + codecFailures > 0 ? ", coded chunks " + codecChunks + " (" + TrafficUnits.bytes(codecBodyBytes) + " rebuilt), codec failures " + codecFailures : "");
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
        line.addProperty("coded_chunks", codecChunks); line.addProperty("coded_chunk_body_bytes", codecBodyBytes);
        line.addProperty("coded_chunk_failures", codecFailures);
        line.addProperty("cache_snapshots_persisted", persistedChunks);
        line.addProperty("cache_snapshot_raw_bytes_persisted", persistedBytes);
        if (wire != null) {
            TrafficMeter.Snapshot traffic = wire.snapshot();
            line.addProperty("wire_scope", "framed game bytes on this socket; tx = upload, rx = download");
            line.addProperty("wire_tx_bytes", traffic.txBytes()); line.addProperty("wire_rx_bytes", traffic.rxBytes());
            for (TrafficMeter.Peak peak : traffic.peaks()) {
                line.addProperty("wire_peak_" + peak.seconds() + "s_Bps", peak.combinedBytesPerSecond());
            }
            line.addProperty("wire_tcp_segments_estimate", traffic.segments());
        }
        return line;
    }

    private static void emit(String event) { log(snapshot(event)); }
    private static void log(JsonObject line) { debugLog.write("neb-client", line); }
}
