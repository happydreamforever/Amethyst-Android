package net.kdt.pojavlaunch.titlecustomizer;

import android.content.Context;
import android.util.Log;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.FileUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class TitleLanguageInjector {
    private static final String TAG = "TitleLanguageInjector";
    private static final String SOURCE_LANG_ASSET = "amethyst_title_overrides/lang/en_us.json";
    private static final String PACK_FILE_NAME = "amethyst-title-language.zip";
    private static final String PACK_OPTION_VALUE = "file/" + PACK_FILE_NAME;
    private static final int FALLBACK_PACK_FORMAT = 46;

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
            putStringEntry(zipOutputStream, "pack.mcmeta", buildPackMetadata(versionId));
            putStringEntry(zipOutputStream, "assets/minecraft/lang/en_us.json", languageJson);
        }

        if(outputFile.exists() && !outputFile.delete()) {
            throw new IOException("Unable to replace existing title language pack: " + outputFile);
        }
        if(!tempFile.renameTo(outputFile)) {
            throw new IOException("Unable to move title language pack into place: " + outputFile);
        }
    }

    private static void putStringEntry(ZipOutputStream zipOutputStream, String name, String contents) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0);
        zipOutputStream.putNextEntry(entry);
        zipOutputStream.write(contents.getBytes(StandardCharsets.UTF_8));
        zipOutputStream.closeEntry();
    }

    private static String buildPackMetadata(String versionId) {
        JSONObject pack = new JSONObject();
        JSONObject root = new JSONObject();
        try {
            pack.put("pack_format", resolvePackFormat(versionId));
            pack.put("description", "Amethyst title screen language overrides");
            root.put("pack", pack);
            return root.toString();
        } catch (JSONException e) {
            Log.w(TAG, "Unable to build pack metadata, using fallback JSON", e);
            return "{\"pack\":{\"pack_format\":" + FALLBACK_PACK_FORMAT
                    + ",\"description\":\"Amethyst title screen language overrides\"}}";
        }
    }

    private static int resolvePackFormat(String versionId) {
        Integer packFormat = readPackFormatFromClientJar(versionId);
        if(packFormat != null) return packFormat;

        String inheritedVersionId = readInheritedVersionId(versionId);
        if(inheritedVersionId != null) {
            packFormat = readPackFormatFromClientJar(inheritedVersionId);
            if(packFormat != null) return packFormat;
        }

        Log.w(TAG, "Could not resolve Minecraft pack format for " + versionId
                + ", falling back to " + FALLBACK_PACK_FORMAT);
        return FALLBACK_PACK_FORMAT;
    }

    private static Integer readPackFormatFromClientJar(String versionId) {
        File clientJar = new File(Tools.DIR_HOME_VERSION + "/" + versionId + "/" + versionId + ".jar");
        if(!clientJar.isFile()) return null;

        try(ZipFile zipFile = new ZipFile(clientJar)) {
            ZipEntry packMetadataEntry = zipFile.getEntry("pack.mcmeta");
            if(packMetadataEntry == null) return null;
            JSONObject root = new JSONObject(Tools.read(zipFile.getInputStream(packMetadataEntry)));
            return root.getJSONObject("pack").optInt("pack_format", FALLBACK_PACK_FORMAT);
        } catch (IOException | JSONException e) {
            Log.w(TAG, "Could not read pack format from " + clientJar, e);
            return null;
        }
    }

    private static String readInheritedVersionId(String versionId) {
        File versionJson = new File(Tools.DIR_HOME_VERSION + "/" + versionId + "/" + versionId + ".json");
        if(!versionJson.isFile()) return null;

        try {
            JSONObject root = new JSONObject(Tools.read(versionJson));
            String inheritsFrom = root.optString("inheritsFrom", null);
            return versionId.equals(inheritsFrom) ? null : inheritsFrom;
        } catch (IOException | JSONException e) {
            Log.w(TAG, "Could not read inherited version for " + versionId, e);
            return null;
        }
    }

    private static void enableResourcePack(File gameDir) throws IOException {
        File optionsFile = new File(gameDir, "options.txt");
        List<String> lines = readLinesIfExists(optionsFile);
        boolean foundResourcePacks = false;
        boolean foundIncompatiblePacks = false;

        for(int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if(line.startsWith("resourcePacks:")) {
                foundResourcePacks = true;
                lines.set(i, "resourcePacks:" + addPack(line.substring("resourcePacks:".length())));
            } else if(line.startsWith("incompatibleResourcePacks:")) {
                foundIncompatiblePacks = true;
                lines.set(i, "incompatibleResourcePacks:"
                        + removePack(line.substring("incompatibleResourcePacks:".length())));
            }
        }

        if(!foundResourcePacks) {
            JSONArray resourcePacks = new JSONArray();
            resourcePacks.put("vanilla");
            resourcePacks.put(PACK_OPTION_VALUE);
            lines.add("resourcePacks:" + resourcePacks);
        }
        if(!foundIncompatiblePacks) {
            lines.add("incompatibleResourcePacks:[]");
        }

        writeLines(optionsFile, lines);
    }

    private static List<String> readLinesIfExists(File file) throws IOException {
        List<String> lines = new ArrayList<>();
        if(!file.isFile()) return lines;

        try(BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while((line = reader.readLine()) != null) {
                lines.add(line);
            }
        }
        return lines;
    }

    private static String addPack(String encodedPacks) {
        JSONArray packs = parsePackList(encodedPacks);
        JSONArray result = new JSONArray();
        boolean hasVanilla = false;

        for(int i = 0; i < packs.length(); i++) {
            String pack = packs.optString(i, "");
            if(pack.isEmpty() || PACK_OPTION_VALUE.equals(pack)) continue;
            if("vanilla".equals(pack)) hasVanilla = true;
            result.put(pack);
        }

        if(!hasVanilla) {
            JSONArray withVanilla = new JSONArray();
            withVanilla.put("vanilla");
            for(int i = 0; i < result.length(); i++) {
                withVanilla.put(result.optString(i));
            }
            result = withVanilla;
        }

        result.put(PACK_OPTION_VALUE);
        return result.toString();
    }

    private static String removePack(String encodedPacks) {
        JSONArray packs = parsePackList(encodedPacks);
        JSONArray result = new JSONArray();
        for(int i = 0; i < packs.length(); i++) {
            String pack = packs.optString(i, "");
            if(!pack.isEmpty() && !PACK_OPTION_VALUE.equals(pack)) {
                result.put(pack);
            }
        }
        return result.toString();
    }

    private static JSONArray parsePackList(String encodedPacks) {
        String trimmed = encodedPacks == null ? "" : encodedPacks.trim();
        if(trimmed.isEmpty()) return new JSONArray();

        try {
            return new JSONArray(trimmed);
        } catch (JSONException ignored) {
            return parseLegacyPackList(trimmed);
        }
    }

    private static JSONArray parseLegacyPackList(String encodedPacks) {
        JSONArray result = new JSONArray();
        String trimmed = encodedPacks.trim();
        if(trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        if(trimmed.isEmpty()) return result;

        String[] packValues = trimmed.split(",");
        for(String packValue : packValues) {
            String normalized = stripQuotes(packValue.trim());
            if(!normalized.isEmpty()) result.put(normalized);
        }
        return result;
    }

    private static String stripQuotes(String value) {
        if(value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static void writeLines(File file, List<String> lines) throws IOException {
        FileUtils.ensureParentDirectory(file);
        try(OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            for(String line : lines) {
                writer.write(line);
                writer.write('\n');
            }
        }
    }
}
