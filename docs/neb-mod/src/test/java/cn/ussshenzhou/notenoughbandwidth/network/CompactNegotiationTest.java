package cn.ussshenzhou.notenoughbandwidth.network;

import static org.junit.jupiter.api.Assertions.*;
import cn.ussshenzhou.notenoughbandwidth.aggregation.PacketAggregationPacket;
import java.util.ArrayList;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

class CompactNegotiationTest {
    @Test void versionOneAndTwoOffersAndRepliesKeepTheirExactWireShape() {
        for (int version : new int[]{1, 2, 3}) {
            var buffer = new PacketByteBuf(Unpooled.buffer());
            try {
                var offer = new PaperHandshakePayload(version, 42, false, "world-key");
                PaperHandshakePayload.CODEC.encode(buffer, offer);
                var decoded = PaperHandshakePayload.CODEC.decode(buffer);
                assertEquals(offer, decoded); assertTrue(decoded.supportedOffer()); assertFalse(buffer.isReadable());
                buffer.clear();
                var reply = new PaperHandshakePayload(version, 42, true);
                PaperHandshakePayload.CODEC.encode(buffer, reply);
                assertEquals(10, buffer.readableBytes());
                assertEquals(reply, PaperHandshakePayload.CODEC.decode(buffer));
                assertFalse(reply.supportedOffer()); assertFalse(buffer.isReadable());
            } finally { buffer.release(); }
        }
        assertFalse(new PaperHandshakePayload(4, 42, false, "world").supportedOffer());
    }

    @Test void compactSelectionIsPerConnectionAndResetsBeforeLegacyReconnect() {
        var first = new ClientConnection(NetworkSide.CLIENTBOUND);
        var second = new ClientConnection(NetworkSide.CLIENTBOUND);
        NebConnectionRegistry.selectCompact(first, true); NebConnectionRegistry.markEnabled(first);
        try {
            assertTrue(NebConnectionRegistry.isCompact(first)); assertFalse(NebConnectionRegistry.isCompact(second));
            assertEquals(PacketAggregationPacket.COMPACT_TYPE, new PacketAggregationPacket(new ArrayList<>(), null, first).getId());
            NebConnectionRegistry.markDisabled(first);
            NebConnectionRegistry.markEnabled(first); // v1 connection does not inherit v2.
            assertFalse(NebConnectionRegistry.isCompact(first));
            assertEquals(PacketAggregationPacket.TYPE, new PacketAggregationPacket(new ArrayList<>(), null, first).getId());
            NebConnectionRegistry.selectCompact(first, true); NebConnectionRegistry.selectCompact(first, false);
            assertFalse(NebConnectionRegistry.isCompact(first));
        } finally { NebConnectionRegistry.markDisabled(first); NebConnectionRegistry.markDisabled(second); }
    }

    @Test void bothAggregateTypesAreRecursionBarriersAndIdentifierSavingsAreExact() {
        assertTrue(PacketAggregationPacket.isAggregate(PacketAggregationPacket.TYPE.id()));
        assertTrue(PacketAggregationPacket.isAggregate(PacketAggregationPacket.COMPACT_TYPE.id()));
        assertFalse(PacketAggregationPacket.isAggregate(Identifier.of("neb", "ack")));
        assertEquals(24, PacketAggregationPacket.TYPE.id().toString().length() - PacketAggregationPacket.COMPACT_TYPE.id().toString().length());
    }

    @Test void fieldStateIsConnectionLocalAndClearedBeforeLegacyReconnect() {
        var first = new ClientConnection(NetworkSide.CLIENTBOUND);
        var second = new ClientConnection(NetworkSide.CLIENTBOUND);
        NebConnectionRegistry.selectFieldCodec(first, true);
        var initial = NebConnectionRegistry.fieldDecoder(first);
        assertTrue(NebConnectionRegistry.isFieldCodec(first));
        assertFalse(NebConnectionRegistry.isFieldCodec(second));
        assertThrows(IllegalStateException.class, () -> NebConnectionRegistry.fieldDecoder(second));
        NebConnectionRegistry.markDisabled(first);
        assertFalse(NebConnectionRegistry.isFieldCodec(first));
        NebConnectionRegistry.selectFieldCodec(first, true);
        assertNotSame(initial, NebConnectionRegistry.fieldDecoder(first));
        NebConnectionRegistry.markDisabled(first);
    }
}
