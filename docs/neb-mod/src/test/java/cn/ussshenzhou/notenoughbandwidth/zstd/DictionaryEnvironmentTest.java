package cn.ussshenzhou.notenoughbandwidth.zstd;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.EnvType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DictionaryEnvironmentTest {
    @TempDir Path directory;

    @AfterEach void reset() {
        DictionaryManager.initializeForEnvironment(EnvType.CLIENT, directory.resolve("unused"));
        DictionaryManager.setDict(null);
    }

    @Test void physicalClientIgnoresLocalDictionaryAndNeverCollectsTrainingSamples() throws Exception {
        Path localDictionary = directory.resolve("neb_trained_dict.bin");
        byte[] localBytes = {1, 2, 3, 4};
        Files.write(localDictionary, localBytes);
        DictionaryManager.setDict(null);
        DictionaryManager.initializeForEnvironment(EnvType.CLIENT, localDictionary);
        assertNull(DictionaryManager.getDict(), "client must not load a local server dictionary");

        // Paper announces an empty dictionary. Even beyond the old 2,000-sample
        // threshold, there must be no retained samples or background training.
        DictionaryManager.setDict(new byte[0]);
        byte[] sample = new byte[128];
        for (int i = 0; i < 2500; i++) {
            assertFalse(DictionaryManager.isSampling());
            DictionaryManager.collectSample(sample);
        }
        assertEquals(0, DictionaryManager.getSampleCount());
        assertNull(DictionaryManager.getDict());
        assertArrayEquals(localBytes, Files.readAllBytes(localDictionary));
    }

    @Test void physicalClientStillAcceptsTheDictionaryOfferedByItsServer() {
        DictionaryManager.initializeForEnvironment(EnvType.CLIENT, directory.resolve("absent"));
        byte[] serverDictionary = {7, 8, 9};
        DictionaryManager.setDict(serverDictionary);
        assertArrayEquals(serverDictionary, DictionaryManager.getDict());
        assertFalse(DictionaryManager.isSampling());
        DictionaryManager.setDict(new byte[0]);
        assertNull(DictionaryManager.getDict());
        assertFalse(DictionaryManager.isSampling());
    }

    @Test void dedicatedServerStillLoadsItsDictionaryAndCanCollectTrainingSamples() throws Exception {
        Path serverDictionary = directory.resolve("neb_trained_dict.bin");
        byte[] existing = {10, 20, 30};
        Files.write(serverDictionary, existing);
        DictionaryManager.setDict(null);
        DictionaryManager.initializeForEnvironment(EnvType.SERVER, serverDictionary);
        assertArrayEquals(existing, DictionaryManager.getDict());
        assertFalse(DictionaryManager.isSampling());

        DictionaryManager.setDict(null);
        assertTrue(DictionaryManager.isSampling());
        DictionaryManager.collectSample(new byte[]{1, 3, 5});
        assertEquals(1, DictionaryManager.getSampleCount());
        assertArrayEquals(existing, Files.readAllBytes(serverDictionary));
    }
}
