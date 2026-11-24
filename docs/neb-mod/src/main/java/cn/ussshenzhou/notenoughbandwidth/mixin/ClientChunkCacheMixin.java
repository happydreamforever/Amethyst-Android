package cn.ussshenzhou.notenoughbandwidth.mixin;

import cn.ussshenzhou.notenoughbandwidth.config.NebConfig;
import cn.ussshenzhou.notenoughbandwidth.chunkcache.*;
import cn.ussshenzhou.notenoughbandwidth.network.ChunkCacheManifestPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.slf4j.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

@Mixin(ClientPlayNetworkHandler.class)
public class ClientChunkCacheMixin {
    @Inject(method = "onChunkData", at = @At("TAIL"))
    private void nebCacheChunk(ChunkDataS2CPacket packet, CallbackInfo callback) {
        cn.ussshenzhou.notenoughbandwidth.network.ClientSessionLog.fullChunk();
        if (cn.ussshenzhou.notenoughbandwidth.network.ClientSessionLog.isReplaying()) return;
        // A dropped optional capture must not become a differently ordered re-encoding.
        ChunkCacheWriter.save(ExactChunkSnapshots.take(packet));
    }
}
