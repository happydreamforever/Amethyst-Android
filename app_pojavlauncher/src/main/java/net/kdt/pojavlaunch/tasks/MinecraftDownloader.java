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
}
