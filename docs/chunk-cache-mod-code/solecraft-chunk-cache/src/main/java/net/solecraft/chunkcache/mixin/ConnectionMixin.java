package net.solecraft.chunkcache.mixin;

import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.solecraft.chunkcache.ChunkCacheNettyHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Attaches the chunk cache handler right after the vanilla decoder whenever
 * the connection switches protocol/listener (handshake -> config -> play).
 * The install is queued on the channel's event loop, so it lands after
 * vanilla's own inbound protocol task and before any packet of the new phase
 * is decoded - in particular before the first play-phase chunk packet.
 */
@Mixin(Connection.class)
public abstract class ConnectionMixin {

    @Shadow
    private Channel channel;

    @Inject(method = "setupInboundProtocol", at = @At("TAIL"))
    private void solecraft$installChunkCacheHandler(ProtocolInfo<?> protocolInfo, PacketListener packetListener, CallbackInfo ci) {
        Channel channel = this.channel;
        if (channel == null) {
            return;
        }
        channel.eventLoop().execute(() -> ChunkCacheNettyHandler.install((Connection) (Object) this, channel));
    }
}
