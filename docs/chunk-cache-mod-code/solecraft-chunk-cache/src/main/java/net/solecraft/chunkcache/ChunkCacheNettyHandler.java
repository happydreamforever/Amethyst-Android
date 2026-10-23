package net.solecraft.chunkcache;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.Identifier;
import net.solecraft.chunkcache.protocol.CacheProtocol;
import net.solecraft.chunkcache.protocol.CacheProtocol.*;

/** Replaces negotiated cache envelopes with ordinary vanilla chunk packets, in wire order. */
public final class ChunkCacheNettyHandler extends ChannelInboundHandlerAdapter {
    public static final String PIPELINE_NAME = "solecraft-chunk-cache";
    private static final Identifier CHANNEL = Identifier.parse(CacheProtocol.CHANNEL);
    private final Connection connection;
    private final ChunkCacheStore store = SolecraftChunkCacheClient.store();
    private final Map<Long, Entry> acknowledgments = new LinkedHashMap<>();
    private Context context;
    private String dimension;
    private long session;
    private boolean cacheEnabled;
    private boolean ackScheduled;
    private int full, replayed, missed, written;
    private long fullBytes;

    private ChunkCacheNettyHandler(Connection connection) { this.connection = connection; }
    public static void install(Connection connection, Channel channel) {
        ChannelPipeline pipeline = channel.pipeline();
        if (pipeline.get(PIPELINE_NAME) == null && pipeline.get("decoder") != null) {
            pipeline.addAfter("decoder", PIPELINE_NAME, new ChunkCacheNettyHandler(connection));
            System.err.println("[solecraft-chunk-cache] v2 attached");
        }
    }
    @Override public void channelRead(ChannelHandlerContext ctx, Object message) throws Exception {
        if (message instanceof ClientboundLoginPacket login) {
            dimension = login.commonPlayerSpawnInfo().dimension().identifier().toString(); reset();
        } else if (message instanceof ClientboundRespawnPacket respawn) {
            dimension = respawn.commonPlayerSpawnInfo().dimension().identifier().toString(); reset();
        } else if (message instanceof ClientboundCustomPayloadPacket packet
            && packet.payload() instanceof DiscardedPayload payload && CHANNEL.equals(payload.type().id())) {
            handle(ctx, ((SolecraftPayloadData) (Object) payload).solecraft$data()); return;
        } else if (message instanceof ClientboundLevelChunkWithLightPacket chunk && context != null && cacheEnabled) {
            captureVanilla(ctx, chunk);
        }
        ctx.fireChannelRead(message);
    }
    private void captureVanilla(ChannelHandlerContext ctx, ClientboundLevelChunkWithLightPacket chunk) {
        // Chunks sent during negotiation still seed the next login's cache. A server hash match
        // is required before reuse, so a non-canonical re-encoding can only cost a future full send.
        if (!(connection.getPacketListener() instanceof ClientPacketListener listener)) return;
        ByteBuf heap = Unpooled.buffer();
        try {
            ClientboundLevelChunkWithLightPacket.STREAM_CODEC.encode(new RegistryFriendlyByteBuf(heap, listener.registryAccess()), chunk);
            if (heap.readableBytes() > CacheProtocol.MAX_BODY) return;
            byte[] body = new byte[heap.readableBytes()]; heap.readBytes(body);
            persist(ctx, new Entry(chunk.getX(), chunk.getZ(), CacheProtocol.hash(body)), body);
        } catch (RuntimeException failure) {
            System.err.println("[solecraft-chunk-cache] skipped optional vanilla capture: " + failure);
        } finally { heap.release(); }
    }
    private void reset() { context = null; session = 0; cacheEnabled = false; acknowledgments.clear(); }
    private void handle(ChannelHandlerContext ctx, byte[] bytes) {
        Frame frame;
        try { frame = CacheProtocol.decode(bytes); }
        catch (IOException e) { disable(ctx, "unsupported/malformed cache frame"); return; }
        if (frame.type() == CacheProtocol.CONTEXT) {
            try {
                Context next = CacheProtocol.readContext(CacheProtocol.input(frame));
                if (frame.session() == 0 || !Objects.equals(dimension, next.dimension())) throw new IOException("Wrong cache dimension");
                boolean sameSession = context != null && session == frame.session() && context.namespace().equals(next.namespace());
                if (sameSession && !cacheEnabled) { send(ctx, CacheProtocol.DISABLE, session, out -> {}); return; }
                if (!sameSession) acknowledgments.clear();
                context = next; session = frame.session(); cacheEnabled = store.isActive();
                if (!cacheEnabled) { send(ctx, CacheProtocol.DISABLE, session, out -> {}); return; }
                List<Entry> inventory = store.inventory(next.namespace(), next.centerX(), next.centerZ(), next.radius());
                for (int i = 0; i < inventory.size(); i += CacheProtocol.MAX_BATCH) {
                    List<Entry> batch = inventory.subList(i, Math.min(i + CacheProtocol.MAX_BATCH, inventory.size()));
                    send(ctx, CacheProtocol.INVENTORY, session, out -> CacheProtocol.writeEntries(out, batch));
                }
                send(ctx, CacheProtocol.READY, session, out -> {});
                System.err.println("[solecraft-chunk-cache] v2 ready; dimension=" + dimension + " announced=" + inventory.size());
            } catch (IOException | RuntimeException e) { disable(ctx, e.toString()); }
            return;
        }
        if (context == null || session != frame.session()) return; // earlier dimension/connection
        try {
            DataInputStream input = CacheProtocol.input(frame);
            if (frame.type() == CacheProtocol.FULL || frame.type() == CacheProtocol.REFERENCE) {
                Entry entry = CacheProtocol.readEntry(input);
                byte[] body;
                try {
                    if (frame.type() == CacheProtocol.FULL) body = CacheProtocol.readBody(input, entry);
                    else { CacheProtocol.end(input); body = store.read(context.namespace(), entry); }
                    if (body == null) { miss(ctx, entry); return; }
                    ClientboundLevelChunkWithLightPacket chunk = decodeChunk(body, entry);
                    // Preserve normal vanilla processing (including chunk batch accounting and rendering).
                    ctx.fireChannelRead(chunk);
                    if (frame.type() == CacheProtocol.REFERENCE) {
                        replayed++;
                    } else {
                        full++; fullBytes += body.length;
                        if (cacheEnabled) persist(ctx, entry, body);
                    }
                    if ((full + replayed) == 1 || (full + replayed) % 100 == 0) logStats();
                } catch (IOException | RuntimeException e) {
                    store.invalidate(context.namespace(), entry);
                    miss(ctx, entry);
                    // If even fresh server bytes cannot decode, use vanilla rather than retrying envelopes.
                    if (frame.type() == CacheProtocol.FULL) disable(ctx, "full chunk could not decode: " + e);
                }
            } else if (frame.type() == CacheProtocol.DISABLE) {
                CacheProtocol.end(input); cacheEnabled = false; acknowledgments.clear();
            } else throw new IOException("Unexpected server cache message");
        } catch (IOException | RuntimeException e) { disable(ctx, e.toString()); }
    }
    private ClientboundLevelChunkWithLightPacket decodeChunk(byte[] body, Entry entry) throws IOException {
        if (!(connection.getPacketListener() instanceof ClientPacketListener listener)) throw new IOException("Play registries unavailable");
        ByteBuf heap = Unpooled.wrappedBuffer(body);
        try {
            RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(heap, listener.registryAccess());
            ClientboundLevelChunkWithLightPacket chunk = ClientboundLevelChunkWithLightPacket.STREAM_CODEC.decode(buffer);
            if (buffer.isReadable() || chunk.getX() != entry.x() || chunk.getZ() != entry.z()) throw new IOException("Wrong cached chunk coordinates/length");
            return chunk;
        } finally { heap.release(); }
    }
    private void persist(ChannelHandlerContext ctx, Entry entry, byte[] body) {
        long writeSession = session; String namespace = context.namespace();
        store.write(namespace, entry, body).thenAccept(saved -> {
            if (!saved) return;
            ctx.executor().execute(() -> {
                if (!ctx.channel().isActive() || session != writeSession || !cacheEnabled) return;
                written++; acknowledgments.put(entry.position(), entry);
                if (acknowledgments.size() >= CacheProtocol.MAX_BATCH) flushAcknowledgments(ctx);
                else if (!ackScheduled) {
                    ackScheduled = true;
                    ctx.executor().schedule(() -> { ackScheduled = false; flushAcknowledgments(ctx); }, 100, TimeUnit.MILLISECONDS);
                }
            });
        });
    }
    private void flushAcknowledgments(ChannelHandlerContext ctx) {
        if (!cacheEnabled || acknowledgments.isEmpty() || !ctx.channel().isActive()) return;
        List<Entry> entries = new ArrayList<>(acknowledgments.values()); acknowledgments.clear();
        for (int i = 0; i < entries.size(); i += CacheProtocol.MAX_BATCH) {
            List<Entry> batch = entries.subList(i, Math.min(i + CacheProtocol.MAX_BATCH, entries.size()));
            send(ctx, CacheProtocol.ACK, session, out -> CacheProtocol.writeEntries(out, batch));
        }
    }
    private void miss(ChannelHandlerContext ctx, Entry entry) {
        missed++;
        send(ctx, CacheProtocol.MISS, session, out -> CacheProtocol.writeEntries(out, List.of(entry)));
        if (missed == 1 || missed % 50 == 0) logStats();
    }
    private void disable(ChannelHandlerContext ctx, String reason) {
        cacheEnabled = false; acknowledgments.clear();
        if (session != 0) send(ctx, CacheProtocol.DISABLE, session, out -> {});
        System.err.println("[solecraft-chunk-cache] using vanilla downloads: " + reason);
    }
    private void send(ChannelHandlerContext ctx, int type, long id, CacheProtocol.Writer writer) {
        if (!ctx.channel().isActive()) return;
        DiscardedPayload payload = new DiscardedPayload(CHANNEL);
        ((SolecraftPayloadData) (Object) payload).solecraft$setData(CacheProtocol.frame(type, id, writer));
        connection.send(new ServerboundCustomPayloadPacket(payload));
    }
    private void logStats() {
        System.err.println("[solecraft-chunk-cache] full=" + full + " replayed=" + replayed + " misses=" + missed
            + " saved=" + written + " full-body-bytes=" + fullBytes + " disk-bytes=" + store.diskBytes());
    }
    @Override public void channelInactive(ChannelHandlerContext ctx) throws Exception { logStats(); reset(); super.channelInactive(ctx); }
}
