package cn.ussshenzhou.notenoughbandwidth.mixin;

import cn.ussshenzhou.notenoughbandwidth.chunkcache.LightStore;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.network.packet.s2c.play.UnloadChunkS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Remembers the server's light for {@link LightStore}. The injections at the end of a handler run only on
 * the client thread, in packet order: on the network thread the handler leaves early.
 */
@Mixin(ClientPlayNetworkHandler.class)
public class ClientLightStoreMixin {
    @Inject(method = "onChunkData", at = @At("TAIL"))
    private void nebKeepChunkLight(ChunkDataS2CPacket packet, CallbackInfo ci) {
        LightStore.chunk(packet.getChunkX(), packet.getChunkZ(), packet.getLightData());
    }

    @Inject(method = "onLightUpdate", at = @At("TAIL"))
    private void nebKeepLightUpdate(LightUpdateS2CPacket packet, CallbackInfo ci) {
        LightStore.update(packet.getChunkX(), packet.getChunkZ(), packet.getData());
    }

    @Inject(method = "onUnloadChunk", at = @At("TAIL"))
    private void nebForgetChunkLight(UnloadChunkS2CPacket packet, CallbackInfo ci) {
        LightStore.forget(((long) packet.pos().z << 32) | (packet.pos().x & 0xffffffffL));
    }

    @Inject(method = "onGameJoin", at = @At("TAIL"))
    private void nebClearOnJoin(GameJoinS2CPacket packet, CallbackInfo ci) {
        LightStore.clear();
    }

    @Inject(method = "onPlayerRespawn", at = @At("TAIL"))
    private void nebClearOnRespawn(PlayerRespawnS2CPacket packet, CallbackInfo ci) {
        LightStore.clear();
    }
}
