package net.solecraft.chunkcache;

import android.content.Context;
import android.content.res.AssetManager;
import net.kdt.pojavlaunch.amethystscreens.AmethystScreensInstaller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class LauncherInstallerTest {
    @TempDir Path game;
    private static final String ASSET = "amethyst_screens_mod/mods/1.21.11/solecraft-chunk-cache.jar";
    @Test void installsBundledModAndRemovesOldNamedCopyWithoutTouchingCache() throws Exception {
        Files.createDirectories(game.resolve("mods")); Files.createDirectories(game.resolve("chunk-cache/v2"));
        Path old = game.resolve("mods/solecraft-chunk-cache-1.0.0.jar"); Files.writeString(old, "old mod");
        Path cached = game.resolve("chunk-cache/v2/sentinel"); Files.writeString(cached, "saved terrain");
        Context context = new Context(new AssetManager(Map.of(ASSET, "new mod".getBytes())));
        AmethystScreensInstaller.install(context, game.toFile(), "fabric-loader-0.19.2-1.21.11");
        assertEquals("new mod", Files.readString(game.resolve("mods/solecraft-chunk-cache.jar")));
        assertFalse(Files.exists(old)); assertEquals("saved terrain", Files.readString(cached));
        try (var paths = Files.list(game.resolve("mods"))) { assertEquals(1, paths.count()); }
    }
    @Test void missingAssetPreservesExistingModAndDoesNotRemoveManualCopy() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        Path existing = game.resolve("mods/solecraft-chunk-cache.jar"); Files.writeString(existing, "working mod");
        Path manual = game.resolve("mods/solecraft-chunk-cache-1.0.0.jar"); Files.writeString(manual, "manual");
        AmethystScreensInstaller.install(new Context(new AssetManager(Map.of())), game.toFile(), "1.21.11");
        assertEquals("working mod", Files.readString(existing)); assertTrue(Files.exists(manual));
    }
    @Test void unsupportedVersionDoesNotInstall() {
        Context context = new Context(new AssetManager(Map.of(ASSET, "new mod".getBytes())));
        AmethystScreensInstaller.install(context, game.toFile(), "1.21.1");
        assertFalse(Files.exists(game.resolve("mods")));
    }
    @Test void emptyAssetCannotReplaceWorkingMod() throws Exception {
        Files.createDirectories(game.resolve("mods")); Path target = game.resolve("mods/solecraft-chunk-cache.jar");
        Files.writeString(target, "working mod");
        AmethystScreensInstaller.install(new Context(new AssetManager(Map.of(ASSET, new byte[0]))), game.toFile(), "1.21.11");
        assertEquals("working mod", Files.readString(target));
    }
}
