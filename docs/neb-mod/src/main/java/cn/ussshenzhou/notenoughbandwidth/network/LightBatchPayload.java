package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Server to client: light updates of several chunks as differences from the light this client holds.
 *
 * @param frame the coded batch, see {@code LightFrame}
 */
public record LightBatchPayload(byte[] frame) implements CustomPayload {
    public static final Id<LightBatchPayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "light_batch"));
    public static final PacketCodec<RegistryByteBuf, LightBatchPayload> CODEC = PacketCodec.of(LightBatchPayload::write, LightBatchPayload::read);

    private void write(RegistryByteBuf buf) {
        throw new UnsupportedOperationException("neb:light_batch is sent by the Paper plugin only");
    }

    private static LightBatchPayload read(RegistryByteBuf buf) {
        byte[] frame = new byte[buf.readableBytes()];
        buf.readBytes(frame);
        return new LightBatchPayload(frame);
    }

    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
