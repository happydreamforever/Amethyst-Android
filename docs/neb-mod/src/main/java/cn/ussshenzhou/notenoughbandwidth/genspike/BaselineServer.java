package cn.ussshenzhou.notenoughbandwidth.genspike;

import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;
import com.mojang.serialization.Lifecycle;
import java.net.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.SharedConstants;
import net.minecraft.command.permission.LeveledPermissionPredicate;
import net.minecraft.command.permission.PermissionPredicate;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.resource.ResourcePackManager;
import net.minecraft.resource.VanillaDataPackProvider;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerConfigEntry;
import net.minecraft.server.SaveLoader;
import net.minecraft.server.SaveLoading;
import net.minecraft.server.command.CommandManager;
import net.minecraft.util.ApiServices;
import net.minecraft.util.Util;
import net.minecraft.util.SystemDetails;
import net.minecraft.util.profiler.log.DebugSampleLog;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.SaveProperties;
import net.minecraft.world.chunk.ChunkLoadProgress;
import net.minecraft.world.dimension.DimensionOptionsRegistryHolder;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;
import net.minecraft.world.level.LevelProperties;
import net.minecraft.world.level.storage.LevelStorage;
import net.minecraft.world.rule.GameRules;

/**
 * A headless, network-less Minecraft server used only to run vanilla world generation for one seed. It lets a
 * multiplayer client (which has no generator of its own) regenerate terrain predicted from the server's seed.
 */
public final class BaselineServer extends MinecraftServer {
    private final Path directory;

    private BaselineServer(Thread thread, LevelStorage.Session session, ResourcePackManager packs, SaveLoader loader,
                           ApiServices services, Path directory) {
        super(thread, session, packs, loader, Proxy.NO_PROXY, net.minecraft.datafixer.Schemas.getFixer(), services,
            new ChunkLoadProgress() {
                public void init(Stage stage, int total) {}
                public void progress(Stage stage, int done, int total) {}
                public void finish(Stage stage) {}
                public void initSpawnPos(net.minecraft.registry.RegistryKey<net.minecraft.world.World> key, net.minecraft.util.math.ChunkPos pos) {}
            });
        this.directory = directory;
        this.setPlayerManager(new net.minecraft.server.PlayerManager(this, this.getCombinedDynamicRegistries(), this.saveHandler, this.getManagementListener()) {});
    }

    /** Starts the server on its own thread for {@code seed}; the world lives in a fresh temporary directory. */
    public static BaselineServer start(long seed) throws Exception { return start(seed, true); }

    public static BaselineServer start(long seed, boolean structures) throws Exception {
        Path dir = Files.createTempDirectory("neb-baseline");
        LevelStorage storage = LevelStorage.create(dir);
        LevelStorage.Session session = storage.createSession("baseline");
        ResourcePackManager packs = VanillaDataPackProvider.createManager(session);
        DataConfiguration dataConfig = new DataConfiguration(new net.minecraft.resource.DataPackSettings(java.util.List.of("vanilla"), java.util.List.of()),
            net.minecraft.resource.featuretoggle.FeatureFlags.DEFAULT_ENABLED_FEATURES);
        SaveLoading.ServerConfig config = new SaveLoading.ServerConfig(
            new SaveLoading.DataPacks(packs, dataConfig, false, true),
            CommandManager.RegistrationEnvironment.DEDICATED,
            LeveledPermissionPredicate.OWNERS);
        SaveLoader loader = SaveLoading.<SaveProperties, SaveLoader>load(config, context -> {
            RegistryWrapper.WrapperLookup worldgen = context.worldGenRegistryManager();
            net.minecraft.registry.Registry<net.minecraft.world.dimension.DimensionOptions> dimensions = context.dimensionsRegistryManager().getOrThrow(RegistryKeys.DIMENSION);
            LevelInfo info = new LevelInfo("baseline", GameMode.CREATIVE, false, Difficulty.PEACEFUL, false,
                new GameRules(context.dataConfiguration().enabledFeatures()), context.dataConfiguration());
            DimensionOptionsRegistryHolder holder = WorldPresets.createDemoOptions(worldgen);
            DimensionOptionsRegistryHolder.DimensionsConfig dims = holder.toConfig(dimensions);
            Lifecycle lifecycle = dims.getLifecycle().add(worldgen.getLifecycle());
            SaveProperties props = new LevelProperties(info, new GeneratorOptions(seed, structures, false), dims.specialWorldProperty(), lifecycle);
            return new SaveLoading.LoadContext<>(props, dims.toDynamicRegistryManager());
        }, (resources, contents, registries, props) -> new SaveLoader(resources, contents, registries, props), Util.getMainWorkerExecutor(), Runnable::run).get();
        ApiServices services = ApiServices.create(new YggdrasilAuthenticationService(Proxy.NO_PROXY), dir.toFile());
        BaselineServer server = MinecraftServer.startServer(thread -> new BaselineServer(thread, session, packs, loader, services, dir));
        return server;
    }

    public Path directory() { return directory; }

    /** Generates the 10x10 block around the 8x8 region at chunk origin (ox, oz) in the staged order and returns the inner chunks. */
    public java.util.List<net.minecraft.world.chunk.Chunk> generateRegion(int ox, int oz) {
        var requests = (cn.ussshenzhou.notenoughbandwidth.mixin.ServerChunkManagerInvoker) getOverworld().getChunkManager();
        // Noise, surface and carvers of a chunk depend on nothing generated here, so all of them may run at once
        // (the plugin does the same); from features on, the order decides the result.
        var terrain = new java.util.ArrayList<java.util.concurrent.CompletableFuture<?>>();
        for (int z = -1; z <= 8; z++) for (int x = -1; x <= 8; x++)
            terrain.add(requests.neb$getChunkFuture(ox + x, oz + z, net.minecraft.world.chunk.ChunkStatus.CARVERS, true));
        await(java.util.concurrent.CompletableFuture.allOf(terrain.toArray(java.util.concurrent.CompletableFuture<?>[]::new)));
        for (int z = -1; z <= 8; z++) for (int x = -1; x <= 8; x++)
            chunk(requests, ox + x, oz + z, net.minecraft.world.chunk.ChunkStatus.FEATURES);
        java.util.List<net.minecraft.world.chunk.Chunk> inner = new java.util.ArrayList<>();
        for (int z = 0; z < 8; z++) for (int x = 0; x < 8; x++)
            inner.add(chunk(requests, ox + x, oz + z, net.minecraft.world.chunk.ChunkStatus.FULL));
        return inner;
    }

    private net.minecraft.world.chunk.Chunk chunk(cn.ussshenzhou.notenoughbandwidth.mixin.ServerChunkManagerInvoker requests,
                                                  int x, int z, net.minecraft.world.chunk.ChunkStatus status) {
        var result = await(requests.neb$getChunkFuture(x, z, status, true));
        net.minecraft.world.chunk.Chunk chunk = result.orElse(null);
        if (chunk == null) throw new IllegalStateException("chunk " + x + "," + z + " unavailable: " + result.getError());
        return chunk;
    }

    /**
     * Runs the server's tasks until the future is done, sleeping while there is none. Vanilla's own wait wakes
     * ten thousand times a second, which costs a phone as much processor time as a good part of the generation.
     * Server thread; a new task or half a millisecond ends each sleep.
     */
    private <T> T await(java.util.concurrent.CompletableFuture<T> future) {
        while (!future.isDone()) {
            if (!this.runTask()) java.util.concurrent.locks.LockSupport.parkNanos("neb: waiting for terrain", 500_000L);
        }
        return future.join();
    }

    /**
     * Unloads every chunk without saving it (see {@code BaselineChunkSaveMixin}), so that the next region starts
     * from an empty world, as it does on the server: what a chunk keeps from an earlier region would depend on
     * when it was unloaded and reloaded, which the two sides cannot do alike. Server thread. Returns how many
     * chunks stayed loaded.
     */
    public int dropChunks() {
        net.minecraft.server.world.ServerWorld world = getOverworld();
        var chunks = world.getChunkManager();
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (chunks.getLoadedChunkCount() > 0 && System.nanoTime() < deadline) {
            java.util.List<net.minecraft.entity.Entity> entities = new java.util.ArrayList<>();
            world.iterateEntities().forEach(entities::add);
            entities.forEach(net.minecraft.entity.Entity::discard);
            chunks.tick(() -> true, false);
            // Unloading waits for work on other threads (light); give it time when there is nothing to do here.
            if (!chunks.executeQueuedTasks()) java.util.concurrent.locks.LockSupport.parkNanos(200_000);
        }
        return chunks.getLoadedChunkCount();
    }

    @Override protected boolean setupServer() { HiddenWorkers.mark(); this.loadWorld(); return true; }
    @Override public LeveledPermissionPredicate getOpPermissionLevel() { return LeveledPermissionPredicate.ALL; }
    @Override public PermissionPredicate getFunctionPermissions() { return PermissionPredicate.NONE; }
    @Override public boolean shouldBroadcastRconToOps() { return false; }
    @Override protected DebugSampleLog getDebugSampleLog() { return null; }
    @Override public boolean shouldPushTickTimeLog() { return false; }
    @Override public SystemDetails addExtraSystemDetails(SystemDetails details) { return details; }
    @Override public boolean isDedicated() { return true; }
    @Override public int getRateLimit() { return 0; }
    @Override public boolean isUsingNativeTransport() { return false; }
    @Override public boolean isRemote() { return false; }
    @Override public boolean shouldBroadcastConsoleToOps() { return false; }
    @Override public String getServerMotd() { return "baseline"; }
    @Override public String getVersion() { return SharedConstants.getGameVersion().name(); }
    @Override public int getCurrentPlayerCount() { return 0; }
    @Override public int getMaxPlayerCount() { return 0; }
    @Override public boolean isHost(PlayerConfigEntry entry) { return false; }
}
