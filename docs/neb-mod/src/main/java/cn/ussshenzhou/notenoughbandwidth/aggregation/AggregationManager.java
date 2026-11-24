package cn.ussshenzhou.notenoughbandwidth.aggregation;

import cn.ussshenzhou.notenoughbandwidth.config.NebConfig;
import cn.ussshenzhou.notenoughbandwidth.network.NebConnectionRegistry;
import cn.ussshenzhou.notenoughbandwidth.util.DefaultChannelPipelineHelper;
import cn.ussshenzhou.notenoughbandwidth.util.PacketUtil;
import com.google.common.util.concurrent.ThreadFactoryBuilder;
import io.netty.channel.DefaultChannelPipeline;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkPhase;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.CustomPayloadC2SPacket;
import net.minecraft.network.packet.s2c.common.CustomPayloadS2CPacket;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.*;

/**
 * Queues packets per connection and sends them as one aggregate. On the game client, movement and
 * tick packets wait up to {@code transport.uploadBatchMs} so several ticks share one network packet;
 * any other packet sends the batch at once (see {@link UploadBatchPolicy}). A Fabric server keeps
 * the short {@link AggregationFlushHelper} window for its outgoing batches.
 */
public class AggregationManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-Aggregation");
    /** A batch is sent at this many packets regardless of its age. */
    private static final int MAX_QUEUED = 128;
    private static final ConcurrentHashMap<ClientConnection, Pending> PACKET_BUFFER = new ConcurrentHashMap<>();
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(
            new ThreadFactoryBuilder().setNameFormat("NEB-Flush-thread").setDaemon(true).build());
    private static final ArrayList<ScheduledFuture<?>> TASKS = new ArrayList<>();
    private static volatile boolean initialized = false;
    private static final ThreadLocal<Boolean> ORDINARY_SEND = ThreadLocal.withInitial(() -> false);

    /** One connection's queued packets and when the oldest of them was queued. */
    private static final class Pending {
        final ArrayList<AggregatedEncodePacket> packets = new ArrayList<>();
        long firstQueuedNanos;
    }

    public static boolean isOrdinarySend() { return ORDINARY_SEND.get(); }

    static void sendOrdinary(ClientConnection connection, Packet<?> packet) {
        boolean previous = ORDINARY_SEND.get();
        ORDINARY_SEND.set(true);
        try { connection.send(packet); }
        finally { ORDINARY_SEND.set(previous); }
    }

    public static synchronized void init() {
        if (initialized) {
            return;
        }
        PACKET_BUFFER.clear();
        TASKS.forEach(task -> task.cancel(false));
        TASKS.clear();
        TASKS.add(TIMER.scheduleAtFixedRate(AggregationManager::flush, 0,
                AggregationFlushHelper.getFlushPeriodInMilliseconds(), TimeUnit.MILLISECONDS));
        initialized = true;
    }

    public static void takeOver(Packet<?> packet, ClientConnection connection) {
        var type = PacketUtil.getTrueType(packet);
        var pending = PACKET_BUFFER.computeIfAbsent(connection, k -> new Pending());
        synchronized (pending) {
            if (pending.packets.size() >= MAX_QUEUED) flushInternal(connection, pending);
            if (pending.packets.isEmpty()) pending.firstQueuedNanos = System.nanoTime();
            pending.packets.add(new AggregatedEncodePacket(packet, type));
            // An action must not wait behind the movement window; it also carries the queued movement.
            if (isGameClient(connection) && !UploadBatchPolicy.waits(type)) flushInternal(connection, pending);
        }
    }

    private static void flush() {
        try {
            // Purge dead connections without holding a global lock.
            PACKET_BUFFER.keySet().removeIf(c -> !c.isOpen());
            long now = System.nanoTime();
            for (var entry : PACKET_BUFFER.entrySet()) {
                var connection = entry.getKey();
                var pending = entry.getValue();
                synchronized (pending) {
                    if (pending.packets.isEmpty()) continue;
                    if (!UploadBatchPolicy.due(pending.firstQueuedNanos, now, windowMillis(connection))) continue;
                    flushInternal(connection, pending);
                }
            }
        } catch (RuntimeException failure) {
            // An exception would cancel the fixed-rate timer and strand every queued packet.
            LOGGER.error("NEB batch timer failed", failure);
        }
    }

    /** Upload window on the game client; a Fabric server keeps the short default. */
    static int windowMillis(ClientConnection connection) {
        return isGameClient(connection) ? NebConfig.get().transport.uploadBatchMs()
            : AggregationFlushHelper.getFlushPeriodInMilliseconds();
    }

    private static boolean isGameClient(ClientConnection connection) {
        return connection.getSide() == NetworkSide.CLIENTBOUND;
    }

    public static void flushConnection(ClientConnection connection) {
        TIMER.execute(() -> flushConnectionInternal(connection));
    }

    /**
     * Synchronously flush buffered packets for this connection on the calling thread.
     * Used when a skip-type packet must be sent immediately after the buffered batch
     * to preserve packet ordering.
     */
    public static void flushConnectionSync(ClientConnection connection) {
        flushConnectionInternal(connection);
    }

    public static void discardConnection(ClientConnection connection) {
        var pending = PACKET_BUFFER.remove(connection);
        if (pending != null) {
            synchronized (pending) {
                pending.packets.clear();
            }
        }
    }

    private static void flushConnectionInternal(ClientConnection connection) {
        PACKET_BUFFER.keySet().removeIf(c -> !c.isOpen());
        var pending = PACKET_BUFFER.get(connection);
        if (pending == null) return;
        synchronized (pending) {
            flushInternal(connection, pending);
        }
    }

    private static void flushInternal(ClientConnection connection, @Nullable Pending pending) {
        try {
            if (pending == null || pending.packets.isEmpty()) {
                return;
            }
            var packets = pending.packets;
            var listener = connection.getPacketListener();
            if (!connection.isOpen() || listener == null
                    || listener.getPhase() != NetworkPhase.PLAY
                    || !NebConnectionRegistry.isEnabled(connection)) {
                packets.clear();
                return;
            }
            var encoder = DefaultChannelPipelineHelper.getPacketEncoder(
                    (DefaultChannelPipeline) connection.channel.pipeline());
            if (encoder == null) {
                LOGGER.error("Failed to get EncoderHandler of connection {} {}.",
                        connection.getSide(), connection.getAddress());
                return;
            }
            var sendPackets = new ArrayList<>(packets);
            packets.clear();
            if (encoder.state.side() == NetworkSide.SERVERBOUND) {
                // Preparing all originals first leaves Zstd history untouched until
                // the final bounded frames have been selected.
                var prepared = new ArrayList<AggregatedEncodePacket>();
                for (var packet : sendPackets) {
                    try { prepared.add(packet.prepare(encoder.state)); }
                    catch (RuntimeException unsupported) {
                        // The ordinary encoder remains authoritative for a packet
                        // that cannot be prepared here; do not lose it or its neighbours.
                        LOGGER.warn("NEB packet preparation failed; using ordinary packet {}", packet.type, unsupported);
                        prepared.add(packet);
                    }
                }
                for (var batch : ClientAggregateBatcher.split(prepared)) {
                    if (batch.ordinary()) {
                        sendOrdinary(connection, batch.packets().getFirst().originalPacket());
                    } else {
                        connection.send(new CustomPayloadC2SPacket(new PacketAggregationPacket(
                            new ArrayList<>(batch.packets()), encoder.state, connection)));
                    }
                }
            } else {
                connection.send(new CustomPayloadS2CPacket(new PacketAggregationPacket(sendPackets, encoder.state, connection)));
            }
            connection.flush();
        } catch (Exception e) {
            LOGGER.error("NEB send failed; closing connection rather than dropping queued game actions", e);
            connection.disconnect(net.minecraft.text.Text.literal("NEB sending failed; please reconnect"));
        }
    }
}
