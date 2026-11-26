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
            assertTrue(bytes.toString(StandardCharsets.US_ASCII).startsWith(
                "neb:early_transport_v1\0neb:compact_aggregate_v1\0neb:field_codec_v1\0neb:inline_frames_v1"));
            var decoded = RegistrationPayload.REGISTER_CODEC.decode(bytes);
            assertEquals(java.util.List.of(EarlyTransportCapability.CHANNEL, EarlyTransportCapability.COMPACT_CHANNEL,
                EarlyTransportCapability.FIELD_CHANNEL, EarlyTransportCapability.INLINE_CHANNEL, EarlyTransportCapability.LIGHT_CHANNEL,
                EarlyTransportCapability.MOVE_CHANNEL, EarlyTransportCapability.BLOCK_CHANNEL, EarlyTransportCapability.IMPLICIT_CACHE_CHANNEL),
                decoded.channels().subList(0, 8), "the cache is enabled by default, so it is relied on");
            // The terrain codec adds one more channel carrying its model digest, when the registry is available.
            if (decoded.channels().size() > 8) assertTrue(decoded.channels().get(8).toString().startsWith("neb:chunk_codec_v1/"));
            assertFalse(bytes.isReadable());
        } finally { bytes.release(); }
    }
}
