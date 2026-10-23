package net.kdt.pojavlaunch.amethystscreens;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Copies the bundled Amethyst Screens mod jar + its config from the APK assets into
 * the player's <gameDir> on every launch, before Minecraft's JVM starts.
 *
 * <p>Was {@code net.kdt.pojavlaunch.titlecustomizer.TitleScreenModInstaller} when the
 * mod only customized the title screen. Renamed alongside the mod's broader scope.
 *
 * <p>Triggered from {@code Tools.launchMinecraft(...)}. Silently no-ops for any MC
 * version not in {@link #SUPPORTED_MINECRAFT_VERSIONS}.
 */
public final class AmethystScreensInstaller {
    private static final String CONFIG_ASSET = "amethyst_screens_mod/config/amethyst_screens.json";
    private static final String CONFIG_TARGET_NAME = "config/amethyst-screens.json";
    private static final String LEGACY_CONFIG_TARGET_NAME = "config/amethyst-title-screen.json";
    private static final String VERSIONED_MOD_ASSET_PREFIX = "amethyst_screens_mod/mods/";
    private static final String MOD_FILE_NAME = "amethyst-screens.jar";
    private static final String CACHE_MOD_FILE_NAME = "solecraft-chunk-cache.jar";
    private static final String LEGACY_MOD_FILE_NAME = "amethyst-title-screen.jar";
    private static final String[] SUPPORTED_MINECRAFT_VERSIONS = {
            "1.21.11"
    };

    private AmethystScreensInstaller() {
    }

    public static void install(Context context, File gameDir, String versionId) {
        if (context == null || gameDir == null) {
            return;
        }

        String minecraftVersion = findSupportedMinecraftVersion(versionId);
        if (minecraftVersion == null) {
            return;
        }

        // Ship amethyst-screens.json. The mod's ScreensConfig.CONFIG_FILE reads this.
        copyAssetIfPresent(context, CONFIG_ASSET, new File(gameDir, CONFIG_TARGET_NAME));
        // Remove a stale legacy config so the mod doesn't accidentally pick up an
        // older v1 schema file. Failures are ignored; the file may not exist.
        deleteIfPresent(new File(gameDir, LEGACY_CONFIG_TARGET_NAME));

        String versionedModAsset = VERSIONED_MOD_ASSET_PREFIX + minecraftVersion + "/" + MOD_FILE_NAME;
        File targetMod = new File(gameDir, "mods/" + MOD_FILE_NAME);
        copyAssetIfPresent(context, versionedModAsset, targetMod);
        // Same cleanup for the previously-named jar so Fabric doesn't load two
        // copies (and conflicting mixins) from <gameDir>/mods/.
        deleteIfPresent(new File(gameDir, "mods/" + LEGACY_MOD_FILE_NAME));

        if (NebModInstaller.installIfBundled(context, gameDir, minecraftVersion)) return;

        // The cache is a separate Fabric mod. Install it from the same APK, without adb/manual copying.
        File cacheTarget = new File(gameDir, "mods/" + CACHE_MOD_FILE_NAME);
        if (copyAssetIfPresent(context, VERSIONED_MOD_ASSET_PREFIX + minecraftVersion + "/" + CACHE_MOD_FILE_NAME, cacheTarget)) {
            File[] oldCaches = cacheTarget.getParentFile().listFiles((directory, name) ->
                    name.startsWith("solecraft-chunk-cache-") && name.endsWith(".jar"));
            if (oldCaches != null) {
                for (File oldCache : oldCaches) deleteIfPresent(oldCache);
            }
        }

    }

    private static boolean copyAssetIfPresent(Context context, String assetPath, File target) {
        File temporary = null;
        try (InputStream input = context.getAssets().open(assetPath)) {
            File parent = target.getParentFile();
            if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
                throw new IOException("Cannot create mod/config directory");
            }
            temporary = File.createTempFile("amethyst-install-", ".tmp", parent);
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
                output.getFD().sync();
            }
            if (temporary.length() == 0 || !temporary.renameTo(target)) {
                throw new IOException("Cannot replace " + target.getName());
            }
            return true;
        } catch (IOException failure) {
            Log.w("AmethystMods", "Could not install " + assetPath + "; keeping existing file", failure);
            return false;
        } finally {
            if (temporary != null && temporary.exists()) temporary.delete();
        }
    }

    private static void deleteIfPresent(File file) {
        if (file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private static String findSupportedMinecraftVersion(String versionId) {
        if (versionId == null || versionId.isEmpty()) {
            return null;
        }
        for (String minecraftVersion : SUPPORTED_MINECRAFT_VERSIONS) {
            if (versionId.contains(minecraftVersion)) {
                return minecraftVersion;
            }
        }
        return null;
    }
}
