package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Client to server: every 8x8-chunk region whose baseline terrain this client holds right now (keys are
 * z in the high and x in the low 32 bits), plus the 64 chunk fingerprints of the newly generated one.
 */
public record BaselineReadyPayload(long[] regions, long added, int[] hashes) implements CustomPayload {
    public static final Id<BaselineReadyPayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "baseline_ready"));
    public static final PacketCodec<PacketByteBuf, BaselineReadyPayload> CODEC = PacketCodec.of(BaselineReadyPayload::write, BaselineReadyPayload::read);
    private void write(PacketByteBuf buf) {
        buf.writeVarInt(regions.length);
        for (long region : regions) {
            buf.writeInt((int) region);
            buf.writeInt((int) (region >> 32));
            buf.writeBoolean(region == added);
            if (region == added) for (int hash : hashes) buf.writeInt(hash);
        }
    }
    private static BaselineReadyPayload read(PacketByteBuf buf) {
        throw new UnsupportedOperationException("The client only sends this payload");
    }
    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
