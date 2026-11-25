package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Client to server: every 8x8-chunk region (x, z pairs) whose baseline terrain this client holds right now. */
public record BaselineReadyPayload(int[] regions) implements CustomPayload {
    public static final Id<BaselineReadyPayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "baseline_ready"));
    public static final PacketCodec<PacketByteBuf, BaselineReadyPayload> CODEC = PacketCodec.of(BaselineReadyPayload::write, BaselineReadyPayload::read);
    private void write(PacketByteBuf buf) {
        buf.writeVarInt(regions.length / 2);
        for (int v : regions) buf.writeInt(v);
    }
    private static BaselineReadyPayload read(PacketByteBuf buf) {
        int n = buf.readVarInt();
        int[] out = new int[n * 2];
        for (int i = 0; i < out.length; i++) out[i] = buf.readInt();
        return new BaselineReadyPayload(out);
    }
    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
