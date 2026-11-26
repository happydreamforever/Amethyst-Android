package cn.ussshenzhou.notenoughbandwidth.mixin;

import cn.ussshenzhou.notenoughbandwidth.genspike.BaselineServer;
import net.minecraft.server.world.ServerChunkLoadingManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The hidden baseline world never writes its chunks: every region is generated from an empty world, on the
 * server as well, so a chunk that is unloaded must be gone. Only {@link BaselineServer} worlds are changed.
 */
@Mixin(ServerChunkLoadingManager.class)
public abstract class BaselineChunkSaveMixin {
    @Shadow @Final ServerWorld world;

    @Inject(method = "save(Lnet/minecraft/world/chunk/Chunk;)Z", at = @At("HEAD"), cancellable = true)
    private void nebKeepNothing(Chunk chunk, CallbackInfoReturnable<Boolean> result) {
        if (this.world.getServer() instanceof BaselineServer) {
            chunk.tryMarkSaved();
            result.setReturnValue(false);
        }
    }
}
