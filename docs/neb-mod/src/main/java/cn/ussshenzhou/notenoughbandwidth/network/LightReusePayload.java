package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Server to client: a light update whose unchanged arrays are written with length zero.
 *
 * @param data the update's masks and arrays
 */
public record LightReusePayload(int chunkX, int chunkZ, byte[] data) implements CustomPayload {
    public static final Id<LightReusePayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "light"));
    public static final PacketCodec<RegistryByteBuf, LightReusePayload> CODEC = PacketCodec.of(LightReusePayload::write, LightReusePayload::read);

    private void write(RegistryByteBuf buf) {
        throw new UnsupportedOperationException("neb:light is sent by the Paper plugin only");
    }

    private static LightReusePayload read(RegistryByteBuf buf) {
        int x = buf.readVarInt(), z = buf.readVarInt();
        byte[] data = new byte[buf.readableBytes()];
        buf.readBytes(data);
        return new LightReusePayload(x, z, data);
    }

    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
