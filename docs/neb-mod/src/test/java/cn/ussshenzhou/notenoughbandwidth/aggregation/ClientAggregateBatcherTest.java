package cn.ussshenzhou.notenoughbandwidth.aggregation;

import static org.junit.jupiter.api.Assertions.*;

import cn.ussshenzhou.notenoughbandwidth.NotEnoughBandwidthConfig;
import cn.ussshenzhou.notenoughbandwidth.config.ConfigHelper;
import cn.ussshenzhou.notenoughbandwidth.indextype.NamespaceIndexManager;
import cn.ussshenzhou.notenoughbandwidth.zstd.Context;
import io.netty.buffer.Unpooled;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.RenameItemC2SPacket;
import net.minecraft.network.state.NetworkState;
import net.minecraft.network.state.NetworkStateBuilder;
import net.minecraft.network.NetworkPhase;
import net.minecraft.network.listener.ServerPlayPacketListener;
import net.minecraft.util.Unit;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.util.Identifier;
import net.solecraft.neb.wire.NebCompression;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ClientAggregateBatcherTest {
    private static NetworkState<?> protocol;

    @BeforeAll static void setup() throws Exception {
        var field = ConfigHelper.class.getDeclaredField("CACHE"); field.setAccessible(true);
        ((Map) field.get(null)).put(NotEnoughBandwidthConfig.class, new NotEnoughBandwidthConfig());
        NamespaceIndexManager.init(List.of());
        // Actual vanilla dispatcher and packet codecs, without bootstrapping a whole game world.
        var builder = new NetworkStateBuilder<ServerPlayPacketListener, RegistryByteBuf, Unit>(NetworkPhase.PLAY, NetworkSide.SERVERBOUND);
        builder.add(new PlayerMoveC2SPacket.PositionAndOnGround(0, 0, 0, true, false).getPacketType(), PlayerMoveC2SPacket.PositionAndOnGround.CODEC);
        builder.add(new RenameItemC2SPacket("").getPacketType(), RenameItemC2SPacket.CODEC);
        protocol = builder.buildFactory(Unit.INSTANCE).bind(buf -> new RegistryByteBuf(buf, DynamicRegistryManager.EMPTY));
    }

    private static AggregatedEncodePacket prepare(Packet<?> packet) {
        return new AggregatedEncodePacket(packet, packet.getPacketType().id()).prepare(protocol);
    }

    @Test void actualVanillaMovementCodecIsPreservedAndPacketCountIsBounded() {
        List<AggregatedEncodePacket> packets = new ArrayList<>();
        for (int i = 0; i < 300; i++) packets.add(prepare(new PlayerMoveC2SPacket.PositionAndOnGround(i + .25, 64, -i, true, false)));
        var batches = ClientAggregateBatcher.split(packets);
        assertEquals(List.of(128, 128, 44), batches.stream().map(batch -> batch.packets().size()).toList());
        assertEquals(packets, batches.stream().flatMap(batch -> batch.packets().stream()).toList());
        for (var packet : packets) {
            var raw = new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
            try {
                assertTrue(packet.writePreparedFrame(raw));
                raw.readVarInt(); raw.readVarInt();
                assertEquals(raw.readVarInt(), raw.readableBytes());
                var move = PlayerMoveC2SPacket.PositionAndOnGround.CODEC.decode(raw);
                var original = (PlayerMoveC2SPacket.PositionAndOnGround) packet.originalPacket();
                assertEquals(original.getX(0), move.getX(0));
                assertEquals(original.getY(0), move.getY(0));
                assertEquals(original.getZ(0), move.getZ(0));
                assertFalse(raw.isReadable());
            } finally { raw.release(); }
        }
    }

    @Test void actualSerializedByteBudgetSplitsIncompressibleBodiesBeforeStatefulCompression() {
        Random random = new Random(423);
        List<AggregatedEncodePacket> packets = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            StringBuilder text = new StringBuilder();
            for (int j = 0; j < 3500; j++) text.append((char) ('!' + random.nextInt(90)));
            packets.add(prepare(new RenameItemC2SPacket(text.toString())));
        }
        var batches = ClientAggregateBatcher.split(packets);
        assertTrue(batches.size() > 1);
        assertEquals(packets, batches.stream().flatMap(batch -> batch.packets().stream()).toList());
        try (Context client = new Context(null); NebCompression paper = new NebCompression()) {
            for (var batch : batches) {
                assertFalse(batch.ordinary());
                var raw = Unpooled.buffer();
                try {
                    batch.packets().forEach(packet -> packet.writePreparedFrame(raw));
                    assertTrue(raw.readableBytes() <= 16384);
                    byte[] original = new byte[raw.readableBytes()]; raw.readBytes(original);
                    ByteBuffer input = ByteBuffer.allocateDirect(original.length); input.put(original).flip();
                    ByteBuffer encoded = client.compress(input); byte[] wire = new byte[encoded.remaining()]; encoded.get(wire);
                    assertTrue(wire.length + 4 < 32767, "ordinary Paper C2S payload budget");
                    assertArrayEquals(original, paper.decompress(wire, original.length));
                } finally { raw.release(); }
            }
        }
    }

    @Test void oversizedOriginalAndUnpreparedFallbackRetainOrdering() {
        var before = prepare(new RenameItemC2SPacket("before"));
        var large = prepare(new RenameItemC2SPacket("x".repeat(20000)));
        var after = prepare(new RenameItemC2SPacket("after"));
        var batches = ClientAggregateBatcher.split(List.of(before, large, after));
        assertEquals(List.of(false, true, false), batches.stream().map(ClientAggregateBatcher.Batch::ordinary).toList());
        assertSame(large.originalPacket(), batches.get(1).packets().getFirst().originalPacket());
        assertEquals(List.of(before, large, after), batches.stream().flatMap(batch -> batch.packets().stream()).toList());
        var unprepared = new AggregatedEncodePacket(large.originalPacket(), Identifier.ofVanilla("rename_item"));
        assertTrue(ClientAggregateBatcher.split(List.of(unprepared)).getFirst().ordinary());
    }

    @Test void ordinarySendBypassIsScopedAndRestoredEvenWhenSendingFails() {
        Packet<?> original = new RenameItemC2SPacket("original");
        ClientConnection connection = new ClientConnection(NetworkSide.CLIENTBOUND) {
            @Override public void send(Packet<?> packet) {
                assertSame(original, packet);
                assertTrue(AggregationManager.isOrdinarySend());
                throw new IllegalStateException("test send failure");
            }
        };
        assertThrows(IllegalStateException.class, () -> AggregationManager.sendOrdinary(connection, original));
        assertFalse(AggregationManager.isOrdinarySend());
    }
}
