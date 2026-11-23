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
    static byte[] jar(String id) throws Exception { return jar(id, ""); }
    static byte[] jar(String id, String depends) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        String json = "{\"id\":\"" + id + "\"" + (depends.isEmpty() ? "" : ",\"depends\":{" + depends + "}") + "}";
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) { zip.putNextEntry(new ZipEntry("fabric.mod.json")); zip.write(json.getBytes()); zip.closeEntry(); }
        return bytes.toByteArray();
    }
    private Context bundle() throws Exception {
        return new Context(new AssetManager(Map.of(ASSETS+"amethyst-neb.jar", jar("neb-fabric", "\"fabric-networking-api-v1\":\"*\""))));
    }
    @Test void installsOneJarAndPreservesOldCacheJarForRollback() throws Exception {
        Files.createDirectories(game.resolve("mods")); Path old = game.resolve("mods/solecraft-chunk-cache-1.0.0.jar"); Files.write(old, jar("solecraft_chunk_cache"));
        assertTrue(NebModInstaller.installIfBundled(bundle(), game.toFile(), "1.21.11"));
        assertTrue(Files.exists(game.resolve("mods/amethyst-neb.jar")));
        assertFalse(Files.exists(game.resolve("mods/fabric-api-neb.jar")), "Fabric API modules are nested in amethyst-neb.jar");
        assertFalse(Files.exists(old)); assertTrue(Files.exists(old.resolveSibling(old.getFileName()+".disabled-by-neb")));
    }
    @Test void retiresTheSeparateApiCopyOlderApksInstalled() throws Exception {
        Files.createDirectories(game.resolve("mods")); Files.write(game.resolve("mods/fabric-api-neb.jar"), jar("fabric-api"));
        Files.write(game.resolve("mods/amethyst-screens.jar"), jar("amethyst_screens", "\"fabricloader\":\">=0.19.2\""));
        assertTrue(NebModInstaller.installIfBundled(bundle(), game.toFile(), "1.21.11"));
        assertFalse(Files.exists(game.resolve("mods/fabric-api-neb.jar")));
        assertTrue(Files.exists(game.resolve("mods/fabric-api-neb.jar.disabled-by-neb")), "kept for rollback");
        assertTrue(Files.exists(game.resolve("mods/amethyst-screens.jar")));
    }
    @Test void keepsTheApiCopyWhileAnotherModNeedsFabricApi() throws Exception {
        Files.createDirectories(game.resolve("mods")); Files.write(game.resolve("mods/fabric-api-neb.jar"), jar("fabric-api"));
        Files.write(game.resolve("mods/minimap.jar"), jar("minimap", "\"fabric-api\":\"*\""));
        assertTrue(NebModInstaller.installIfBundled(bundle(), game.toFile(), "1.21.11"));
        assertTrue(Files.exists(game.resolve("mods/fabric-api-neb.jar")));
        Path other = game.resolve("mods/hud.jar"); Files.delete(game.resolve("mods/minimap.jar"));
        Files.write(other, jar("hud", "\"fabric-rendering-v1\":\"*\""));
        assertTrue(NebModInstaller.installIfBundled(bundle(), game.toFile(), "1.21.11"));
        assertTrue(Files.exists(game.resolve("mods/fabric-api-neb.jar")), "a module NEB does not nest still needs the full API");
    }
    @Test void userInstalledFabricApiIsNeverTouched() throws Exception {
        Files.createDirectories(game.resolve("mods")); Files.write(game.resolve("mods/existing-api.jar"), jar("fabric-api"));
        assertTrue(NebModInstaller.installIfBundled(bundle(), game.toFile(), "1.21.11"));
        assertTrue(Files.exists(game.resolve("mods/existing-api.jar")));
        assertTrue(Files.exists(game.resolve("mods/amethyst-neb.jar")));
    }
    @Test void installsOverExistingNebWithoutCreatingTwoActiveCopies() throws Exception {
        Files.createDirectories(game.resolve("mods")); Files.write(game.resolve("mods/amethyst-neb.jar"), jar("neb-fabric"));
        Files.write(game.resolve("mods/NotEnoughBandwidth-old.jar"), jar("neb-fabric"));
        assertTrue(NebModInstaller.installIfBundled(bundle(), game.toFile(), "1.21.11"));
        assertTrue(Files.exists(game.resolve("mods/amethyst-neb.jar")));
        assertFalse(Files.exists(game.resolve("mods/NotEnoughBandwidth-old.jar")));
    }
    @Test void absentNebAssetsRetainLegacyInstallationPath() {
        assertFalse(NebModInstaller.installIfBundled(new Context(new AssetManager(Map.of())), game.toFile(), "1.21.11"));
    }
}
