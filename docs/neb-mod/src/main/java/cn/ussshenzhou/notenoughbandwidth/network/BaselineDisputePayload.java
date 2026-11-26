package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Server to client: its terrain for this region of 8x8 chunks differs somewhere from what the client's check
 * said, so the client reports the chunks of that region one by one.
 */
public record BaselineDisputePayload(int regionX, int regionZ) implements CustomPayload {
    public static final Id<BaselineDisputePayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "baseline_dispute"));
    public static final PacketCodec<PacketByteBuf, BaselineDisputePayload> CODEC = PacketCodec.of(BaselineDisputePayload::write, BaselineDisputePayload::read);
    private void write(PacketByteBuf buf) { buf.writeInt(regionX); buf.writeInt(regionZ); }
    private static BaselineDisputePayload read(PacketByteBuf buf) { return new BaselineDisputePayload(buf.readInt(), buf.readInt()); }
    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
