package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Server to client: a light update as differences from the light this client holds.
 *
 * @param frame the coded masks and differences, see {@code LightFrame}
 */
public record LightDeltaPayload(int chunkX, int chunkZ, byte[] frame) implements CustomPayload {
    public static final Id<LightDeltaPayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "light_delta"));
    public static final PacketCodec<RegistryByteBuf, LightDeltaPayload> CODEC = PacketCodec.of(LightDeltaPayload::write, LightDeltaPayload::read);

    private void write(RegistryByteBuf buf) {
        throw new UnsupportedOperationException("neb:light_delta is sent by the Paper plugin only");
    }

    private static LightDeltaPayload read(RegistryByteBuf buf) {
        int x = buf.readVarInt(), z = buf.readVarInt();
        byte[] frame = new byte[buf.readableBytes()];
        buf.readBytes(frame);
        return new LightDeltaPayload((x >>> 1) ^ -(x & 1), (z >>> 1) ^ -(z & 1), frame);
    }

    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
