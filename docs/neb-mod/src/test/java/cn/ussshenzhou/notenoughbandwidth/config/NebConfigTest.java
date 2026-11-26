package cn.ussshenzhou.notenoughbandwidth.config;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NebConfigTest {
    @TempDir Path config;

    @AfterEach void restoreDefaults() throws Exception {
        NebConfig.load(Files.createTempDirectory("neb-config-reset"));
    }

    @Test void firstStartWritesOneFileWithProductionDefaults() throws Exception {
        NebConfig loaded = NebConfig.load(config);
        assertSame(loaded, NebConfig.get());
        assertTrue(Files.isRegularFile(config.resolve(NebConfig.FILE_NAME)));
        var json = JsonParser.parseString(Files.readString(config.resolve(NebConfig.FILE_NAME))).getAsJsonObject();
        for (String section : new String[] {"transport", "cache", "logging", "debug", "advanced"}) assertTrue(json.has(section), section);
        assertFalse(loaded.debug.fileLogging);
        assertFalse(loaded.debug.packetRecording);
        assertTrue(loaded.logging.sessionSummary);
        assertTrue(loaded.cache.enabled);
        assertEquals(400, loaded.transport.uploadBatchMs());
        assertTrue(json.getAsJsonObject("transport").has("uploadBatchMs"), "new keys are written with their defaults");
        assertTrue(NebConfig.skipType("minecraft:chat"));
        assertFalse(NebConfig.skipType("minecraft:move_player_pos"));
    }

    @Test void legacyFlatFileIsMigratedOnceAndRenamed() throws Exception {
        Files.writeString(config.resolve(NebConfig.LEGACY_FILE_NAME), """
            {"serverUUID":"abc","packetRecordingEnabled":true,"debugLog":true,"compressionLevel":6,
             "contextLevel":23,"chunkCacheEnabled":false,"chunkCacheMaxSizeMB":512,"dccDistance":2,
             "compatibleMode":true,"blackList":["minecraft:commands"],"checkUpdate":true,"unknownKey":1}
            """);
        NebConfig loaded = NebConfig.load(config);
        assertTrue(loaded.debug.packetRecording);
        assertTrue(loaded.debug.verboseAggregation);
        assertEquals(6, loaded.transport.compressionLevel());
        assertEquals(23, loaded.transport.windowLog());
        assertFalse(loaded.cache.enabled);
        assertEquals(512L * 1024 * 1024, loaded.cache.maxBytes());
        assertEquals(2, loaded.advanced.dccDistance);
        assertTrue(loaded.advanced.checkUpdate);
        assertEquals("abc", loaded.advanced.serverUUID);
        assertTrue(NebConfig.skipType("minecraft:commands"), "compatible-mode black list survives migration");
        assertFalse(Files.exists(config.resolve(NebConfig.LEGACY_FILE_NAME)));
        assertTrue(Files.exists(config.resolve(NebConfig.LEGACY_FILE_NAME + ".migrated")));
        assertTrue(Files.exists(config.resolve(NebConfig.FILE_NAME)));
        assertEquals(6, NebConfig.load(config).transport.compressionLevel, "second start reads the new file");
    }

    @Test void theOldDefaultUploadWindowFollowsTheNewOneButAChosenValueStays() throws Exception {
        Path file = config.resolve(NebConfig.FILE_NAME);
        Files.writeString(file, "{\"configVersion\":2,\"transport\":{\"uploadBatchMs\":200}}");
        assertEquals(400, NebConfig.load(config).transport.uploadBatchMs());
        Files.writeString(file, "{\"configVersion\":2,\"transport\":{\"uploadBatchMs\":120}}");
        assertEquals(120, NebConfig.load(config).transport.uploadBatchMs());
        Files.writeString(file, "{\"configVersion\":3,\"transport\":{\"uploadBatchMs\":200}}");
        assertEquals(200, NebConfig.load(config).transport.uploadBatchMs(), "chosen after the new default");
    }

    @Test void unreadableFileIsKeptAndDefaultsAreUsed() throws Exception {
        Files.writeString(config.resolve(NebConfig.FILE_NAME), "{ this is not json");
        NebConfig loaded = NebConfig.load(config);
        assertTrue(loaded.cache.enabled);
        assertTrue(Files.exists(config.resolve(NebConfig.FILE_NAME + ".invalid")));
        assertTrue(Files.readString(config.resolve(NebConfig.FILE_NAME)).contains("\"configVersion\": 3"));
    }

    @Test void missingSectionsGetDefaultsAndOutOfRangeValuesAreClamped() throws Exception {
        Files.writeString(config.resolve(NebConfig.FILE_NAME),
            "{\"transport\":{\"compressionLevel\":99,\"windowLog\":5,\"uploadBatchMs\":5000},\"debug\":{\"summaryIntervalSeconds\":0}}");
        NebConfig loaded = NebConfig.load(config);
        assertEquals(19, loaded.transport.compressionLevel());
        assertEquals(21, loaded.transport.windowLog());
        assertEquals(500, loaded.transport.uploadBatchMs());
        assertEquals(1, loaded.debug.summaryIntervalSeconds());
        assertTrue(loaded.cache.enabled);
        assertNotNull(loaded.advanced.blackList);
        NebConfig.update(c -> c.advanced.serverUUID = "generated");
        assertTrue(Files.readString(config.resolve(NebConfig.FILE_NAME)).contains("\"serverUUID\": \"generated\""));
    }
}
