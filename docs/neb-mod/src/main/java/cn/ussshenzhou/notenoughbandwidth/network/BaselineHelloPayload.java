package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Server to client: the world seed the baseline terrain is generated from (sent once the transport is active). */
public record BaselineHelloPayload(long seed, boolean structures) implements CustomPayload {
    public static final Id<BaselineHelloPayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "baseline_hello"));
    public static final PacketCodec<PacketByteBuf, BaselineHelloPayload> CODEC = PacketCodec.of(BaselineHelloPayload::write, BaselineHelloPayload::read);
    private void write(PacketByteBuf buf) { buf.writeLong(seed); buf.writeBoolean(structures); }
    private static BaselineHelloPayload read(PacketByteBuf buf) { return new BaselineHelloPayload(buf.readLong(), buf.readBoolean()); }
    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
