package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Client to server: a {@link cn.ussshenzhou.notenoughbandwidth.chunkcodec.BaselineReport} about the terrain generated here. */
public record BaselineReadyPayload(byte[] report) implements CustomPayload {
    public static final Id<BaselineReadyPayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "baseline_ready"));
    public static final PacketCodec<PacketByteBuf, BaselineReadyPayload> CODEC = PacketCodec.of(BaselineReadyPayload::write, BaselineReadyPayload::read);
    private void write(PacketByteBuf buf) { buf.writeBytes(report); }
    private static BaselineReadyPayload read(PacketByteBuf buf) {
        throw new UnsupportedOperationException("The client only sends this payload");
    }
    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
