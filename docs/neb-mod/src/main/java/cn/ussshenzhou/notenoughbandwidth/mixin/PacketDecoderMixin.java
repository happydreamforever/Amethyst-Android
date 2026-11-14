package cn.ussshenzhou.notenoughbandwidth.mixin;

import cn.ussshenzhou.notenoughbandwidth.aggregation.PacketAggregationPacket;
import cn.ussshenzhou.notenoughbandwidth.stat.PacketTypeStatManager;
import cn.ussshenzhou.notenoughbandwidth.stat.SimpleStatManager;
import cn.ussshenzhou.notenoughbandwidth.util.PacketUtil;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.handler.DecoderHandler;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.state.NetworkState;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(DecoderHandler.class)
public abstract class PacketDecoderMixin {

    @Shadow @Final NetworkState<?> state;

    @Unique
    private int neb$capturedSize;
    @Unique private int neb$capturedStart;

    @Inject(method = "decode(Lio/netty/channel/ChannelHandlerContext;Lio/netty/buffer/ByteBuf;Ljava/util/List;)V",
            at = @At("HEAD"))
    private void nebCaptureSize(ChannelHandlerContext ctx, ByteBuf input, List<Object> out, CallbackInfo ci) {
        neb$capturedSize = input.readableBytes();
        neb$capturedStart = input.readerIndex();
    }

    @Inject(method = "decode(Lio/netty/channel/ChannelHandlerContext;Lio/netty/buffer/ByteBuf;Ljava/util/List;)V",
            at = @At("TAIL"))
    private void nebRecordIn(ChannelHandlerContext ctx, ByteBuf input, List<Object> out, CallbackInfo ci) {
        if (out.isEmpty()) return;
        var last = out.getLast();
        if (last instanceof Packet<?> packet) {
            var decodedPayload = PacketUtil.getTruePacket(packet);
            if (decodedPayload instanceof cn.ussshenzhou.notenoughbandwidth.network.PaperHandshakePayload
                || decodedPayload instanceof cn.ussshenzhou.notenoughbandwidth.network.IndexSyncPayload) {
                var connection = ctx.pipeline().get(net.minecraft.network.ClientConnection.class);
                if (connection != null) cn.ussshenzhou.notenoughbandwidth.network.ClientSessionLog.controlDecoded(connection,
                    decodedPayload instanceof cn.ussshenzhou.notenoughbandwidth.network.PaperHandshakePayload ? "handshake" : "index");
            }
            int consumed = neb$capturedSize - input.readableBytes();
            cn.ussshenzhou.notenoughbandwidth.recording.PacketRecording.client(ctx.channel(), "ordinary_frame_with_id", "s2c", "vanilla_or_neb_wrapper", input.slice(neb$capturedStart, consumed));
            if (packet instanceof net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket chunk) {
                cn.ussshenzhou.notenoughbandwidth.chunkcache.ExactChunkSnapshots.captureOrdinary(
                    chunk, input, neb$capturedStart, input.readerIndex());
            }
            SimpleStatManager.inBaked(consumed);
            if (PacketUtil.getTruePacket(packet) instanceof PacketAggregationPacket aggregationPacket) {
                aggregationPacket.setBakedSize(consumed);
                var connection = ctx.pipeline().get(net.minecraft.network.ClientConnection.class);
                if (connection == null) throw new IllegalStateException("NEB decoder has no ClientConnection");
                // This output still flows through vanilla PacketBundler and then
                // ClientConnection's ordinary listener/main-thread dispatch.
                PacketAggregationPacket.expandDecodedPacket(packet, connection, state, out, out.size() - 1);
            } else {
                SimpleStatManager.inRaw(consumed);
                Identifier type = PacketUtil.getTrueType(packet);
                PacketTypeStatManager.record(state.side(), type, consumed, consumed);
            }
        }
    }
}
