package net.solecraft.chunkcache;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.resources.Identifier;

/**
 * Sits just after the vanilla packet decoder and does three things:
 *
 * 1. Sniffs {@link ClientboundLoginPacket}/{@link ClientboundRespawnPacket} to
 *    learn the current dimension on this very thread (no cross-thread race
 *    with chunk packets that follow), then announces the hashes of everything
 *    cached for that dimension on the "solecraft:chunk_announce" channel.
 * 2. Captures every {@link ClientboundLevelChunkWithLightPacket} by
 *    re-serializing its body (byte-identical to the server's write) and saving
 *    it through {@link ChunkCacheStore}.
 * 3. Consumes "solecraft:chunk_ref" reference packets, decodes the cached
 *    bodies back into real chunk packets and fires them down the pipeline. A
 *    reference whose cache file is gone/corrupt becomes a "solecraft:chunk_miss"
 *    request and the server resends the chunk in full.
 *
 * Inactive by construction when no remote socket address exists, and on
 * vanilla servers (references never arrive).
 */
public final class ChunkCacheNettyHandler extends ChannelInboundHandlerAdapter {
    public static final String PIPELINE_NAME = "solecraft-chunk-cache";
    private static final Identifier ANNOUNCE_CHANNEL = Identifier.parse("solecraft:chunk_announce");
    private static final Identifier REFERENCE_CHANNEL = Identifier.parse("solecraft:chunk_ref");
    private static final Identifier MISS_CHANNEL = Identifier.parse("solecraft:chunk_miss");
    private static final int MAX_REFS_PER_PACKET = 512;
    private static boolean installWarned;

    private final Connection connection;
    private final ChunkCacheStore store = SolecraftChunkCacheClient.store();
    /** dimension we are receiving chunks for; set on this netty thread from login/respawn packets */
    private volatile String dimension;
    private String serverKey;
    // diagnostics: each silent no-op path explains itself once per connection
    private int captured;
    private boolean warnedServerKey;
    private boolean warnedDimension;
    private boolean warnedRegistry;
    private boolean warnedEncode;

    private ChunkCacheNettyHandler(Connection connection) {
        this.connection = connection;
    }

    /** Idempotent; called from the ConnectionMixin on every protocol/listener setup. */
    public static void install(Connection connection, Channel channel) {
        ChannelPipeline pipeline = channel.pipeline();
        if (pipeline.get(PIPELINE_NAME) != null) {
            return;
        }
        try {
            pipeline.addAfter("decoder", PIPELINE_NAME, new ChunkCacheNettyHandler(connection));
            System.err.println("[solecraft-chunk-cache] attached after decoder; pipeline=" + pipeline.names());
        } catch (Exception e) {
            if (!installWarned) {
                installWarned = true;
                System.err.println("[solecraft-chunk-cache] could not attach to pipeline (no decoder?): " + e);
            }
        }
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof ClientboundLoginPacket login) {
            this.serverKey = currentServerKey();
            this.dimension = login.commonPlayerSpawnInfo().dimension().identifier().toString();
            System.err.println("[solecraft-chunk-cache] login: server=" + this.serverKey + " dim=" + this.dimension + " store=" + this.store.isActive());
            this.announce();
        } else if (msg instanceof ClientboundRespawnPacket respawn) {
            this.dimension = respawn.commonPlayerSpawnInfo().dimension().identifier().toString();
            this.announce();
        } else if (msg instanceof ClientboundCustomPayloadPacket payloadPacket
            && payloadPacket.payload() instanceof DiscardedPayload payload
            && REFERENCE_CHANNEL.equals(payload.type().id())) {
            this.handleReference(ctx, ((SolecraftPayloadData) (Object) payload).solecraft$data());
            return; // swallowed; replaced by replayed chunk packets
        } else if (msg instanceof ClientboundLevelChunkWithLightPacket chunk) {
            this.capture(chunk);
        }
        ctx.fireChannelRead(msg);
    }

    // ---- announce -----------------------------------------------------------

    private void announce() {
        if (this.serverKey == null || !this.store.isActive()) {
            return; // singleplayer/LAN or store broken - behave like vanilla
        }
        List<byte[]> payloads = this.store.announcePayloads(this.serverKey, this.dimension);
        for (byte[] payload : payloads) {
            this.connection.send(new ServerboundCustomPayloadPacket(payload(ANNOUNCE_CHANNEL, payload)));
        }
        if (!payloads.isEmpty()) {
            System.err.println("[solecraft-chunk-cache] announced " + countEntries(payloads) + " cached chunks for " + this.dimension);
        }
    }

    private static int countEntries(List<byte[]> payloads) {
        // cheap: payload is UTF dim + VarInt count; count is derivable but just sum batch sizes lazily
        int total = 0;
        for (byte[] payload : payloads) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(payload));
            buf.readUtf(256);
            total += buf.readVarInt();
        }
        return total;
    }

    private String currentServerKey() {
        // Minecraft.getCurrentServer() is render-thread state that is still null
        // when the login packet arrives on the netty thread (observed live); the
        // socket endpoint is stable from channelActive onward and makes a
        // deterministic key: "/100.99.99.21:25565" -> "100.99.99.21:25565"
        java.net.SocketAddress address = this.connection.getRemoteAddress();
        if (address == null) {
            return null;
        }
        String key = address.toString();
        if (key.startsWith("/")) {
            key = key.substring(1);
        }
        return key.isEmpty() ? null : key.toLowerCase(Locale.ROOT);
    }

    /** Builds a DiscardedPayload that actually carries bytes (see DiscardedPayloadMixin). */
    private static DiscardedPayload payload(Identifier channel, byte[] data) {
        DiscardedPayload payload = new DiscardedPayload(channel);
        ((SolecraftPayloadData) (Object) payload).solecraft$setData(data);
        return payload;
    }

    // ---- capture ------------------------------------------------------------

    private void capture(ClientboundLevelChunkWithLightPacket packet) {
        if (this.serverKey == null) {
            if (!this.warnedServerKey) {
                this.warnedServerKey = true;
                System.err.println("[solecraft-chunk-cache] capture skipped: no server key");
            }
            return;
        }
        if (this.dimension == null) {
            if (!this.warnedDimension) {
                this.warnedDimension = true;
                System.err.println("[solecraft-chunk-cache] capture skipped: no dimension yet");
            }
            return;
        }
        if (!this.store.isActive()) {
            return;
        }
        RegistryAccess registryAccess = this.registryAccess();
        if (registryAccess == null) {
            if (!this.warnedRegistry) {
                this.warnedRegistry = true;
                System.err.println("[solecraft-chunk-cache] capture skipped: play listener not ready");
            }
            return;
        }
        ByteBuf heap = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(heap, registryAccess);
            ClientboundLevelChunkWithLightPacket.STREAM_CODEC.encode(buf, packet);
            byte[] bytes = new byte[heap.readableBytes()];
            heap.getBytes(0, bytes);
            this.store.write(this.serverKey, this.dimension, packet.getX(), packet.getZ(), ChunkCacheStore.fnv(bytes), bytes);
            this.captured++;
            if (this.captured == 1 || this.captured % 50 == 0) {
                System.err.println("[solecraft-chunk-cache] captured " + this.captured + " chunks (last " + packet.getX() + "," + packet.getZ() + ")");
            }
        } catch (Throwable t) {
            if (!this.warnedEncode) {
                this.warnedEncode = true;
                System.err.println("[solecraft-chunk-cache] capture failed:");
                t.printStackTrace();
            }
            // never let caching break the actual packet flow
        } finally {
            heap.release();
        }
    }

    // ---- reference replay ---------------------------------------------------

    private void handleReference(ChannelHandlerContext ctx, byte[] data) {
        List<ClientboundLevelChunkWithLightPacket> replayed = new ArrayList<>();
        List<int[]> misses = new ArrayList<>();
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
            int count = buf.readVarInt();
            for (int i = 0; i < count && i < MAX_REFS_PER_PACKET; i++) {
                int x = buf.readInt();
                int z = buf.readInt();
                byte[] cached = this.store.read(this.serverKey, this.dimension, x, z);
                if (cached == null) {
                    misses.add(new int[]{x, z});
                    continue;
                }
                RegistryAccess registryAccess = this.registryAccess();
                if (registryAccess == null) {
                    misses.add(new int[]{x, z});
                    continue;
                }
                RegistryFriendlyByteBuf cachedBuf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(cached), registryAccess);
                replayed.add(ClientboundLevelChunkWithLightPacket.STREAM_CODEC.decode(cachedBuf));
            }
        } catch (Throwable t) {
            System.err.println("[solecraft-chunk-cache] bad reference packet, dropping it: " + t);
            return; // connection continues; the affected chunks were lost - next login re-caches
        }
        if (!misses.isEmpty()) {
            this.sendMiss(misses);
        }
        for (ClientboundLevelChunkWithLightPacket packet : replayed) {
            ctx.fireChannelRead(packet);
        }
    }

    private void sendMiss(List<int[]> misses) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(misses.size());
        for (int[] miss : misses) {
            buf.writeInt(miss[0]);
            buf.writeInt(miss[1]);
        }
        byte[] data = new byte[buf.readableBytes()];
        buf.readBytes(data);
        buf.release();
        this.connection.send(new ServerboundCustomPayloadPacket(payload(MISS_CHANNEL, data)));
        System.err.println("[solecraft-chunk-cache] " + misses.size() + " cache misses reported");
    }

    /**
     * Registries synced during configuration, held by the play listener. The
     * packetListener field is volatile so this read from the netty thread is
     * safe; null just means "not in play yet", callers degrade gracefully.
     */
    private RegistryAccess registryAccess() {
        if (this.connection.getPacketListener() instanceof ClientPacketListener listener) {
            try {
                return listener.registryAccess();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
}
