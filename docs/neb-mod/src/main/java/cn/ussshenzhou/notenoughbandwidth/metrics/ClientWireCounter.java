package cn.ussshenzhou.notenoughbandwidth.metrics;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Framed game bytes on the client's own socket, at the same boundary as the server plugin's counter
 * (before frame splitting, after length prefixing), with one-second buckets and peaks. tx = upload,
 * rx = download. The meter stays on the Netty event loop; a one-second task publishes snapshots
 * that the render thread reads.
 */
public final class ClientWireCounter extends ChannelDuplexHandler {
    public static final String NAME = "neb-session-traffic";
    private final TrafficMeter meter = new TrafficMeter(System.nanoTime());
    private final long startedMillis = System.currentTimeMillis();
    private volatile TrafficMeter.Snapshot snapshot = TrafficMeter.Snapshot.EMPTY;
    private ScheduledFuture<?> tick;
    private volatile boolean installed;

    /** Installs a fresh counter on a remote connection; memory/local connections are skipped. */
    public static ClientWireCounter install(Channel channel) {
        if (channel == null) return null;
        ClientWireCounter counter = new ClientWireCounter();
        try {
            channel.eventLoop().execute(() -> {
                if (!channel.isActive() || channel.pipeline().get("splitter") == null) return;
                if (channel.pipeline().get(NAME) != null) channel.pipeline().remove(NAME);
                channel.pipeline().addBefore("splitter", NAME, counter);
            });
        } catch (java.util.concurrent.RejectedExecutionException closing) {
            return null; // The connection is already shutting down; nothing to measure.
        }
        return counter;
    }

    @Override public void handlerAdded(ChannelHandlerContext context) {
        installed = true;
        tick = context.executor().scheduleAtFixedRate(this::publish, 1, 1, TimeUnit.SECONDS);
    }

    @Override public void handlerRemoved(ChannelHandlerContext context) {
        if (tick != null) tick.cancel(false);
        publish();
    }

    @Override public void channelInactive(ChannelHandlerContext context) throws Exception {
        publish();
        super.channelInactive(context);
    }

    @Override public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
        if (message instanceof ByteBuf bytes) meter.read(bytes.readableBytes(), System.nanoTime());
        context.fireChannelRead(message);
    }

    @Override public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
        if (message instanceof ByteBuf bytes) meter.write(bytes.readableBytes(), System.nanoTime());
        context.write(message, promise);
    }

    @Override public void flush(ChannelHandlerContext context) throws Exception {
        meter.flush(System.nanoTime());
        context.flush();
    }

    private void publish() {
        snapshot = meter.snapshot(System.nanoTime());
    }

    /** Latest published reading, at most about one second old. */
    public TrafficMeter.Snapshot snapshot() { return snapshot; }
    public long startedMillis() { return startedMillis; }
    /** False for local/singleplayer connections, which have no framed socket to measure. */
    public boolean isInstalled() { return installed; }
}
