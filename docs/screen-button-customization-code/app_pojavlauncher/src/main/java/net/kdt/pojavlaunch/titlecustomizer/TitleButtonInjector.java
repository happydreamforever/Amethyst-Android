package net.kdt.pojavlaunch.titlecustomizer;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.FileUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipOutputStream;

public final class TitleButtonInjector {
    private static final String TAG = "TitleButtonInjector";
    private static final String SOURCE_CONFIG_ASSET = "amethyst_screen_buttons/buttons.json";
    private static final String CONFIG_FILE_NAME = "amethyst-screen-buttons.json";
    private static final String RESOURCE_PACK_ASSET_ROOT = "amethyst_screen_buttons/resourcepack";
    private static final String PACK_FILE_NAME = "amethyst-screen-buttons.zip";
    private static final String PACK_OPTION_VALUE = "file/" + PACK_FILE_NAME;
    private static final String PACK_DESCRIPTION = "Amethyst screen button textures";
    private static final String VERSIONED_MOD_ASSET_FORMAT =
            "amethyst_screen_buttons/mods/%s/amethyst-screen-buttons.jar";
    private static final String FALLBACK_MOD_ASSET = "amethyst_screen_buttons/mods/amethyst-screen-buttons.jar";
    private static final String INSTALLED_MOD_FILE_NAME = "amethyst-screen-buttons.jar";

    private TitleButtonInjector() {
    }

    public static void inject(Context context, File gameDir, String versionId) throws IOException {
        String buttonConfigJson = readAsset(context, SOURCE_CONFIG_ASSET);
        validateButtonConfig(buttonConfigJson);
        writeButtonConfig(gameDir, buttonConfigJson);
        writeResourcePackIfPresent(context, gameDir, versionId);
        installCompanionModIfBundled(context, gameDir, versionId);
    }

    private static String readAsset(Context context, String assetPath) throws IOException {
        try(InputStream inputStream = context.getAssets().open(assetPath)) {
            return Tools.read(inputStream);
        }
    }

    private static void validateButtonConfig(String buttonConfigJson) throws IOException {
        try {
            JSONObject root = new JSONObject(buttonConfigJson);
            if(!root.optBoolean("enabled", true)) return;
            if(!root.has("screens")) {
                throw new IOException("Bundled button config must contain a screens array");
            }
        } catch (JSONException e) {
            throw new IOException("Invalid bundled screen button config", e);
        }
    }

    private static void writeButtonConfig(File gameDir, String buttonConfigJson) throws IOException {
        File outputFile = new File(gameDir, "config/" + CONFIG_FILE_NAME);
        FileUtils.ensureParentDirectory(outputFile);
        try(FileOutputStream outputStream = new FileOutputStream(outputFile)) {
            outputStream.write(buttonConfigJson.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void writeResourcePackIfPresent(Context context, File gameDir, String versionId) throws IOException {
        File resourcePacksDir = new File(gameDir, "resourcepacks");
        FileUtils.ensureDirectory(resourcePacksDir);

        File outputFile = new File(resourcePacksDir, PACK_FILE_NAME);
        File tempFile = new File(resourcePacksDir, PACK_FILE_NAME + ".tmp");
        if(tempFile.exists() && !tempFile.delete()) {
            throw new IOException("Unable to delete stale temp pack: " + tempFile);
        }

        boolean wroteAssets;
        try(ZipOutputStream zipOutputStream = new ZipOutputStream(new FileOutputStream(tempFile))) {
            MinecraftResourcePackUtils.putStringEntry(zipOutputStream, "pack.mcmeta",
                    MinecraftResourcePackUtils.buildPackMetadata(versionId, PACK_DESCRIPTION));
            wroteAssets = MinecraftResourcePackUtils.putAssetTree(
                    context.getAssets(), zipOutputStream, RESOURCE_PACK_ASSET_ROOT, "");
        }

        if(!wroteAssets) {
            if(!tempFile.delete()) {
                Log.w(TAG, "Unable to delete empty temp resource pack: " + tempFile);
            }
            return;
        }

        if(outputFile.exists() && !outputFile.delete()) {
            throw new IOException("Unable to replace existing screen button pack: " + outputFile);
        }
        if(!tempFile.renameTo(outputFile)) {
            throw new IOException("Unable to move screen button pack into place: " + outputFile);
        }
        MinecraftResourcePackUtils.enableResourcePack(gameDir, PACK_OPTION_VALUE);
    }

    private static void installCompanionModIfBundled(Context context, File gameDir, String versionId) throws IOException {
        AssetManager assetManager = context.getAssets();
        String versionedAsset = String.format(VERSIONED_MOD_ASSET_FORMAT, versionId);
        String modAsset = assetExists(assetManager, versionedAsset) ? versionedAsset : FALLBACK_MOD_ASSET;

        if(!assetExists(assetManager, modAsset)) {
            Log.i(TAG, "No bundled screen button companion mod found; only config/assets were prepared");
            return;
        }

        File outputFile = new File(gameDir, "mods/" + INSTALLED_MOD_FILE_NAME);
        FileUtils.ensureParentDirectory(outputFile);
        try(InputStream inputStream = assetManager.open(modAsset);
            FileOutputStream outputStream = new FileOutputStream(outputFile)) {
            byte[] buffer = new byte[8192];
            int read;
            while((read = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, read);
            }
        }
    }

    private static boolean assetExists(AssetManager assetManager, String assetPath) {
        try(InputStream ignored = assetManager.open(assetPath)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
