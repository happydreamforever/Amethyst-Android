package cn.ussshenzhou.notenoughbandwidth.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Explicitly gates the Paper adapter's indexed format and complete-light snapshot hash. */
public record PaperHandshakePayload(int version, long nonce, boolean reply, String serverId) implements CustomPayload {
    /** v2 changes only the outer aggregate identifier; indexed contents stay v1. */
    public boolean supportedOffer() { return !reply && (version == 1 || version == 2); }
    public PaperHandshakePayload(int version, long nonce, boolean reply) { this(version, nonce, reply, ""); }
    public static final Id<PaperHandshakePayload> TYPE = new Id<>(Identifier.of("neb", "paper_handshake"));
    public static final PacketCodec<PacketByteBuf, PaperHandshakePayload> CODEC = PacketCodec.of(
        (value, out) -> { out.writeVarInt(value.version); out.writeLong(value.nonce); out.writeBoolean(value.reply); if (!value.reply) out.writeString(value.serverId, 128); },
        in -> { int version = in.readVarInt(); long nonce = in.readLong(); boolean reply = in.readBoolean();
            return new PaperHandshakePayload(version, nonce, reply, reply ? "" : in.readString(128)); });
    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
