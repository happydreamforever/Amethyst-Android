package net.kdt.pojavlaunch.titlecustomizer;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class TitleScreenModInstaller {
    private static final String CONFIG_ASSET = "amethyst_title_screen_mod/config/amethyst_screens.json";
    private static final String CONFIG_TARGET_NAME = "config/amethyst-screens.json";
    private static final String LEGACY_CONFIG_TARGET_NAME = "config/amethyst-title-screen.json";
    private static final String VERSIONED_MOD_ASSET_PREFIX = "amethyst_title_screen_mod/mods/";
    private static final String MOD_FILE_NAME = "amethyst-title-screen.jar";
    private static final String[] SUPPORTED_MINECRAFT_VERSIONS = {
            "1.21.11"
    };

    private TitleScreenModInstaller() {
    }

    public static void install(Context context, File gameDir, String versionId) {
        if (context == null || gameDir == null) {
            return;
        }

        String minecraftVersion = findSupportedMinecraftVersion(versionId);
        if (minecraftVersion == null) {
            return;
        }

        // Ship the new amethyst-screens.json. The mod's ScreensConfig.CONFIG_FILE points
        // at this filename, so this is what Fabric Loader will actually read.
        copyAssetIfPresent(context, CONFIG_ASSET, new File(gameDir, CONFIG_TARGET_NAME));
        // Remove a stale legacy file so the mod doesn't accidentally pick up a v1 config
        // left over from earlier builds. Failures are ignored; the file may not exist.
        File legacy = new File(gameDir, LEGACY_CONFIG_TARGET_NAME);
        if (legacy.exists()) {
            //noinspection ResultOfMethodCallIgnored
            legacy.delete();
        }

        String versionedModAsset = VERSIONED_MOD_ASSET_PREFIX + minecraftVersion + "/" + MOD_FILE_NAME;
        File targetMod = new File(gameDir, "mods/" + MOD_FILE_NAME);
        copyAssetIfPresent(context, versionedModAsset, targetMod);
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
