package cn.ussshenzhou.notenoughbandwidth.aggregation;

import static org.junit.jupiter.api.Assertions.*;

import cn.ussshenzhou.notenoughbandwidth.NotEnoughBandwidthConfig;
import cn.ussshenzhou.notenoughbandwidth.config.ConfigHelper;
import cn.ussshenzhou.notenoughbandwidth.indextype.NamespaceIndexManager;
import cn.ussshenzhou.notenoughbandwidth.zstd.DictionaryManager;
import cn.ussshenzhou.notenoughbandwidth.zstd.ZstdHelper;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.MessageToMessageDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkPhase;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.handler.PacketBundler;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.common.CustomPayloadS2CPacket;
import net.minecraft.network.packet.s2c.play.BundleDelimiterS2CPacket;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import net.minecraft.network.state.NetworkState;
import net.minecraft.network.state.NetworkStateBuilder;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.text.Text;
import net.minecraft.util.Unit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class NebInboundBundleTest {
    private static final BundleDelimiterS2CPacket DELIMITER = new BundleDelimiterS2CPacket();
    private static final WorldTimeUpdateS2CPacket FIRST = new WorldTimeUpdateS2CPacket(10, 20, true);
    private static final WorldTimeUpdateS2CPacket SECOND = new WorldTimeUpdateS2CPacket(30, 40, true);
    private static final WorldTimeUpdateS2CPacket AFTER = new WorldTimeUpdateS2CPacket(50, 60, true);
    private static NetworkState<?> protocol;

    @BeforeAll static void setup() throws Exception {
        var field = ConfigHelper.class.getDeclaredField("CACHE"); field.setAccessible(true);
        ((Map) field.get(null)).put(NotEnoughBandwidthConfig.class, new NotEnoughBandwidthConfig());
        NamespaceIndexManager.init(List.of());
        DictionaryManager.setDict(null);
        var builder = new NetworkStateBuilder<ClientPlayPacketListener, RegistryByteBuf, Unit>(NetworkPhase.PLAY, NetworkSide.CLIENTBOUND);
        builder.addBundle(new BundleS2CPacket(List.of()).getPacketType(), BundleS2CPacket::new, DELIMITER);
        builder.add(FIRST.getPacketType(), WorldTimeUpdateS2CPacket.CODEC);
        protocol = builder.buildFactory(Unit.INSTANCE).bind(buf -> new RegistryByteBuf(buf, DynamicRegistryManager.EMPTY));
    }

    /** Uses exactly the expansion helper called by PacketDecoderMixin, before the real bundler. */
    private static EmbeddedChannel pipeline(ClientConnection connection) {
        return new EmbeddedChannel(new MessageToMessageDecoder<Packet<?>>() {
            @Override protected void decode(ChannelHandlerContext context, Packet<?> packet, List<Object> output) {
                output.add(packet);
                PacketAggregationPacket.expandDecodedPacket(packet, connection, protocol, output, output.size() - 1);
            }
        }, new PacketBundler(protocol.bundleHandler()));
    }

    private static CustomPayloadS2CPacket aggregate(ClientConnection connection, Packet<?>... packets) {
        return aggregate(connection, protocol, packets);
    }

    private static CustomPayloadS2CPacket aggregate(ClientConnection connection, NetworkState<?> state, Packet<?>... packets) {
        var prepared = new ArrayList<AggregatedEncodePacket>();
        for (Packet<?> packet : packets) prepared.add(new AggregatedEncodePacket(packet, packet.getPacketType().id()).prepare(state));
        var encoded = new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
        try {
            var payload = new PacketAggregationPacket(prepared, state, connection);
            payload.write(encoded);
            return new CustomPayloadS2CPacket(payload.getId().equals(PacketAggregationPacket.COMPACT_TYPE)
                ? PacketAggregationPacket.COMPACT_CODEC.decode(encoded) : PacketAggregationPacket.CODEC.decode(encoded));
        } finally { encoded.release(); }
    }

    @Test void negotiatedCompactEnvelopeUsesTheSameDecoderAndVanillaBundler() {
        var connection = new ClientConnection(NetworkSide.CLIENTBOUND);
        cn.ussshenzhou.notenoughbandwidth.network.NebConnectionRegistry.selectCompact(connection, true);
        var channel = pipeline(connection);
        try {
            var payload = aggregate(connection, DELIMITER, FIRST, SECOND, DELIMITER);
            assertEquals(PacketAggregationPacket.COMPACT_TYPE, payload.payload().getId());
            assertTrue(channel.writeInbound(payload)); assertBundle(channel);
        } finally {
            channel.finishAndReleaseAll(); ZstdHelper.evict(connection);
            cn.ussshenzhou.notenoughbandwidth.network.NebConnectionRegistry.markDisabled(connection);
        }
    }

    @Test void compactDecoderRejectsUnnegotiatedStreamAndReleasesItsBuffer() {
        var connection = new ClientConnection(NetworkSide.CLIENTBOUND);
        var raw = new RegistryByteBuf(Unpooled.buffer().writeBoolean(false).writeByte(1), DynamicRegistryManager.EMPTY);
        var payload = PacketAggregationPacket.COMPACT_CODEC.decode(raw);
        raw.release();
        assertThrows(IllegalStateException.class, () -> payload.decodePackets(connection, protocol));
        assertEquals(0, raw.refCnt());
    }

    private static void assertBundle(EmbeddedChannel channel) {
        Object received = channel.readInbound();
        assertInstanceOf(BundleS2CPacket.class, received);
        List<Packet<?>> members = new ArrayList<>();
        ((BundleS2CPacket) received).getPackets().forEach(members::add);
        assertEquals(List.of(FIRST, SECOND), members);
    }

    @Test void oldDirectDeliveryCrashesButAggregateContainingDelimitersUsesVanillaBundler() {
        assertThrows(AssertionError.class, () -> DELIMITER.apply(null));
        var connection = new ClientConnection(NetworkSide.CLIENTBOUND);
        var channel = pipeline(connection);
        try {
            assertTrue(channel.writeInbound(aggregate(connection, DELIMITER, FIRST, SECOND, DELIMITER)));
            assertBundle(channel);
            channel.writeInbound(AFTER);
            assertSame(AFTER, channel.readInbound());
            assertNull(channel.readInbound());
        } finally { channel.finishAndReleaseAll(); ZstdHelper.evict(connection); }
    }

    @Test void bundleStateAndOrderingSurviveMultipleStatefulAggregates() {
        var connection = new ClientConnection(NetworkSide.CLIENTBOUND);
        var channel = pipeline(connection);
        try {
            assertFalse(channel.writeInbound(aggregate(connection, DELIMITER, FIRST)));
            assertFalse(channel.writeInbound(aggregate(connection, SECOND)));
            assertTrue(channel.writeInbound(aggregate(connection, DELIMITER)));
            assertBundle(channel);
            assertNull(channel.readInbound());
        } finally { channel.finishAndReleaseAll(); ZstdHelper.evict(connection); }
    }

    @Test void aggregateInsideOrdinaryBundleStaysInThatBundleAndInOrder() {
        var connection = new ClientConnection(NetworkSide.CLIENTBOUND);
        var channel = pipeline(connection);
        try {
            assertFalse(channel.writeInbound(DELIMITER));
            assertFalse(channel.writeInbound(aggregate(connection, FIRST)));
            assertFalse(channel.writeInbound(SECOND));
            assertTrue(channel.writeInbound(DELIMITER));
            assertBundle(channel);
            assertNull(channel.readInbound());
        } finally { channel.finishAndReleaseAll(); ZstdHelper.evict(connection); }
    }

    @Test void unexpectedPayloadFallbackDisconnectsWithoutApplyingStructuralPackets() {
        AtomicReference<Text> disconnected = new AtomicReference<>();
        var connection = new ClientConnection(NetworkSide.CLIENTBOUND) {
            @Override public void disconnect(Text reason) { disconnected.set(reason); }
        };
        var payload = (PacketAggregationPacket) aggregate(connection, DELIMITER).payload();
        assertDoesNotThrow(() -> payload.handle(connection));
        assertNotNull(disconnected.get());
        assertThrows(IllegalStateException.class, () -> payload.decodePackets(connection, protocol));
        ZstdHelper.evict(connection);
    }

    @Test void equalSizeProtocolTablesWithDifferentPacketIdsDoNotShareDecodeMappings() {
        var reorderedBuilder = new NetworkStateBuilder<ClientPlayPacketListener, RegistryByteBuf, Unit>(NetworkPhase.PLAY, NetworkSide.CLIENTBOUND);
        reorderedBuilder.add(FIRST.getPacketType(), WorldTimeUpdateS2CPacket.CODEC);
        reorderedBuilder.addBundle(new BundleS2CPacket(List.of()).getPacketType(), BundleS2CPacket::new, DELIMITER);
        var reordered = reorderedBuilder.buildFactory(Unit.INSTANCE).bind(buf -> new RegistryByteBuf(buf, DynamicRegistryManager.EMPTY));
        var connection = new ClientConnection(NetworkSide.CLIENTBOUND);
        try {
            var first = (PacketAggregationPacket) aggregate(connection, protocol, FIRST).payload();
            assertEquals(List.of(FIRST), first.decodePackets(connection, protocol));
            var second = (PacketAggregationPacket) aggregate(connection, reordered, SECOND).payload();
            assertEquals(List.of(SECOND), second.decodePackets(connection, reordered));
        } finally { ZstdHelper.evict(connection); }
    }
}
