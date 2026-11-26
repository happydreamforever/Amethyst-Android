package cn.ussshenzhou.notenoughbandwidth.mixin;

import java.util.concurrent.CompletableFuture;
import net.minecraft.server.world.OptionalChunk;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets the hidden baseline world ask for many chunks before waiting for any of them. */
@Mixin(ServerChunkManager.class)
public interface ServerChunkManagerInvoker {
    @Invoker("getChunkFuture")
    CompletableFuture<OptionalChunk<Chunk>> neb$getChunkFuture(int x, int z, ChunkStatus status, boolean create);
}
