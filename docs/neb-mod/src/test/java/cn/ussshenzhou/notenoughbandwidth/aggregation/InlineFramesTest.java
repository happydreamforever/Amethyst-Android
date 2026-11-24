package cn.ussshenzhou.notenoughbandwidth.aggregation;

import static org.junit.jupiter.api.Assertions.*;

import cn.ussshenzhou.notenoughbandwidth.indextype.CustomPacketPrefixHelper;
import cn.ussshenzhou.notenoughbandwidth.indextype.NamespaceIndexManager;
import cn.ussshenzhou.notenoughbandwidth.network.ChunkHashPayload;
import cn.ussshenzhou.notenoughbandwidth.network.NebConnectionRegistry;
import cn.ussshenzhou.notenoughbandwidth.zstd.DictionaryManager;
import cn.ussshenzhou.notenoughbandwidth.zstd.ZstdHelper;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.MessageToMessageDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.impl.networking.PayloadTypeRegistryImpl;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkPhase;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.handler.PacketBundler;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.common.CustomPayloadS2CPacket;
import net.minecraft.network.packet.s2c.common.KeepAliveS2CPacket;
import net.minecraft.network.packet.s2c.play.BundleDelimiterS2CPacket;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import net.minecraft.network.state.NetworkState;
import net.minecraft.network.state.NetworkStateBuilder;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.Unit;
import net.solecraft.neb.wire.NebCompression;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What a solecraft.10 client receives from a server that accepted neb:inline_frames_v1. */
class InlineFramesTest {
    private static final BundleDelimiterS2CPacket DELIMITER = new BundleDelimiterS2CPacket();
    private static final WorldTimeUpdateS2CPacket BEFORE = new WorldTimeUpdateS2CPacket(1, 2, true);
    private static final WorldTimeUpdateS2CPacket MEMBER = new WorldTimeUpdateS2CPacket(10, 20, true);
    private static final KeepAliveS2CPacket KEEP_ALIVE = new KeepAliveS2CPacket(987);
    private static final ChunkHashPayload REFERENCE = new ChunkHashPayload(2, -3, 0x0123456789abcdefL);
    private static NetworkState<?> protocol;

    @BeforeAll static void setup() {
        DictionaryManager.setDict(null);
        var builder = new NetworkStateBuilder<ClientPlayPacketListener, RegistryByteBuf, Unit>(NetworkPhase.PLAY, NetworkSide.CLIENTBOUND);
        builder.addBundle(new BundleS2CPacket(List.of()).getPacketType(), BundleS2CPacket::new, DELIMITER);
        builder.add(MEMBER.getPacketType(), WorldTimeUpdateS2CPacket.CODEC);
        builder.add(KEEP_ALIVE.getPacketType(), KeepAliveS2CPacket.CODEC);
        protocol = builder.buildFactory(Unit.INSTANCE).bind(buf -> new RegistryByteBuf(buf, DynamicRegistryManager.EMPTY));
        if (PayloadTypeRegistryImpl.PLAY_S2C.get(ChunkHashPayload.TYPE.id()) == null) {
            PayloadTypeRegistry.playS2C().register(ChunkHashPayload.TYPE, ChunkHashPayload.CODEC);
        }
    }

    /** The server's index_sync lists NEB payloads; chunk_hash is one of them. */
    @BeforeEach void index() { NamespaceIndexManager.init(List.of(ChunkHashPayload.TYPE.id())); }

    private static byte[] body(Consumer<PacketByteBuf> writer) {
        var bytes = new PacketByteBuf(Unpooled.buffer());
        try { writer.accept(bytes); byte[] out = new byte[bytes.readableBytes()]; bytes.readBytes(out); return out; }
        finally { bytes.release(); }
    }

    private static void member(PacketByteBuf raw, Identifier type, byte[] body) {
        CustomPacketPrefixHelper.write(type, raw); raw.writeVarInt(body.length); raw.writeBytes(body);
    }

    /** Same envelope the Paper plugin writes: compressed flag, raw length, stateful Zstd frame. */
    private static CustomPayloadS2CPacket aggregate(byte[] raw, NebCompression server) {
        var envelope = new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
        try {
            envelope.writeBoolean(true); envelope.writeVarInt(raw.length); envelope.writeBytes(server.compress(raw));
            return new CustomPayloadS2CPacket(PacketAggregationPacket.COMPACT_CODEC.decode(envelope));
        } finally { envelope.release(); }
    }

    @Test void bundleKeepAliveAndCacheReferenceArriveInOrderFromOneAggregate() {
        var connection = new ClientConnection(NetworkSide.CLIENTBOUND);
        NebConnectionRegistry.selectCompact(connection, true);
        var channel = new EmbeddedChannel(new MessageToMessageDecoder<Packet<?>>() {
            @Override protected void decode(ChannelHandlerContext context, Packet<?> packet, List<Object> output) {
                output.add(packet);
                PacketAggregationPacket.expandDecodedPacket(packet, connection, protocol, output, output.size() - 1);
            }
        }, new PacketBundler(protocol.bundleHandler()));
        var raw = new PacketByteBuf(Unpooled.buffer());
        try (var server = new NebCompression()) {
            Identifier time = MEMBER.getPacketType().id(), delimiter = DELIMITER.getPacketType().id();
            member(raw, time, body(bytes -> WorldTimeUpdateS2CPacket.CODEC.encode(bytes, BEFORE)));
            member(raw, delimiter, new byte[0]);
            member(raw, time, body(bytes -> WorldTimeUpdateS2CPacket.CODEC.encode(bytes, MEMBER)));
            member(raw, KEEP_ALIVE.getPacketType().id(), body(bytes -> KeepAliveS2CPacket.CODEC.encode(bytes, KEEP_ALIVE)));
            member(raw, delimiter, new byte[0]);
            member(raw, ChunkHashPayload.TYPE.id(), body(bytes -> ChunkHashPayload.CODEC.encode(bytes, REFERENCE)));
            byte[] bytes = new byte[raw.readableBytes()]; raw.readBytes(bytes);

            assertTrue(channel.writeInbound(aggregate(bytes, server)));
            assertEquals(BEFORE, channel.readInbound());
            Object bundle = channel.readInbound();
            assertInstanceOf(BundleS2CPacket.class, bundle, "vanilla's bundler still assembles the inline bundle");
            List<Packet<?>> members = new ArrayList<>();
            ((BundleS2CPacket) bundle).getPackets().forEach(members::add);
            assertEquals(2, members.size());
            assertEquals(MEMBER, members.get(0));
            assertEquals(KEEP_ALIVE.getId(), ((KeepAliveS2CPacket) members.get(1)).getId());
            Object reference = channel.readInbound();
            assertInstanceOf(CustomPayloadS2CPacket.class, reference);
            assertEquals(REFERENCE, ((CustomPayloadS2CPacket) reference).payload(),
                "the reference reaches the ordinary chunk_hash receiver after the packets before it");
            assertNull(channel.readInbound());
        } finally {
            raw.release(); channel.finishAndReleaseAll(); ZstdHelper.evict(connection);
            NebConnectionRegistry.markDisabled(connection);
        }
    }
}
