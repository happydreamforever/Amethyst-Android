package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.config.NebConfig;
import cn.ussshenzhou.notenoughbandwidth.aggregation.AggregationManager;
import cn.ussshenzhou.notenoughbandwidth.aggregation.PacketAggregationPacket;
import cn.ussshenzhou.notenoughbandwidth.chunkcache.ChunkCacheManager;
import cn.ussshenzhou.notenoughbandwidth.mixin.ClientPlayNetworkHandlerInvoker;
import cn.ussshenzhou.notenoughbandwidth.stat.SimpleStatManager;
import cn.ussshenzhou.notenoughbandwidth.stat.SystemTrafficMonitor;
import cn.ussshenzhou.notenoughbandwidth.zstd.DictionaryManager;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.command.DefaultPermissions;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.packet.s2c.play.ChunkData;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.LightData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.BitSet;

import static cn.ussshenzhou.notenoughbandwidth.stat.SimpleStatManager.LOCAL;

public class ModNetworking {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-Network");

    public static void registerCommon() {
        PayloadTypeRegistry.playS2C().register(PaperHandshakePayload.TYPE, PaperHandshakePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(PaperHandshakePayload.TYPE, PaperHandshakePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ChunkCacheUpdatePayload.TYPE, ChunkCacheUpdatePayload.CODEC);
        // Register payload types
        PayloadTypeRegistry.playS2C().register(PacketAggregationPacket.TYPE, PacketAggregationPacket.CODEC);
        PayloadTypeRegistry.playC2S().register(PacketAggregationPacket.TYPE, PacketAggregationPacket.CODEC);
        PayloadTypeRegistry.playS2C().register(PacketAggregationPacket.COMPACT_TYPE, PacketAggregationPacket.COMPACT_CODEC);
        PayloadTypeRegistry.playC2S().register(PacketAggregationPacket.COMPACT_TYPE, PacketAggregationPacket.COMPACT_CODEC);
        PayloadTypeRegistry.playC2S().register(StatQueryPayload.TYPE, StatQueryPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(StatRespondPayload.TYPE, StatRespondPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(NebAckPayload.TYPE, NebAckPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ChunkCacheManifestPayload.TYPE, ChunkCacheManifestPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ChunkRequestPayload.TYPE, ChunkRequestPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ChunkHashPayload.TYPE, ChunkHashPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ChunkCodecPayload.TYPE, ChunkCodecPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(LightBatchPayload.TYPE, LightBatchPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BlockBatchPayload.TYPE, BlockBatchPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(LightRequestPayload.TYPE, LightRequestPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BaselineHelloPayload.TYPE, BaselineHelloPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BaselineDisputePayload.TYPE, BaselineDisputePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(BaselineReadyPayload.TYPE, BaselineReadyPayload.CODEC);

        // Server-side handlers
        ServerPlayNetworking.registerGlobalReceiver(PacketAggregationPacket.TYPE, (payload, context) -> {
            payload.handle(context.player().networkHandler.connection);
        });
        ServerPlayNetworking.registerGlobalReceiver(PacketAggregationPacket.COMPACT_TYPE, (payload, context) -> {
            payload.handle(context.player().networkHandler.connection);
        });

        // Client confirmed NEB presence: enable compression path for this connection
        ServerPlayNetworking.registerGlobalReceiver(NebAckPayload.TYPE, (payload, context) -> {
            var connection = context.player().networkHandler.connection;
            NebConnectionRegistry.markEnabled(connection);
            AggregationManager.init();
            LOGGER.info("NEB ack received from {}, compression path enabled",
                    context.player().getName().getString());
        });

        // Client uploads its bloom filter; store it for chunk-send optimization.
        ServerPlayNetworking.registerGlobalReceiver(ChunkCacheManifestPayload.TYPE, (payload, context) -> {
            var connection = context.player().networkHandler.connection;
            if (payload.bloomFilterBytes() != null && payload.bloomFilterBytes().length > 0) {
                ChunkCacheManager.setServerBloomFilter(connection, payload.bloomFilterBytes());
                LOGGER.info("Received chunk cache manifest from {} ({} bytes)",
                        context.player().getName().getString(), payload.bloomFilterBytes().length);
            }
        });

        // Client didn't have the chunk despite bloom-filter hit; resend full data.
        ServerPlayNetworking.registerGlobalReceiver(ChunkRequestPayload.TYPE, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            ServerWorld world = player.getEntityWorld();
            ChunkPos pos = new ChunkPos(payload.chunkX(), payload.chunkZ());
            world.getServer().execute(() -> {
                var chunk = world.getChunkManager().getWorldChunk(pos.x, pos.z);
                if (chunk != null) {
                    BitSet lightMask = NebConfig.get().advanced.lightStripEnabled ? new BitSet() : null;
                    player.networkHandler.sendPacket(
                            new ChunkDataS2CPacket(chunk, world.getLightingProvider(), lightMask, lightMask));
                    LOGGER.debug("Resent chunk ({},{}) after cache miss for {}",
                            pos.x, pos.z, player.getName().getString());
                } else {
                    // Chunk was unloaded between the bloom-filter hit and the client's cache-miss request.
                    // The server's ChunkDataSender will re-send it normally when the chunk reloads.
                    LOGGER.warn("Could not resend chunk ({},{}) for {}: chunk not loaded",
                            pos.x, pos.z, player.getName().getString());
                }
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(StatQueryPayload.TYPE, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            if (player.getPermissions().hasPermission(DefaultPermissions.GAMEMASTERS)) {
                ServerPlayNetworking.send(player, new StatRespondPayload(
                        LOCAL.inboundBytesBaked().get(),
                        LOCAL.inboundBytesRaw().get(),
                        LOCAL.outboundBytesBaked().get(),
                        LOCAL.outboundBytesRaw().get(),
                        LOCAL.inboundSpeedBaked().averageIn1s(),
                        LOCAL.inboundSpeedRaw().averageIn1s(),
                        LOCAL.outboundSpeedBaked().averageIn1s(),
                        LOCAL.outboundSpeedRaw().averageIn1s(),
                        DictionaryManager.getDictSize(),
                        DictionaryManager.getSampleCount(),
                        DictionaryManager.getSampleThreshold(),
                        SimpleStatManager.chunkCacheHits.get(),
                        SimpleStatManager.chunkCacheMisses.get(),
                        SimpleStatManager.chunkCacheSavedBytes.get(),
                        SystemTrafficMonitor.getInboundBytesPerSec(),
                        SystemTrafficMonitor.getOutboundBytesPerSec()
                ));
            }
        });
    }

    public static void registerClient() {
        ClientPlayNetworking.registerGlobalReceiver(PacketAggregationPacket.TYPE, (payload, context) -> {
            payload.handle(context.player().networkHandler.connection);
        });
        ClientPlayNetworking.registerGlobalReceiver(PacketAggregationPacket.COMPACT_TYPE, (payload, context) -> {
            payload.handle(context.player().networkHandler.connection);
        });

        ClientPlayNetworking.registerGlobalReceiver(PaperHandshakePayload.TYPE, (payload, context) -> {
            if (!payload.supportedOffer()) return;
            var connection = context.player().networkHandler.connection;
            if (NebConnectionRegistry.isEnabled(connection)) return;
            ClientSessionLog.offer(connection, payload.serverId(), payload.version());
            try {
                byte[] probe = {1,2,3,4};
                byte[] roundTrip = com.github.luben.zstd.Zstd.decompress(com.github.luben.zstd.Zstd.compress(probe), probe.length);
                if (!java.util.Arrays.equals(probe, roundTrip)) throw new IllegalStateException("Zstd self-test failed");
                ChunkCacheManager.setPaperConnection(true);
                if (!payload.serverId().isEmpty()) ChunkCacheManager.onClientConnect(payload.serverId());
                NebConnectionRegistry.selectCompact(connection, payload.version() >= 2);
                NebConnectionRegistry.selectFieldCodec(connection, payload.version() == 3);
                // The server lists this channel (before its handshake) when it reads compact movement frames.
                NebConnectionRegistry.selectMoveCodec(connection, payload.version() == 3
                    && ClientPlayNetworking.canSend(EarlyTransportCapability.MOVE_CHANNEL));
                ClientPlayNetworking.send(new PaperHandshakePayload(payload.version(), payload.nonce(), true));
                ClientSessionLog.handshakeReply(connection);
            } catch (RuntimeException | LinkageError unavailable) {
                ClientSessionLog.nativeUnavailable(connection);
                LOGGER.warn("NEB native compression unavailable; using ordinary packets", unavailable);
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(ChunkHashPayload.TYPE, (payload, context) -> {
            byte[] cached = ChunkCacheManager.getClientCachedChunk(payload.contentHash());
            if (cached == null) {
                ClientSessionLog.cacheMiss();
                ClientPlayNetworking.send(new ChunkRequestPayload(payload.chunkX(), payload.chunkZ())); return;
            }
            var heap = Unpooled.buffer(cached.length + 8);
            try {
                var input = new RegistryByteBuf(heap, context.player().networkHandler.getRegistryManager());
                input.writeInt(payload.chunkX()); input.writeInt(payload.chunkZ()); input.writeBytes(cached);
                var chunk = ChunkDataS2CPacket.CODEC.decode(input);
                if (input.isReadable()) throw new IllegalArgumentException("Trailing cache snapshot bytes");
                // Use the normal vanilla handler now, preserving order, lighting and chunk-batch accounting.
                ClientSessionLog.replay(() -> chunk.apply(context.player().networkHandler));
                ClientSessionLog.cacheHit();
                SimpleStatManager.inRaw(cached.length);
            } catch (RuntimeException failure) {
                ClientSessionLog.cacheMiss();
                ChunkCacheManager.deleteClientCachedChunk(payload.contentHash());
                ClientPlayNetworking.send(new ChunkRequestPayload(payload.chunkX(), payload.chunkZ()));
                LOGGER.warn("Invalid cached chunk; requested current server snapshot", failure);
            } finally { heap.release(); }
        });

        ClientPlayNetworking.registerGlobalReceiver(BaselineHelloPayload.TYPE, (payload, context) -> {
            if (cn.ussshenzhou.notenoughbandwidth.config.NebConfig.get().transport.baseline)
                cn.ussshenzhou.notenoughbandwidth.genspike.BaselineClient.onHello(payload.seed(), payload.structures(), payload.sendDistance(), payload.random());
        });

        ClientPlayNetworking.registerGlobalReceiver(BaselineDisputePayload.TYPE, (payload, context) ->
            cn.ussshenzhou.notenoughbandwidth.genspike.BaselineClient.onDispute(payload.regionX(), payload.regionZ()));

        ClientPlayNetworking.registerGlobalReceiver(LightBatchPayload.TYPE, (payload, context) -> {
            java.util.List<cn.ussshenzhou.notenoughbandwidth.chunkcodec.LightFrame.Entry> entries;
            try {
                entries = cn.ussshenzhou.notenoughbandwidth.chunkcache.LightStore.read(payload.frame());
            } catch (RuntimeException failure) {
                LOGGER.warn("Could not rebuild light updates; requesting their chunks: {}", failure.toString());
                try {
                    for (int[] chunk : cn.ussshenzhou.notenoughbandwidth.chunkcodec.LightFrame.positions(payload.frame()))
                        ClientPlayNetworking.send(new LightRequestPayload(chunk[0], chunk[1]));
                } catch (RuntimeException unreadable) {
                    LOGGER.warn("Unreadable light batch: {}", unreadable.toString());
                }
                return;
            }
            for (var entry : entries) {
                var heap = Unpooled.buffer(4096);
                try {
                    var input = new net.minecraft.network.PacketByteBuf(heap);
                    input.writeVarInt(entry.x());
                    input.writeVarInt(entry.z());
                    input.writeBytes(cn.ussshenzhou.notenoughbandwidth.chunkcodec.LightFrame.writeVanilla(entry.update()));
                    // The vanilla handler gets the complete update the server would have sent.
                    var update = net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket.CODEC.decode(input);
                    ClientSessionLog.replay(() -> update.apply(context.player().networkHandler));
                } catch (RuntimeException failure) {
                    LOGGER.warn("Could not apply a light update for chunk ({}, {}); requesting the chunk: {}", entry.x(), entry.z(), failure.toString());
                    ClientPlayNetworking.send(new LightRequestPayload(entry.x(), entry.z()));
                } finally { heap.release(); }
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(BlockBatchPayload.TYPE, (payload, context) -> {
            var world = context.client().world;
            if (world == null) return;
            try {
                // What the vanilla handlers of the single update packets do with each block.
                cn.ussshenzhou.notenoughbandwidth.chunkcodec.BlockBatch.read(payload.frame(), (x, y, z, place, state) ->
                    world.handleBlockUpdate(new net.minecraft.util.math.BlockPos(x * 16 + (place >> 8), y * 16 + (place & 15),
                        z * 16 + (place >> 4 & 15)), net.minecraft.block.Block.getStateFromRawId(state), 19));
            } catch (IllegalArgumentException damaged) {
                LOGGER.warn("Unreadable block batch: {}", damaged.toString());
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(ChunkCodecPayload.TYPE, (payload, context) -> {
            if (payload.packet() == null) {
                // Decoding already logged the reason; the server sends the chunk again, without prediction.
                ClientSessionLog.chunkCodecFailed();
                ClientPlayNetworking.send(new ChunkRequestPayload(payload.chunkX(), payload.chunkZ()));
                return;
            }
            ClientSessionLog.chunkCodec(payload.body().length);
            SimpleStatManager.inRaw(payload.body().length);
            // The vanilla handler gets the exact packet it would have decoded itself.
            ClientSessionLog.replay(() -> payload.packet().apply(context.player().networkHandler));
            // Replays never re-cache, so save the rebuilt body here: the next visit is then a cache reference.
            cn.ussshenzhou.notenoughbandwidth.chunkcache.ChunkCacheWriter.save(payload.body());
        });

        ClientPlayNetworking.registerGlobalReceiver(StatRespondPayload.TYPE, (payload, context) -> {
            SimpleStatManager.inboundBytesBakedServer = payload.inboundBytesBaked();
            SimpleStatManager.inboundBytesRawServer = payload.inboundBytesRaw();
            SimpleStatManager.outboundBytesBakedServer = payload.outboundBytesBaked();
            SimpleStatManager.outboundBytesRawServer = payload.outboundBytesRaw();
            SimpleStatManager.inboundSpeedBakedServer = payload.inboundSpeedBaked();
            SimpleStatManager.inboundSpeedRawServer = payload.inboundSpeedRaw();
            SimpleStatManager.outboundSpeedBakedServer = payload.outboundSpeedBaked();
            SimpleStatManager.outboundSpeedRawServer = payload.outboundSpeedRaw();
            SimpleStatManager.dictSizeServer = payload.dictSize();
            SimpleStatManager.dictSampleCountServer = payload.dictSampleCount();
            SimpleStatManager.dictSampleThresholdServer = payload.dictSampleThreshold();
            SimpleStatManager.chunkCacheHitsServer = payload.chunkCacheHits();
            SimpleStatManager.chunkCacheMissesServer = payload.chunkCacheMisses();
            SimpleStatManager.chunkCacheSavedBytesServer = payload.chunkCacheSavedBytes();
            SimpleStatManager.nicInboundSpeedServer = payload.nicInboundSpeed();
            SimpleStatManager.nicOutboundSpeedServer = payload.nicOutboundSpeed();
        });
    }
}
