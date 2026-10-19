package net.solecraft.chunkcache;

import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Solecraft chunk cache - client half of the bandwidth scheme in
 * final_errors/try_29/bandwidth-20kb-to-2kb.md (C1).
 *
 * Saves every received chunk packet under {@code <gamedir>/chunk-cache/},
 * keyed by server + dimension + chunk pos and validated by an FNV-1a hash of
 * the packet body. On login (and dimension change) the netty handler announces
 * the cached hashes to the server, which then sends ~7 byte reference packets
 * instead of ~25 KB full chunk packets for anything unchanged. References are
 * replayed from disk straight into the vanilla packet pipeline.
 *
 * Emits one {@code [solecraft-chunk-cache] ...} line at startup; if it is
 * missing, the mod never loaded and nothing below is active.
 */
public final class SolecraftChunkCacheClient implements ClientModInitializer {
    private static ChunkCacheStore store = ChunkCacheStore.disabled();

    @Override
    public void onInitializeClient() {
        try {
            Path gameDir = FabricLoader.getInstance().getGameDir();
            store = new ChunkCacheStore(gameDir);
            System.err.println("[solecraft-chunk-cache] loaded; cache root=" + store.root()
                + " entries=" + store.totalEntries());
        } catch (Throwable t) {
            System.err.println("[solecraft-chunk-cache] failed to load, staying inactive: " + t);
        }
    }

    public static ChunkCacheStore store() {
        return store;
    }
}
