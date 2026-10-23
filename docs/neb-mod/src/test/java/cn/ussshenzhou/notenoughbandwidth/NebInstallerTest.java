package cn.ussshenzhou.notenoughbandwidth;

import android.content.Context;
import android.content.res.AssetManager;
import net.kdt.pojavlaunch.amethystscreens.NebModInstaller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

class NebInstallerTest {
    @TempDir Path game;
    private static final String ASSETS = "amethyst_screens_mod/mods/1.21.11/";
    static byte[] jar(String id) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) { zip.putNextEntry(new ZipEntry("fabric.mod.json")); zip.write(("{\"id\":\""+id+"\"}").getBytes()); zip.closeEntry(); }
        return bytes.toByteArray();
    }
    @Test void installsNebAndApiAndPreservesOldCacheJarForRollback() throws Exception {
        Files.createDirectories(game.resolve("mods")); Path old = game.resolve("mods/solecraft-chunk-cache-1.0.0.jar"); Files.write(old, jar("solecraft_chunk_cache"));
        Context context = new Context(new AssetManager(Map.of(ASSETS+"amethyst-neb.jar",jar("neb-fabric"), ASSETS+"fabric-api-neb.jar",jar("fabric-api"))));
        assertTrue(NebModInstaller.installIfBundled(context, game.toFile(), "1.21.11"));
        assertTrue(Files.exists(game.resolve("mods/amethyst-neb.jar"))); assertTrue(Files.exists(game.resolve("mods/fabric-api-neb.jar")));
        assertFalse(Files.exists(old)); assertTrue(Files.exists(old.resolveSibling(old.getFileName()+".disabled-by-neb")));
    }
    @Test void existingFabricApiIsReusedWithoutDuplicate() throws Exception {
        Files.createDirectories(game.resolve("mods")); Files.write(game.resolve("mods/existing-api.jar"), jar("fabric-api"));
        Context context = new Context(new AssetManager(Map.of(ASSETS+"amethyst-neb.jar",jar("neb-fabric"))));
        assertTrue(NebModInstaller.installIfBundled(context, game.toFile(), "1.21.11"));
        assertTrue(Files.exists(game.resolve("mods/amethyst-neb.jar"))); assertFalse(Files.exists(game.resolve("mods/fabric-api-neb.jar")));
    }
    @Test void missingApiCannotInstallBrokenNebOrDisableExistingCache() throws Exception {
        Files.createDirectories(game.resolve("mods")); Path old = game.resolve("mods/solecraft-chunk-cache.jar"); Files.write(old, jar("solecraft_chunk_cache"));
        Context context = new Context(new AssetManager(Map.of(ASSETS+"amethyst-neb.jar",jar("neb-fabric"))));
        assertTrue(NebModInstaller.installIfBundled(context, game.toFile(), "1.21.11"));
        assertTrue(Files.exists(old)); assertFalse(Files.exists(game.resolve("mods/amethyst-neb.jar")));
    }
    @Test void installsOverExistingNebWithoutCreatingTwoActiveCopies() throws Exception {
        Files.createDirectories(game.resolve("mods")); Files.write(game.resolve("mods/amethyst-neb.jar"), jar("neb-fabric"));
        Files.write(game.resolve("mods/existing-api.jar"), jar("fabric-api"));
        Files.write(game.resolve("mods/NotEnoughBandwidth-old.jar"), jar("neb-fabric"));
        Context context = new Context(new AssetManager(Map.of(ASSETS+"amethyst-neb.jar",jar("neb-fabric"))));
        assertTrue(NebModInstaller.installIfBundled(context, game.toFile(), "1.21.11"));
        assertTrue(Files.exists(game.resolve("mods/amethyst-neb.jar")));
        assertFalse(Files.exists(game.resolve("mods/NotEnoughBandwidth-old.jar")));
    }
    @Test void absentNebAssetsRetainLegacyInstallationPath() {
        assertFalse(NebModInstaller.installIfBundled(new Context(new AssetManager(Map.of())), game.toFile(), "1.21.11"));
    }
}
