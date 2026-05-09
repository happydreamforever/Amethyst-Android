package net.kdt.pojavlaunch.tasks;

import static net.kdt.pojavlaunch.PojavApplication.sExecutorService;
import static net.kdt.pojavlaunch.utils.DownloadUtils.downloadString;

import android.util.Log;

import androidx.annotation.Nullable;

import com.google.gson.JsonIOException;
import com.google.gson.JsonSyntaxException;
import com.google.gson.stream.JsonReader;

import net.kdt.pojavlaunch.JMinecraftVersionList;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;

/** Class getting the version list, and that's all really */
public class AsyncVersionList {

    public void getVersionList(@Nullable VersionDoneListener listener, boolean secondPass){
        sExecutorService.execute(() -> {
            File versionFile = new File(Tools.DIR_CACHE + "/version_list.json");
            JMinecraftVersionList versionList = null;

            // Try to load cached version list first
            try {
                versionList = Tools.GLOBAL_GSON.fromJson(new JsonReader(new FileReader(versionFile)), JMinecraftVersionList.class);
            } catch (FileNotFoundException e) {
                Log.i("AsyncVersionList", "No cached version list found");
            } catch (JsonIOException | JsonSyntaxException e) {
                Log.e("AsyncVersionList", "Cached version list corrupted", e);
                versionFile.delete();
            }

            // Try network refresh only if cache is missing or stale
            if (versionList == null || (System.currentTimeMillis() > versionFile.lastModified() + 86400000)) {
                try {
                    JMinecraftVersionList downloaded = downloadVersionList(LauncherPreferences.PREF_VERSION_REPOS);
                    if (downloaded != null) versionList = downloaded;
                } catch (Exception e) {
                    Log.e("AsyncVersionList", "Refreshing version list failed: " + e);
                }
            }

            // Scan locally installed versions and merge them in
            versionList = mergeLocalVersions(versionList);

            if(listener != null)
                listener.onVersionDone(versionList);
        });
    }

    /** Scan DIR_HOME_VERSION for locally installed version JSONs and merge them into the list */
    private JMinecraftVersionList mergeLocalVersions(@Nullable JMinecraftVersionList versionList) {
        File versionsDir = new File(Tools.DIR_HOME_VERSION);
        if (!versionsDir.isDirectory()) return versionList;

        File[] versionDirs = versionsDir.listFiles(File::isDirectory);
        if (versionDirs == null || versionDirs.length == 0) return versionList;

        // Build a set of already-known version IDs
        java.util.Set<String> knownIds = new java.util.HashSet<>();
        java.util.List<JMinecraftVersionList.Version> allVersions = new java.util.ArrayList<>();
        if (versionList != null && versionList.versions != null) {
            for (JMinecraftVersionList.Version v : versionList.versions) {
                knownIds.add(v.id);
                allVersions.add(v);
            }
        }

        // Add locally installed versions that aren't already in the list
        for (File dir : versionDirs) {
            String id = dir.getName();
            if (knownIds.contains(id)) continue;
            File jsonFile = new File(dir, id + ".json");
            if (!jsonFile.canRead()) continue;
            try {
                JMinecraftVersionList.Version localVer = Tools.GLOBAL_GSON.fromJson(
                        Tools.read(jsonFile), JMinecraftVersionList.Version.class);
                if (localVer != null) {
                    localVer.id = id; // ensure ID matches folder name
                    allVersions.add(localVer);
                    Log.i("AsyncVersionList", "Added local version: " + id);
                }
            } catch (Exception e) {
                Log.w("AsyncVersionList", "Failed to read local version " + id, e);
            }
        }

        if (allVersions.isEmpty()) return versionList;

        if (versionList == null) versionList = new JMinecraftVersionList();
        versionList.versions = allVersions.toArray(new JMinecraftVersionList.Version[0]);
        return versionList;
    }


    @SuppressWarnings("SameParameterValue")
    private JMinecraftVersionList downloadVersionList(String mirror){
        JMinecraftVersionList list = null;
        try{
            Log.i("ExtVL", "Syncing to external: " + mirror);
            String jsonString = downloadString(mirror);
            list = Tools.GLOBAL_GSON.fromJson(jsonString, JMinecraftVersionList.class);
            Log.i("ExtVL","Downloaded the version list, len=" + list.versions.length);

            // Then save the version list
            //TODO make it not save at times ?
            FileOutputStream fos = new FileOutputStream(Tools.DIR_CACHE + "/version_list.json");
            fos.write(jsonString.getBytes());
            fos.close();



        }catch (IOException e){
            Log.e("AsyncVersionList", e.toString());
        }
        return list;
    }

    /** Basic listener, acting as a callback */
    public interface VersionDoneListener{
        void onVersionDone(JMinecraftVersionList versions);
    }

}
