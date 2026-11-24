package cn.ussshenzhou.notenoughbandwidth.aggregation;

import java.util.Set;
import net.minecraft.util.Identifier;

/**
 * Which client-to-server packets may wait for the upload batch window
 * ({@code transport.uploadBatchMs}). Movement, tick ends and keep-alive replies make up nearly
 * all upload traffic and only need to arrive in order, so several ticks of them share one network
 * packet. Everything else (attacks, block use and digging, inventory, chat, respawn, teleport
 * confirmations, ...) is sent at once, together with whatever was queued before it, so actions
 * never wait and the server always sees the latest position first.
 */
public final class UploadBatchPolicy {
    private static final Set<String> WAITING = Set.of(
        "move_player_pos", "move_player_pos_rot", "move_player_rot", "move_player_status_only",
        "client_tick_end", "keep_alive", "player_input", "swing", "set_carried_item",
        "move_vehicle", "paddle_boat");

    private UploadBatchPolicy() {}

    /** True for packets that may wait for the window; unknown and modded packets never wait. */
    public static boolean waits(Identifier type) {
        return type != null && Identifier.DEFAULT_NAMESPACE.equals(type.getNamespace()) && WAITING.contains(type.getPath());
    }

    /** True once the oldest queued packet has waited at least {@code windowMillis}. */
    public static boolean due(long firstQueuedNanos, long nowNanos, int windowMillis) {
        return nowNanos - firstQueuedNanos >= windowMillis * 1_000_000L;
    }
}
