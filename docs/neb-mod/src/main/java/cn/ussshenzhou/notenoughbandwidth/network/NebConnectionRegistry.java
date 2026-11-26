package cn.ussshenzhou.notenoughbandwidth.network;

import net.minecraft.network.ClientConnection;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.Map;
import cn.ussshenzhou.notenoughbandwidth.aggregation.EntitySyncDeltaCodec;
import cn.ussshenzhou.notenoughbandwidth.aggregation.MoveCodec;

/**
 * Tracks which ClientConnections have a NEB-capable peer on the other end.
 * <p>
 * Server side: a connection is marked enabled when the client sends NebAckPayload.
 * Client side: a connection is marked enabled when the server sends IndexSyncPayload.
 * <p>
 * Backed by a WeakHashMap so dead connections are GC'd automatically.
 */
public class NebConnectionRegistry {
    private static final Set<ClientConnection> ENABLED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<ClientConnection> COMPACT =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<ClientConnection, EntitySyncDeltaCodec> FIELD_DECODERS = new WeakHashMap<>();
    private static final Map<ClientConnection, MoveCodec> MOVE_ENCODERS = new WeakHashMap<>();

    public static synchronized void selectMoveCodec(ClientConnection connection, boolean enabled) {
        if (enabled) MOVE_ENCODERS.put(connection, new MoveCodec());
        else MOVE_ENCODERS.remove(connection);
    }

    /** The movement writer, or null when the server does not read compact movement. Used only while this connection encodes. */
    public static synchronized MoveCodec moveEncoder(ClientConnection connection) { return MOVE_ENCODERS.get(connection); }

    public static synchronized void selectFieldCodec(ClientConnection connection, boolean enabled) {
        if (enabled) FIELD_DECODERS.computeIfAbsent(connection, ignored -> new EntitySyncDeltaCodec());
        else FIELD_DECODERS.remove(connection);
    }

    public static synchronized boolean isFieldCodec(ClientConnection connection) {
        return FIELD_DECODERS.containsKey(connection);
    }

    /** Only accessed by this connection's serial inbound decoder. */
    public static synchronized EntitySyncDeltaCodec fieldDecoder(ClientConnection connection) {
        var codec = FIELD_DECODERS.get(connection);
        if (codec == null) throw new IllegalStateException("Field codec was not negotiated");
        return codec;
    }

    public static void selectCompact(ClientConnection connection, boolean compact) {
        if (compact) COMPACT.add(connection); else COMPACT.remove(connection);
    }

    public static boolean isCompact(ClientConnection connection) { return COMPACT.contains(connection); }

    public static void markEnabled(ClientConnection connection) {
        ENABLED.add(connection);
    }

    public static void markDisabled(ClientConnection connection) {
        ENABLED.remove(connection);
        COMPACT.remove(connection);
        selectFieldCodec(connection, false);
        selectMoveCodec(connection, false);
    }

    public static boolean isEnabled(ClientConnection connection) {
        return ENABLED.contains(connection);
    }
}
