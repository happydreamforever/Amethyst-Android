package net.kdt.pojavlaunch.tasks;

import static net.kdt.pojavlaunch.PojavApplication.sExecutorService;

import android.app.Activity;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.JMinecraftVersionList;
import net.kdt.pojavlaunch.NewJREUtil;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.value.DependentLibrary;
import net.kdt.pojavlaunch.value.MinecraftClientInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.Iterator;

/**
 * Prepares everything the JVM needs before launching Minecraft for a given profile:
 *   - the version JSON (must already be on disk)
 *   - the bundled JRE (extracted from APK assets)
 *   - the client jar for the inheritance root (downloaded from Mojang if missing)
 *   - libraries from the profile and every ancestor (downloaded if missing; Mojang
 *     libraries use downloads.artifact.url, Fabric/Forge use lib.url + relPath)
 *   - the asset index and asset objects for the inheritance root
 *
 * org.lwjgl.* libraries are deliberately skipped — Amethyst ships its own Android-
 * compatible LWJGL build and the upstream desktop natives crash on Android.
 */
public class MinecraftDownloader {
    private static final String TAG = "MinecraftDownloader";
    private static final String MOJANG_ASSET_BASE = "https://resources.download.minecraft.net/";
    private static final String MOJANG_VERSION_MANIFEST =
            "https://launchermeta.mojang.com/mc/game/version_manifest_v2.json";

    // Cached for the process lifetime — the manifest doesn't move often and we may need
    // it twice in one launch (once for the profile, once for its inheritsFrom parent).
    private static volatile JSONObject sManifestCache;

    public void start(@Nullable Activity activity, @Nullable JMinecraftVersionList.Version version,
                      @NonNull String realVersion,
                      @NonNull AsyncMinecraftDownloader.DoneListener listener) {
        sExecutorService.execute(() -> {
            try {
                ProgressLayout.setProgress(ProgressLayout.DOWNLOAD_MINECRAFT, 0, R.string.newdl_starting);

                File versionJsonFile = new File(Tools.DIR_HOME_VERSION,
                        realVersion + File.separator + realVersion + ".json");
                if (!versionJsonFile.canRead()) {
                    tryFetchVersionJson(realVersion);
                }
                if (!versionJsonFile.canRead()) {
                    throw new IOException("Version JSON not found for " + realVersion
                            + " and not present in the Mojang manifest. Use the in-app"
                            + " profile installer (e.g. Create Fabric profile) to write it first.");
                }

                JMinecraftVersionList.Version verInfo = Tools.GLOBAL_GSON.fromJson(
                        Tools.read(versionJsonFile), JMinecraftVersionList.Version.class);

                // Walk inheritsFrom to find the vanilla root (where client jar + asset index live).
                JMinecraftVersionList.Version rootInfo = verInfo;
                String rootId = realVersion;
                while (Tools.isValidString(rootInfo.inheritsFrom)) {
                    File inheritedJsonFile = new File(Tools.DIR_HOME_VERSION,
                            rootInfo.inheritsFrom + File.separator + rootInfo.inheritsFrom + ".json");
                    if (!inheritedJsonFile.canRead()) {
                        tryFetchVersionJson(rootInfo.inheritsFrom);
                    }
                    if (!inheritedJsonFile.canRead()) {
                        Log.w(TAG, "Inherited version JSON not found: " + rootInfo.inheritsFrom);
                        break;
                    }
                    rootId = rootInfo.inheritsFrom;
                    rootInfo = Tools.GLOBAL_GSON.fromJson(
                            Tools.read(inheritedJsonFile), JMinecraftVersionList.Version.class);
                }

                if (verInfo.javaVersion == null && rootInfo.javaVersion != null) {
                    verInfo.javaVersion = rootInfo.javaVersion;
                }

                // Mojang client jar lives at the root (vanilla) version.
                ensureClientJar(rootInfo, rootId);

                // Libraries: download for every node in the inheritance chain. Same file path
                // dedup ensures we never download the same artifact twice.
                downloadMissingLibraries(verInfo);
                if (rootInfo != verInfo) {
                    downloadMissingLibraries(rootInfo);
                }

                // Assets live on the root version.
                try {
                    ensureAssets(rootInfo);
                } catch (JSONException e) {
                    Log.w(TAG, "Asset index parsing failed; assets may be incomplete", e);
                }

                if (activity != null && !NewJREUtil.installNewJreIfNeeded(activity, verInfo)) {
                    throw new RuntimeException(activity.getString(R.string.exception_failed_to_unpack_jre17));
                }

                listener.onDownloadDone();
            } catch (Exception e) {
                listener.onDownloadFailed(e);
            }
            ProgressLayout.clearProgress(ProgressLayout.DOWNLOAD_MINECRAFT);
        });
    }

    /**
     * If <gameDir>/versions/<id>/<id>.json is missing and Mojang lists this version in its
     * manifest, fetch it. Silent no-op for unknown ids (Fabric/Forge profile ids etc.) —
     * those JSONs are written by their respective installers, not by this method.
     */
    private static void tryFetchVersionJson(String versionId) {
        File jsonFile = new File(Tools.DIR_HOME_VERSION + "/" + versionId + "/" + versionId + ".json");
        if (jsonFile.isFile() && jsonFile.length() > 0) return;
        try {
            JSONObject manifest = loadMojangManifest();
            JSONArray versions = manifest.getJSONArray("versions");
            for (int i = 0; i < versions.length(); i++) {
                JSONObject v = versions.getJSONObject(i);
                if (versionId.equals(v.optString("id"))) {
                    String url = v.optString("url", null);
                    if (url == null || url.isEmpty()) break;
                    ProgressLayout.setProgress(ProgressLayout.DOWNLOAD_MINECRAFT, 2, R.string.newdl_starting);
                    DownloadUtils.downloadFile(url, jsonFile);
                    return;
                }
            }
            Log.w(TAG, "Version " + versionId + " not found in Mojang manifest");
        } catch (IOException | JSONException e) {
            Log.w(TAG, "Failed to auto-fetch version JSON for " + versionId, e);
        }
    }

    private static JSONObject loadMojangManifest() throws IOException, JSONException {
        JSONObject cached = sManifestCache;
        if (cached != null) return cached;
        synchronized (MinecraftDownloader.class) {
            if (sManifestCache != null) return sManifestCache;
            sManifestCache = new JSONObject(DownloadUtils.downloadString(MOJANG_VERSION_MANIFEST));
            return sManifestCache;
        }
    }

    private static void ensureClientJar(JMinecraftVersionList.Version rootInfo, String rootId) throws IOException {
        if (rootInfo == null || rootInfo.downloads == null) return;
        MinecraftClientInfo client = rootInfo.downloads.get("client");
        if (client == null || client.url == null || client.url.isEmpty()) return;
        File clientJar = new File(Tools.DIR_HOME_VERSION + "/" + rootId + "/" + rootId + ".jar");
        if (clientJar.isFile() && clientJar.length() > 0) return;
        ProgressLayout.setProgress(ProgressLayout.DOWNLOAD_MINECRAFT, 5, R.string.newdl_starting);
        DownloadUtils.downloadFile(client.url, clientJar);
    }

    private static void downloadMissingLibraries(JMinecraftVersionList.Version info) {
        if (info == null || info.libraries == null) return;
        int total = info.libraries.length;
        for (int i = 0; i < total; i++) {
            DependentLibrary lib = info.libraries[i];
            if (lib == null || lib.name == null) continue;
            // Skip LWJGL: Amethyst bundles an Android-compatible build under
            // app_pojavlauncher/src/main/assets/components/lwjgl3/. Pulling Mojang's
            // desktop LWJGL on top causes "Incompatible Java and native library versions".
            if (lib.name.startsWith("org.lwjgl")) continue;
            // macOS-only AWT bridge, never relevant on Android.
            if (lib.name.startsWith("ca.weblite:java-objc-bridge")) continue;
            if (!Tools.checkRules(lib.rules)) continue;
            String relPath = Tools.artifactToPath(lib);
            File outFile = new File(Tools.DIR_HOME_LIBRARY, relPath);
            if (outFile.isFile() && outFile.length() > 0) continue;
            String url = resolveLibraryUrl(lib, relPath);
            if (url == null) continue;
            ProgressLayout.setProgress(ProgressLayout.DOWNLOAD_MINECRAFT,
                    10 + (int) (((float) i / total) * 20f),
                    R.string.newdl_starting);
            try {
                DownloadUtils.downloadFile(url, outFile);
            } catch (IOException e) {
                Log.w(TAG, "Failed to download library " + lib.name + " from " + url, e);
            }
        }
    }

    private static String resolveLibraryUrl(DependentLibrary lib, String relPath) {
        // Mojang vanilla libraries put the URL at downloads.artifact.url.
        if (lib.downloads != null && lib.downloads.artifact != null
                && lib.downloads.artifact.url != null && !lib.downloads.artifact.url.isEmpty()) {
            return lib.downloads.artifact.url;
        }
        // Fabric/Forge/Quilt libraries opt into a non-Mojang Maven via lib.url and we join
        // the standard Maven path onto it.
        String base = lib.url;
        if (base == null || base.isEmpty()) return null;
        if (!base.endsWith("/")) base = base + "/";
        return base + relPath;
    }

    private static void ensureAssets(JMinecraftVersionList.Version rootInfo) throws IOException, JSONException {
        if (rootInfo == null || rootInfo.assetIndex == null) return;
        String indexId = rootInfo.assetIndex.id;
        if (indexId == null || indexId.isEmpty()) return;

        File indexFile = new File(Tools.ASSETS_PATH + "/indexes/" + indexId + ".json");
        if (!indexFile.isFile() || indexFile.length() == 0) {
            if (rootInfo.assetIndex.url == null) return;
            ProgressLayout.setProgress(ProgressLayout.DOWNLOAD_MINECRAFT, 30, R.string.newdl_starting);
            DownloadUtils.downloadFile(rootInfo.assetIndex.url, indexFile);
        }

        JSONObject indexJson = new JSONObject(Tools.read(indexFile.getAbsolutePath()));
        if (!indexJson.has("objects")) return;
        JSONObject objects = indexJson.getJSONObject("objects");
        int total = objects.length();
        int processed = 0;
        Iterator<String> keys = objects.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            processed++;
            JSONObject obj = objects.getJSONObject(key);
            String hash = obj.optString("hash", null);
            if (hash == null || hash.length() < 2) continue;
            String relPath = hash.substring(0, 2) + "/" + hash;
            File outFile = new File(Tools.ASSETS_PATH + "/objects/" + relPath);
            if (outFile.isFile() && outFile.length() > 0) continue;
            if (processed % 50 == 0) {
                ProgressLayout.setProgress(ProgressLayout.DOWNLOAD_MINECRAFT,
                        40 + (int) (((float) processed / total) * 60f),
                        R.string.newdl_starting);
            }
            try {
                DownloadUtils.downloadFile(MOJANG_ASSET_BASE + relPath, outFile);
            } catch (IOException e) {
                Log.w(TAG, "Failed to download asset " + key + " (" + hash + ")", e);
            }
        }
    }
}
