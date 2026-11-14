package cn.ussshenzhou.notenoughbandwidth.aggregation;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/** Protocol-3 inner frames. The legacy namespace/path tables remain unchanged. */
public final class FieldPacketFrames {
    public static final int NAMESPACE = 3;
    public static final int ENTITY_SYNC_DELTA = 0;
    public static final int KEEP_ALIVE = 1;
    public static final int TICK_END = 2;
    public static final Identifier ENTITY_SYNC = Identifier.ofVanilla("entity_position_sync");
    public static final Identifier KEEP_ALIVE_TYPE = Identifier.ofVanilla("keep_alive");
    public static final Identifier TICK_END_TYPE = Identifier.ofVanilla("client_tick_end");
    private FieldPacketFrames() {}

    public static boolean clientCandidate(Identifier type) {
        return KEEP_ALIVE_TYPE.equals(type) || TICK_END_TYPE.equals(type);
    }

    /** Preserve each original packet, replacing only its type framing. */
    public static boolean writeClient(Identifier type, ByteBuf body, PacketByteBuf output) {
        int kind;
        if (KEEP_ALIVE_TYPE.equals(type) && body.readableBytes() == 8) kind = KEEP_ALIVE;
        else if (TICK_END_TYPE.equals(type) && !body.isReadable()) kind = TICK_END;
        else return false;
        output.writeVarInt(NAMESPACE);
        output.writeVarInt(kind);
        output.writeVarInt(body.readableBytes());
        output.writeBytes(body, body.readerIndex(), body.readableBytes());
        return true;
    }
}
