package net.kdt.pojavlaunch.titlecustomizer;

import android.content.Context;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.FileUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.util.zip.ZipOutputStream;

public final class TitleLanguageInjector {
    private static final String SOURCE_LANG_ASSET = "amethyst_title_overrides/lang/en_us.json";
    private static final String PACK_FILE_NAME = "amethyst-title-language.zip";
    private static final String PACK_OPTION_VALUE = "file/" + PACK_FILE_NAME;
    private static final String PACK_DESCRIPTION = "Amethyst title screen language overrides";

    private TitleLanguageInjector() {
    }

    public static void inject(Context context, File gameDir, String versionId) throws IOException {
        String languageJson = readAsset(context, SOURCE_LANG_ASSET);
        validateLanguageJson(languageJson);
        writeResourcePack(gameDir, versionId, languageJson);
        enableResourcePack(gameDir);
    }

    private static String readAsset(Context context, String assetPath) throws IOException {
        try(InputStream inputStream = context.getAssets().open(assetPath)) {
            return Tools.read(inputStream);
        }
    }

    private static void validateLanguageJson(String languageJson) throws IOException {
        try {
            new JSONObject(languageJson);
        } catch (JSONException e) {
            throw new IOException("Invalid bundled title language JSON", e);
        }
    }

    private static void writeResourcePack(File gameDir, String versionId, String languageJson) throws IOException {
        File resourcePacksDir = new File(gameDir, "resourcepacks");
        FileUtils.ensureDirectory(resourcePacksDir);

        File outputFile = new File(resourcePacksDir, PACK_FILE_NAME);
        File tempFile = new File(resourcePacksDir, PACK_FILE_NAME + ".tmp");
        if(tempFile.exists() && !tempFile.delete()) {
            throw new IOException("Unable to delete stale temp pack: " + tempFile);
        }

        try(ZipOutputStream zipOutputStream = new ZipOutputStream(new FileOutputStream(tempFile))) {
            MinecraftResourcePackUtils.putStringEntry(zipOutputStream, "pack.mcmeta",
                    MinecraftResourcePackUtils.buildPackMetadata(versionId, PACK_DESCRIPTION));
            MinecraftResourcePackUtils.putStringEntry(zipOutputStream, "assets/minecraft/lang/en_us.json", languageJson);
        }

        if(outputFile.exists() && !outputFile.delete()) {
            throw new IOException("Unable to replace existing title language pack: " + outputFile);
        }
        if(!tempFile.renameTo(outputFile)) {
            throw new IOException("Unable to move title language pack into place: " + outputFile);
        }
    }

    private static void enableResourcePack(File gameDir) throws IOException {
        MinecraftResourcePackUtils.enableResourcePack(gameDir, PACK_OPTION_VALUE);
    }
}
