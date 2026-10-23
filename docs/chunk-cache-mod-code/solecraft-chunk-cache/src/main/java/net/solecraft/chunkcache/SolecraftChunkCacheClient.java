package net.solecraft.chunkcache;

import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

/** Persistent server-validated terrain snapshots; entities and player state remain live. */
public final class SolecraftChunkCacheClient implements ClientModInitializer {
    private static ChunkCacheStore store = ChunkCacheStore.disabled();

    @Override
    public void onInitializeClient() {
        try {
            Path gameDir = FabricLoader.getInstance().getGameDir();
            store = new ChunkCacheStore(gameDir);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> store.close(), "solecraft-cache-shutdown"));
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
