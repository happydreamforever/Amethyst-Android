package cn.ussshenzhou.notenoughbandwidth.aggregation;

import static org.junit.jupiter.api.Assertions.*;
import cn.ussshenzhou.notenoughbandwidth.NotEnoughBandwidthConfig;
import cn.ussshenzhou.notenoughbandwidth.config.ConfigHelper;
import cn.ussshenzhou.notenoughbandwidth.indextype.CustomPacketPrefixHelper;
import cn.ussshenzhou.notenoughbandwidth.indextype.NamespaceIndexManager;
import cn.ussshenzhou.notenoughbandwidth.network.NebConnectionRegistry;
import cn.ussshenzhou.notenoughbandwidth.zstd.DictionaryManager;
import cn.ussshenzhou.notenoughbandwidth.zstd.ZstdHelper;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.entity.EntityPosition;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkPhase;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.listener.ServerPlayPacketListener;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.network.packet.c2s.common.KeepAliveC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientTickEndC2SPacket;
import net.minecraft.network.packet.s2c.common.CustomPayloadS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPositionSyncS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import net.minecraft.network.state.NetworkState;
import net.minecraft.network.state.NetworkStateBuilder;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.Unit;
import net.minecraft.util.math.Vec3d;
import net.solecraft.neb.wire.NebCompression;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FieldPacketIntegrationTest {
    private static final EntityPositionSyncS2CPacket ENTITY = new EntityPositionSyncS2CPacket(300,
        new EntityPosition(new Vec3d(73.5, 9.0625, -158.5), Vec3d.ZERO, 23.25f, -0.0f), true);
    private static final WorldTimeUpdateS2CPacket TIME = new WorldTimeUpdateS2CPacket(10, 20, true);
    private static NetworkState<?> inbound;
    private static NetworkState<?> outbound;

    record ExtraPayload(int value) implements CustomPayload {
        static final Id<ExtraPayload> TYPE = new Id<>(Identifier.of("third", "fields_compat_fixture"));
        static final PacketCodec<PacketByteBuf, ExtraPayload> CODEC = PacketCodec.of(
            (value, bytes) -> bytes.writeInt(value.value()), bytes -> new ExtraPayload(bytes.readInt()));
        @Override public Id<? extends CustomPayload> getId() { return TYPE; }
    }

    @BeforeAll static void setup() throws Exception {
        var cache = ConfigHelper.class.getDeclaredField("CACHE"); cache.setAccessible(true);
        ((Map) cache.get(null)).put(NotEnoughBandwidthConfig.class, new NotEnoughBandwidthConfig());
        DictionaryManager.setDict(null);
        var s2c = new NetworkStateBuilder<ClientPlayPacketListener, RegistryByteBuf, Unit>(NetworkPhase.PLAY, NetworkSide.CLIENTBOUND);
        s2c.add(ENTITY.getPacketType(), EntityPositionSyncS2CPacket.CODEC);
        s2c.add(TIME.getPacketType(), WorldTimeUpdateS2CPacket.CODEC);
        inbound = s2c.buildFactory(Unit.INSTANCE).bind(bytes -> new RegistryByteBuf(bytes, DynamicRegistryManager.EMPTY));
        var c2s = new NetworkStateBuilder<ServerPlayPacketListener, RegistryByteBuf, Unit>(NetworkPhase.PLAY, NetworkSide.SERVERBOUND);
        c2s.add(new KeepAliveC2SPacket(0).getPacketType(), KeepAliveC2SPacket.CODEC);
        c2s.add(ClientTickEndC2SPacket.INSTANCE.getPacketType(), ClientTickEndC2SPacket.CODEC);
        outbound = c2s.buildFactory(Unit.INSTANCE).bind(bytes -> new RegistryByteBuf(bytes, DynamicRegistryManager.EMPTY));
        PayloadTypeRegistry.playS2C().register(ExtraPayload.TYPE, ExtraPayload.CODEC);
    }

    @BeforeEach void index() { NamespaceIndexManager.init(List.of()); }

    private static ClientConnection connection(boolean fields) {
        var connection = new ClientConnection(NetworkSide.CLIENTBOUND);
        NebConnectionRegistry.selectCompact(connection, true);
        NebConnectionRegistry.selectFieldCodec(connection, fields);
        return connection;
    }

    private static byte[] entityBody() {
        var body = new PacketByteBuf(Unpooled.buffer());
        try {
            EntityPositionSyncS2CPacket.CODEC.encode(body, ENTITY);
            byte[] bytes = new byte[body.readableBytes()]; body.readBytes(bytes); return bytes;
        } finally { body.release(); }
    }

    private static void ordinary(PacketByteBuf raw, Identifier type, byte[] body) {
        CustomPacketPrefixHelper.write(type, raw); raw.writeVarInt(body.length); raw.writeBytes(body);
    }

    private static void delta(PacketByteBuf raw, byte[] body) {
        raw.writeVarInt(3); raw.writeVarInt(0); raw.writeVarInt(body.length); raw.writeBytes(body);
    }

    private static PacketAggregationPacket payload(PacketByteBuf raw, NebCompression server) {
        var envelope = new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
        try {
            byte[] bytes = new byte[raw.readableBytes()]; raw.getBytes(raw.readerIndex(), bytes);
            envelope.writeBoolean(server != null);
            if (server != null) { envelope.writeVarInt(bytes.length); envelope.writeBytes(server.compress(bytes)); }
            else envelope.writeBytes(bytes);
            return PacketAggregationPacket.COMPACT_CODEC.decode(envelope);
        } finally { envelope.release(); }
    }
    @Test void serverZstdStreamReconstructsEveryRepeatedEntityInOriginalOrder() {
        var connection = connection(true);
        var first = new PacketByteBuf(Unpooled.buffer());
        var second = new PacketByteBuf(Unpooled.buffer());
        try (var server = new NebCompression()) {
            byte[] body = entityBody(); assertEquals(59, body.length);
            var encoder = new EntitySyncDeltaCodec(); assertNull(encoder.encodeRepeat(body));
            ordinary(first, FieldPacketFrames.ENTITY_SYNC, body);
            assertEquals(List.of(ENTITY), payload(first, server).decodePackets(connection, inbound));
            var time = new PacketByteBuf(Unpooled.buffer());
            try {
                WorldTimeUpdateS2CPacket.CODEC.encode(time, TIME);
                byte[] timeBody = new byte[time.readableBytes()]; time.readBytes(timeBody);
                delta(second, encoder.encodeRepeat(body));
                ordinary(second, TIME.getPacketType().id(), timeBody);
                delta(second, encoder.encodeRepeat(body));
            } finally { time.release(); }
            assertEquals(List.of(ENTITY, TIME, ENTITY), payload(second, server).decodePackets(connection, inbound));
        } finally {
            first.release(); second.release(); ZstdHelper.evict(connection); NebConnectionRegistry.markDisabled(connection);
        }
    }

    @Test void compactClientFramesPreservePreparedAndUnpreparedKeepAliveAndTickPackets() {
        for (boolean prepared : new boolean[]{false, true}) {
            var connection = connection(true);
            var bytes = new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
            try {
                var packets = new ArrayList<AggregatedEncodePacket>();
                for (var packet : List.of(new KeepAliveC2SPacket(0x123456789abcdef0L), ClientTickEndC2SPacket.INSTANCE)) {
                    var frame = new AggregatedEncodePacket(packet, packet.getPacketType().id());
                    packets.add(prepared ? frame.prepare(outbound) : frame);
                }
                new PacketAggregationPacket(packets, outbound, connection).write(bytes);
                assertFalse(bytes.readBoolean(), "14-byte aggregate should avoid Zstd");
                assertEquals(3, bytes.readVarInt()); assertEquals(1, bytes.readVarInt()); assertEquals(8, bytes.readVarInt());
                assertEquals(0x123456789abcdef0L, KeepAliveC2SPacket.CODEC.decode(bytes).getId());
                assertEquals(3, bytes.readVarInt()); assertEquals(2, bytes.readVarInt()); assertEquals(0, bytes.readVarInt());
                assertFalse(bytes.isReadable());
            } finally { bytes.release(); ZstdHelper.evict(connection); NebConnectionRegistry.markDisabled(connection); }
        }
    }

    @Test void unknownFieldsMissingBaselineAndUnnegotiatedPaperNamespaceFailCleanly() {
        for (int kind : new int[]{0, 1, 9}) {
            var connection = connection(true);
            var raw = new PacketByteBuf(Unpooled.buffer());
            try {
                raw.writeVarInt(3); raw.writeVarInt(kind); raw.writeVarInt(3); raw.writeBytes(new byte[]{(byte) 0xac, 2, 0});
                assertThrows(RuntimeException.class, () -> payload(raw, null).decodePackets(connection, inbound));
            } finally { raw.release(); NebConnectionRegistry.markDisabled(connection); }
        }
        var legacy = connection(false);
        var raw = new PacketByteBuf(Unpooled.buffer());
        try {
            delta(raw, new byte[]{(byte) 0xac, 2, 0});
            assertThrows(IllegalArgumentException.class, () -> payload(raw, null).decodePackets(legacy, inbound));
        } finally { raw.release(); NebConnectionRegistry.markDisabled(legacy); }
    }

    @Test void ordinaryThirdNamespaceStillDecodesForGenericLegacyFabricPeers() {
        NamespaceIndexManager.init(List.of(Identifier.of("neb", "fixture"), ExtraPayload.TYPE.id()));
        var connection = connection(false);
        var raw = new PacketByteBuf(Unpooled.buffer());
        try {
            raw.writeVarInt(3); raw.writeVarInt(0); raw.writeVarInt(4); raw.writeInt(42);
            var packets = payload(raw, null).decodePackets(connection, inbound);
            assertEquals(1, packets.size());
            assertEquals(new ExtraPayload(42), ((CustomPayloadS2CPacket) packets.getFirst()).payload());
        } finally {
            raw.release(); NebConnectionRegistry.markDisabled(connection); NamespaceIndexManager.init(List.of());
        }
    }

    @Test void expandedAggregateLimitRejectsCompactDataBeforeVanillaDecoding() {
        var connection = connection(true);
        var raw = new PacketByteBuf(Unpooled.buffer());
        try {
            ordinary(raw, FieldPacketFrames.ENTITY_SYNC, entityBody());
            ordinary(raw, TIME.getPacketType().id(), new byte[1024 * 1024 - 300]);
            for (int i = 0; i < 10; i++) delta(raw, new byte[]{(byte) 0xac, 2, 0});
            assertTrue(raw.readableBytes() < 1024 * 1024);
            var failure = assertThrows(IllegalArgumentException.class, () -> payload(raw, null).decodePackets(connection, inbound));
            assertTrue(failure.getMessage().contains("expanded field aggregate"));
        } finally { raw.release(); NebConnectionRegistry.markDisabled(connection); }
    }

    @Test void reusedConnectionCannotReplayThePreviousSessionsEntityBaseline() {
        var connection = connection(true);
        var full = new PacketByteBuf(Unpooled.buffer());
        var repeat = new PacketByteBuf(Unpooled.buffer());
        try {
            ordinary(full, FieldPacketFrames.ENTITY_SYNC, entityBody());
            assertEquals(List.of(ENTITY), payload(full, null).decodePackets(connection, inbound));
            NebConnectionRegistry.markDisabled(connection);
            NebConnectionRegistry.selectCompact(connection, true);
            NebConnectionRegistry.selectFieldCodec(connection, true);
            delta(repeat, new byte[]{(byte) 0xac, 2, 0});
            assertThrows(IllegalArgumentException.class, () -> payload(repeat, null).decodePackets(connection, inbound));
        } finally {
            full.release(); repeat.release(); NebConnectionRegistry.markDisabled(connection);
        }
    }
}
