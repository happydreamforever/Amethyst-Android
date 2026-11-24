package cn.ussshenzhou.notenoughbandwidth.network;

import static org.junit.jupiter.api.Assertions.*;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.minecraft.network.PacketByteBuf;
import org.junit.jupiter.api.Test;

class EarlyTransportCapabilityTest {
    @Test void capabilityUsesVanillaChannelRegistrationWireFormat() {
        var bytes = new PacketByteBuf(Unpooled.buffer());
        try {
            RegistrationPayload.REGISTER_CODEC.encode(bytes, EarlyTransportCapability.advertisement());
            assertEquals("neb:early_transport_v1\0neb:compact_aggregate_v1\0neb:field_codec_v1\0neb:inline_frames_v1",
                bytes.toString(StandardCharsets.US_ASCII));
            var decoded = RegistrationPayload.REGISTER_CODEC.decode(bytes);
            assertEquals(java.util.List.of(EarlyTransportCapability.CHANNEL, EarlyTransportCapability.COMPACT_CHANNEL,
                EarlyTransportCapability.FIELD_CHANNEL, EarlyTransportCapability.INLINE_CHANNEL), decoded.channels());
            assertFalse(bytes.isReadable());
        } finally { bytes.release(); }
    }
}
