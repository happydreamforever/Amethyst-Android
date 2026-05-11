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

import java.io.File;
import java.io.IOException;

public class MinecraftDownloader {

    /**
     * Start the game version process on the global executor service.
     * No downloads are performed — all game files are assumed to be present locally.
     * Only reads local version JSON and installs bundled JRE if needed.
     *
     * @param activity Activity, used for automatic installation of JRE if needed
     * @param version The JMinecraftVersionList.Version from the version list, if available
     * @param realVersion The version ID (necessary)
     * @param listener The download status listener
     */
    public void start(@Nullable Activity activity, @Nullable JMinecraftVersionList.Version version,
                      @NonNull String realVersion,
                      @NonNull AsyncMinecraftDownloader.DoneListener listener) {
        sExecutorService.execute(() -> {
            try {
                ProgressLayout.setProgress(ProgressLayout.DOWNLOAD_MINECRAFT, 0, R.string.newdl_starting);

                // Read local version JSON
                File versionJsonFile = new File(Tools.DIR_HOME_VERSION,
                        realVersion + File.separator + realVersion + ".json");

                if (!versionJsonFile.canRead()) {
                    throw new IOException("Version JSON not found for " + realVersion
                            + ". Please copy the Minecraft files manually to the correct location.");
                }

                JMinecraftVersionList.Version verInfo = Tools.GLOBAL_GSON.fromJson(
                        Tools.read(versionJsonFile), JMinecraftVersionList.Version.class);

                // Walk the inheritance chain to find the root version info (for JRE version detection)
                JMinecraftVersionList.Version currentInfo = verInfo;
                while (Tools.isValidString(currentInfo.inheritsFrom)) {
                    File inheritedJsonFile = new File(Tools.DIR_HOME_VERSION,
                            currentInfo.inheritsFrom + File.separator + currentInfo.inheritsFrom + ".json");
                    if (!inheritedJsonFile.canRead()) {
                        Log.w("MinecraftDownloader", "Inherited version JSON not found: " + currentInfo.inheritsFrom);
                        break;
                    }
                    currentInfo = Tools.GLOBAL_GSON.fromJson(
                            Tools.read(inheritedJsonFile), JMinecraftVersionList.Version.class);
                }

                // Propagate javaVersion from parent if missing (e.g. Forge/Fabric inherits it)
                if (verInfo.javaVersion == null && currentInfo.javaVersion != null) {
                    verInfo.javaVersion = currentInfo.javaVersion;
                }

                // Fetch any libraries listed in this profile's JSON that aren't on disk yet.
                // Necessary for Fabric/Forge/etc. profiles whose installer wrote the json but
                // not the loader jars — without this the launch classpath silently skips them
                // and the JVM fails with ClassNotFoundException on the mainClass.
                downloadMissingLibraries(verInfo);

                // Install bundled JRE from APK assets if needed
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

    private static void downloadMissingLibraries(JMinecraftVersionList.Version verInfo) {
        if (verInfo == null || verInfo.libraries == null) return;
        int total = verInfo.libraries.length;
        for (int i = 0; i < total; i++) {
            DependentLibrary lib = verInfo.libraries[i];
            if (lib == null || lib.name == null) continue;
            String relPath = Tools.artifactToPath(lib);
            File outFile = new File(Tools.DIR_HOME_LIBRARY, relPath);
            if (outFile.isFile() && outFile.length() > 0) continue;
            String url = resolveLibraryUrl(lib, relPath);
            if (url == null) continue;
            ProgressLayout.setProgress(ProgressLayout.DOWNLOAD_MINECRAFT,
                    (int) (((float) i / total) * 100f),
                    R.string.newdl_starting);
            try {
                DownloadUtils.downloadFile(url, outFile);
            } catch (IOException e) {
                Log.w("MinecraftDownloader",
                        "Failed to download library " + lib.name + " from " + url, e);
            }
        }
    }

    private static String resolveLibraryUrl(DependentLibrary lib, String relPath) {
        // Only download libraries that explicitly opt into a non-Mojang Maven repo via lib.url
        // (Fabric/Forge/etc. set this to maven.fabricmc.net, files.minecraftforge.net, ...).
        // Vanilla Mojang libraries leave lib.url empty and put the URL at downloads.artifact.url
        // — Amethyst ships its own Android-compatible LWJGL, OpenAL, etc., so downloading the
        // upstream desktop builds breaks the native classpath ("Incompatible Java and native
        // library versions detected", libopenal.so wanting libdl.so.2 that Android doesn't have).
        String base = lib.url;
        if (base == null || base.isEmpty()) return null;
        if (!base.endsWith("/")) base = base + "/";
        return base + relPath;
    }
}
