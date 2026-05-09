package net.kdt.pojavlaunch.titlecustomizer;

import android.content.res.AssetManager;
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

public final class MinecraftResourcePackUtils {
    private static final String TAG = "MinecraftResourcePackUtils";
    private static final int FALLBACK_PACK_FORMAT = 46;

    private MinecraftResourcePackUtils() {
    }

    public static String buildPackMetadata(String versionId, String description) {
        JSONObject pack = new JSONObject();
        JSONObject root = new JSONObject();
        try {
            pack.put("pack_format", resolvePackFormat(versionId));
            pack.put("description", description);
            root.put("pack", pack);
            return root.toString();
        } catch (JSONException e) {
            Log.w(TAG, "Unable to build pack metadata, using fallback JSON", e);
            return "{\"pack\":{\"pack_format\":" + FALLBACK_PACK_FORMAT
                    + ",\"description\":\"" + description + "\"}}";
        }
    }

    public static void putStringEntry(ZipOutputStream zipOutputStream, String name, String contents) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0);
        zipOutputStream.putNextEntry(entry);
        zipOutputStream.write(contents.getBytes(StandardCharsets.UTF_8));
        zipOutputStream.closeEntry();
    }

    public static boolean putAssetTree(AssetManager assetManager, ZipOutputStream zipOutputStream,
                                       String assetRoot, String outputRoot) throws IOException {
        String[] children;
        try {
            children = assetManager.list(assetRoot);
        } catch (IOException e) {
            return false;
        }
        if(children == null) return false;
        if(children.length == 0) {
            try(InputStream inputStream = assetManager.open(assetRoot)) {
                putStreamEntry(zipOutputStream, outputRoot, inputStream);
                return true;
            } catch (IOException e) {
                return false;
            }
        }

        boolean wroteAny = false;
        for(String child : children) {
            String childAssetPath = assetRoot + "/" + child;
            String childOutputPath = outputRoot.isEmpty() ? child : outputRoot + "/" + child;
            wroteAny |= putAssetTree(assetManager, zipOutputStream, childAssetPath, childOutputPath);
        }
        return wroteAny;
    }

    public static void enableResourcePack(File gameDir, String packOptionValue) throws IOException {
        File optionsFile = new File(gameDir, "options.txt");
        List<String> lines = readLinesIfExists(optionsFile);
        boolean foundResourcePacks = false;
        boolean foundIncompatiblePacks = false;

        for(int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if(line.startsWith("resourcePacks:")) {
                foundResourcePacks = true;
                lines.set(i, "resourcePacks:" + addPack(line.substring("resourcePacks:".length()), packOptionValue));
            } else if(line.startsWith("incompatibleResourcePacks:")) {
                foundIncompatiblePacks = true;
                lines.set(i, "incompatibleResourcePacks:"
                        + removePack(line.substring("incompatibleResourcePacks:".length()), packOptionValue));
            }
        }

        if(!foundResourcePacks) {
            JSONArray resourcePacks = new JSONArray();
            resourcePacks.put("vanilla");
            resourcePacks.put(packOptionValue);
            lines.add("resourcePacks:" + resourcePacks);
        }
        if(!foundIncompatiblePacks) {
            lines.add("incompatibleResourcePacks:[]");
        }

        writeLines(optionsFile, lines);
    }

    private static void putStreamEntry(ZipOutputStream zipOutputStream, String name, InputStream inputStream) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0);
        zipOutputStream.putNextEntry(entry);

        byte[] buffer = new byte[8192];
        int read;
        while((read = inputStream.read(buffer)) != -1) {
            zipOutputStream.write(buffer, 0, read);
        }

        zipOutputStream.closeEntry();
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

    private static String addPack(String encodedPacks, String packOptionValue) {
        JSONArray packs = parsePackList(encodedPacks);
        JSONArray result = new JSONArray();
        boolean hasVanilla = false;

        for(int i = 0; i < packs.length(); i++) {
            String pack = packs.optString(i, "");
            if(pack.isEmpty() || packOptionValue.equals(pack)) continue;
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

        result.put(packOptionValue);
        return result.toString();
    }

    private static String removePack(String encodedPacks, String packOptionValue) {
        JSONArray packs = parsePackList(encodedPacks);
        JSONArray result = new JSONArray();
        for(int i = 0; i < packs.length(); i++) {
            String pack = packs.optString(i, "");
            if(!pack.isEmpty() && !packOptionValue.equals(pack)) {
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
