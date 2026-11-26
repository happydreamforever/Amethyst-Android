package cn.ussshenzhou.notenoughbandwidth.config;

import cn.ussshenzhou.notenoughbandwidth.aggregation.PacketAggregationPacket;
import cn.ussshenzhou.notenoughbandwidth.network.*;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The client's only settings file: {@code <gameDir>/config/solecraft-network-compression.json}.
 * Restart the game after editing. A pre-solecraft.9 {@code NotEnoughBandwidthConfig.json} is
 * migrated once and renamed to {@code .migrated}; an unreadable file is kept as {@code .invalid}
 * and defaults are used. Field names are the JSON keys.
 */
public final class NebConfig {
    public static final String FILE_NAME = "solecraft-network-compression.json";
    public static final String LEGACY_FILE_NAME = "NotEnoughBandwidthConfig.json";
    public static final int VERSION = 3;
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-Config");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static volatile NebConfig current = new NebConfig();
    private static volatile Path file;

    /** Packets that always use their normal path: protocol transitions, NEB control and signed chat. */
    public static final Set<String> COMMON_BLOCK_LIST = Set.of(
        "minecraft:finish_configuration", "minecraft:start_configuration", "minecraft:configuration_acknowledged",
        PaperHandshakePayload.TYPE.id().toString(), ChunkCacheUpdatePayload.TYPE.id().toString(),
        PacketAggregationPacket.TYPE.id().toString(), PacketAggregationPacket.COMPACT_TYPE.id().toString(),
        DictionarySyncPayload.TYPE.id().toString(), IndexSyncPayload.TYPE.id().toString(),
        NebAckPayload.TYPE.id().toString(), ChunkCacheManifestPayload.TYPE.id().toString(),
        ChunkHashPayload.TYPE.id().toString(), ChunkRequestPayload.TYPE.id().toString(),
        LightRequestPayload.TYPE.id().toString(),
        "minecraft:login", "minecraft:chat_command", "minecraft:chat_command_signed", "minecraft:chat");

    @SerializedName("_readme")
    public String readme = "Restart the game after editing. Every key is explained in docs/NETWORK_COMPRESSION_GUIDE.md.";
    public int configVersion = VERSION;
    public Transport transport = new Transport();
    public Cache cache = new Cache();
    public Logging logging = new Logging();
    public Debug debug = new Debug();
    public Advanced advanced = new Advanced();

    public static final class Transport {
        /** Zstd level for client-to-server aggregates, 1-19. Decompression cost is the same at any level. */
        public int compressionLevel = 3;
        /** Zstd history window as a power of two, 21-25 (2-32 MiB). */
        public int windowLog = 21;
        /**
         * Longest time (ms) movement, tick and keep-alive packets wait to share one upload, 20-500.
         * Attacks, block use, digging, inventory and chat are always sent immediately. Higher values
         * mean fewer network packets; the server's ping display rises by up to this much.
         */
        public int uploadBatchMs = 400;
        /**
         * Advertise the lossless terrain codec (solecraft.11). The server then sends new chunks in a
         * compact coding that is rebuilt to the exact vanilla packet here; turn off to receive ordinary packets.
         */
        public boolean chunkCodec = true;
        /**
         * Stage 2 (experimental): generate the server's terrain around you in the background from its world
         * seed, so new chunks arrive as differences. Needs a server with transport.baseline on; costs CPU and memory.
         */
        public boolean baseline = true;

        public int compressionLevel() { return clamp(compressionLevel, 1, 19); }
        public int windowLog() { return clamp(windowLog, 21, 25); }
        public int uploadBatchMs() { return clamp(uploadBatchMs, 20, 500); }
    }

    public static final class Cache {
        /** Persistent terrain cache under {@code <gameDir>/neb_cache/}; lets the server send references. */
        public boolean enabled = true;
        /** Cache size limit in MiB, at least 16. */
        public int maxSizeMB = 256;

        /** Terrain the device generated for prediction, under {@code <gameDir>/neb_prediction/}, kept so that returning
         * to a place needs no new generation. Limit in MiB; 0 keeps none. */
        public int predictionMaxSizeMB = 256;

        public long maxBytes() { return (long) Math.max(16, maxSizeMB) * 1024 * 1024; }
        public long predictionMaxBytes() { return (long) Math.max(0, predictionMaxSizeMB) * 1024 * 1024; }
    }

    public static final class Logging {
        /** One line per server session in the game log: traffic totals, peaks and cache counters. */
        public boolean sessionSummary = true;
    }

    /** Development tools. Keep them off in production. */
    public static final class Debug {
        /** JSON events and periodic summaries in {@code <gameDir>/neb-debug/}. */
        public boolean fileLogging = false;
        /** Seconds between JSON summaries, 1-60. */
        public int summaryIntervalSeconds = 10;
        /** Start a new debug file at this many MB, 1-1024. */
        public int maxFileSizeMB = 64;
        /** Raw packet captures in {@code <gameDir>/packet-recordings/}; unredacted game data. */
        public boolean packetRecording = false;
        /** Stop recording a connection after this many MB, 1-4096. */
        public int packetRecordingLimitMB = 64;
        /** Log every aggregate's compression ratio at debug level. */
        public boolean verboseAggregation = false;
        /** Stage 2 probe: generate this many fresh overworld chunks when a server starts and log the time (0 = off). */
        public int genSpikeChunks = 0;
        /** With genSpikeChunks: use a fixed origin and write every block state to neb-gen-dump.bin plus one hash per chunk. */
        public boolean genSpikeDump = false;
        /** Stage 2 prototype: world seed (as text); when set, a hidden headless server generates 3 baseline regions per started server and logs time, heap and fps. */
        public String genSpikeBaselineSeed = "";

        public int summaryIntervalSeconds() { return clamp(summaryIntervalSeconds, 1, 60); }
        public long maxFileBytes() { return clamp(maxFileSizeMB, 1, 1024) * 1_000_000L; }
        public long packetRecordingLimitBytes() { return clamp(packetRecordingLimitMB, 1, 4096) * 1_000_000L; }
    }

    /** Upstream NotEnoughBandwidth options; the Paper deployment does not need to change them. */
    public static final class Advanced {
        public boolean compatibleMode = false;
        public Set<String> blackList = new LinkedHashSet<>(List.of("minecraft:command_suggestion",
            "minecraft:command_suggestions", "minecraft:commands", "minecraft:player_info_update",
            "minecraft:player_info_remove"));
        public int dccSizeLimit = 60;
        public int dccDistance = 5;
        public int dccTimeout = 60;
        public boolean lightStripEnabled = false;
        public boolean checkUpdate = false;
        /** Identity used only when this mod runs on a Fabric server. */
        public String serverUUID = "";
    }

    /** Current settings; defaults until {@link #load} runs. */
    public static NebConfig get() {
        return current;
    }

    public static boolean skipType(String type) {
        NebConfig config = current;
        return COMMON_BLOCK_LIST.contains(type) || (config.advanced.compatibleMode && config.advanced.blackList.contains(type));
    }

    /** Loads (or creates, or migrates) the file and rewrites it so new keys appear with defaults. */
    public static synchronized NebConfig load(Path configDir) {
        Path target = configDir.resolve(FILE_NAME);
        NebConfig loaded = null;
        try {
            Files.createDirectories(configDir);
            if (Files.isRegularFile(target)) {
                loaded = parse(Files.readString(target, StandardCharsets.UTF_8));
            } else {
                Path legacy = configDir.resolve(LEGACY_FILE_NAME);
                if (Files.isRegularFile(legacy)) {
                    loaded = migrate(JsonParser.parseString(Files.readString(legacy, StandardCharsets.UTF_8)).getAsJsonObject());
                    Files.move(legacy, configDir.resolve(LEGACY_FILE_NAME + ".migrated"), StandardCopyOption.REPLACE_EXISTING);
                    LOGGER.warn("Migrated {} to {}; the old file was renamed to {}.migrated", LEGACY_FILE_NAME, FILE_NAME, LEGACY_FILE_NAME);
                }
            }
        } catch (IOException | RuntimeException failure) {
            Path invalid = configDir.resolve(FILE_NAME + ".invalid");
            try {
                if (Files.exists(target)) Files.move(target, invalid, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // The defaults below are still written; the user can recreate the file.
            }
            LOGGER.error("Could not read {} ({}); using defaults. The unreadable file is kept as {}.", target, failure.toString(), invalid.getFileName());
            loaded = null;
        }
        NebConfig config = loaded == null ? new NebConfig() : loaded;
        // The upload window's default grew in version 3; a file still holding the old default follows it.
        if (config.configVersion < 3 && config.transport.uploadBatchMs == 200) config.transport.uploadBatchMs = 400;
        config.configVersion = VERSION;
        current = config;
        file = target;
        save();
        return config;
    }

    /** Changes and saves the settings (used for generated values such as {@code serverUUID}). */
    public static synchronized void update(Consumer<NebConfig> change) {
        change.accept(current);
        save();
    }

    private static void save() {
        Path target = file;
        if (target == null) return;
        try {
            Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(temporary, GSON.toJson(current) + System.lineSeparator(), StandardCharsets.UTF_8);
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            LOGGER.error("Could not save {}: {}", target, failure.toString());
        }
    }

    static NebConfig parse(String json) {
        NebConfig parsed = GSON.fromJson(json, NebConfig.class);
        if (parsed == null) throw new JsonParseException("empty settings file");
        if (parsed.transport == null) parsed.transport = new Transport();
        if (parsed.cache == null) parsed.cache = new Cache();
        if (parsed.logging == null) parsed.logging = new Logging();
        if (parsed.debug == null) parsed.debug = new Debug();
        if (parsed.advanced == null) parsed.advanced = new Advanced();
        if (parsed.advanced.blackList == null) parsed.advanced.blackList = new Advanced().blackList;
        return parsed;
    }

    /** Maps the flat pre-solecraft.9 keys onto the sectioned layout. Unknown keys are ignored. */
    static NebConfig migrate(JsonObject legacy) {
        NebConfig config = new NebConfig();
        if (has(legacy, "compressionLevel")) config.transport.compressionLevel = legacy.get("compressionLevel").getAsInt();
        if (has(legacy, "contextLevel")) config.transport.windowLog = legacy.get("contextLevel").getAsInt();
        if (has(legacy, "chunkCacheEnabled")) config.cache.enabled = legacy.get("chunkCacheEnabled").getAsBoolean();
        if (has(legacy, "chunkCacheMaxSizeMB")) config.cache.maxSizeMB = legacy.get("chunkCacheMaxSizeMB").getAsInt();
        if (has(legacy, "packetRecordingEnabled")) config.debug.packetRecording = legacy.get("packetRecordingEnabled").getAsBoolean();
        if (has(legacy, "debugLog")) config.debug.verboseAggregation = legacy.get("debugLog").getAsBoolean();
        if (has(legacy, "compatibleMode")) config.advanced.compatibleMode = legacy.get("compatibleMode").getAsBoolean();
        if (has(legacy, "blackList") && legacy.get("blackList").isJsonArray()) {
            Set<String> list = new LinkedHashSet<>();
            for (JsonElement entry : legacy.getAsJsonArray("blackList")) list.add(entry.getAsString());
            config.advanced.blackList = list;
        }
        if (has(legacy, "dccSizeLimit")) config.advanced.dccSizeLimit = legacy.get("dccSizeLimit").getAsInt();
        if (has(legacy, "dccDistance")) config.advanced.dccDistance = legacy.get("dccDistance").getAsInt();
        if (has(legacy, "dccTimeout")) config.advanced.dccTimeout = legacy.get("dccTimeout").getAsInt();
        if (has(legacy, "lightStripEnabled")) config.advanced.lightStripEnabled = legacy.get("lightStripEnabled").getAsBoolean();
        if (has(legacy, "checkUpdate")) config.advanced.checkUpdate = legacy.get("checkUpdate").getAsBoolean();
        if (has(legacy, "serverUUID")) config.advanced.serverUUID = legacy.get("serverUUID").getAsString();
        return config;
    }

    private static boolean has(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
