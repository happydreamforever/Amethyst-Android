package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Client to server: a light update for this chunk could not be rebuilt, so send the chunk again. */
public record LightRequestPayload(int chunkX, int chunkZ) implements CustomPayload {
    public static final Id<LightRequestPayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "light_request"));
    public static final PacketCodec<PacketByteBuf, LightRequestPayload> CODEC = PacketCodec.of(LightRequestPayload::write, LightRequestPayload::read);

    private void write(PacketByteBuf buf) {
        buf.writeInt(chunkX);
        buf.writeInt(chunkZ);
    }

    private static LightRequestPayload read(PacketByteBuf buf) {
        return new LightRequestPayload(buf.readInt(), buf.readInt());
    }

    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
