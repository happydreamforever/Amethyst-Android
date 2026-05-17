package net.kdt.pojavlaunch.amethystscreens;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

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
    }

    private static boolean copyAssetIfPresent(Context context, String assetPath, File target) {
        try (InputStream input = context.getAssets().open(assetPath)) {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                return false;
            }
            try (OutputStream output = new FileOutputStream(target)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                }
            }
            return true;
        } catch (IOException ignored) {
            return false;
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
