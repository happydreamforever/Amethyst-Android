package net.kdt.pojavlaunch.modloaders;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.utils.FileUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;

public class FabriclikeDownloadTask implements Runnable, Tools.DownloaderFeedback{
    private final ModloaderDownloadListener mModloaderDownloadListener;
    private final FabriclikeUtils mUtils;
    private final String mGameVersion;
    private final String mLoaderVersion;
    private final boolean mCreateProfile;
    public FabriclikeDownloadTask(ModloaderDownloadListener modloaderDownloadListener, FabriclikeUtils utils, String mGameVersion, String mLoaderVersion, boolean mCreateProfile) {
        this.mModloaderDownloadListener = modloaderDownloadListener;
        this.mUtils = utils;
        this.mGameVersion = mGameVersion;
        this.mLoaderVersion = mLoaderVersion;
        this.mCreateProfile = mCreateProfile;
    }

    @Override
    public void run() {
        ProgressKeeper.submitProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.fabric_dl_progress);
        try {
            if(runCatching()) mModloaderDownloadListener.onDownloadFinished(null);
            else mModloaderDownloadListener.onDataNotAvailable();
        }catch (IOException e) {
            mModloaderDownloadListener.onDownloadError(e);
        }
        ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
    }

    private boolean runCatching() throws IOException{
        String fabricJson = DownloadUtils.downloadString(mUtils.createJsonDownloadUrl(mGameVersion, mLoaderVersion));
        String versionId;
        JSONObject fabricJsonObject;
        try {
            fabricJsonObject = new JSONObject(fabricJson);
            versionId = fabricJsonObject.getString("id");
        }catch (JSONException e) {
            e.printStackTrace();
            return false;
        }
        File versionJsonDir = new File(Tools.DIR_HOME_VERSION, versionId);
        File versionJsonFile = new File(versionJsonDir, versionId+".json");
        FileUtils.ensureDirectory(versionJsonDir);
        Tools.write(versionJsonFile.getAbsolutePath(), fabricJson);
        try {
            downloadLibraries(fabricJsonObject);
        } catch (JSONException e) {
            e.printStackTrace();
            return false;
        }
        if(mCreateProfile) {
            LauncherProfiles.load();
            MinecraftProfile fabricProfile = new MinecraftProfile();
            fabricProfile.lastVersionId = versionId;
            fabricProfile.name = mUtils.getName();
            fabricProfile.icon = mUtils.getIconName();
            LauncherProfiles.insertMinecraftProfile(fabricProfile);
            LauncherProfiles.write();
        }
        return true;
    }

    private void downloadLibraries(JSONObject fabricJsonObject) throws IOException, JSONException {
        if (!fabricJsonObject.has("libraries")) return;
        JSONArray libraries = fabricJsonObject.getJSONArray("libraries");
        int total = libraries.length();
        for (int i = 0; i < total; i++) {
            JSONObject lib = libraries.getJSONObject(i);
            String name = lib.optString("name", null);
            if (name == null) continue;
            String[] coords = name.split(":");
            if (coords.length < 3) continue;
            String relPath = coords[0].replace('.', '/') + "/" + coords[1] + "/" + coords[2]
                    + "/" + coords[1] + "-" + coords[2] + ".jar";
            File outFile = new File(Tools.DIR_HOME_LIBRARY, relPath);
            if (outFile.isFile() && outFile.length() > 0) continue;
            // Skip Mojang vanilla libraries (no lib.url): Amethyst bundles Android-compatible
            // LWJGL/OpenAL/etc., and pulling the upstream desktop builds in causes a native
            // version mismatch at launch. Fabric loader/mixin/asm entries always set lib.url
            // to maven.fabricmc.net, so they still go through.
            String baseUrl = lib.optString("url", null);
            if (baseUrl == null || baseUrl.isEmpty()) continue;
            if (!baseUrl.endsWith("/")) baseUrl = baseUrl + "/";
            ProgressKeeper.submitProgress(ProgressLayout.INSTALL_MODPACK,
                    (int) (((float) i / total) * 100f),
                    R.string.fabric_dl_progress, name);
            DownloadUtils.downloadFile(baseUrl + relPath, outFile);
        }
    }

    @Override
    public void updateProgress(int curr, int max) {
        int progress100 = (int)(((float)curr / (float)max)*100f);
        ProgressKeeper.submitProgress(ProgressLayout.INSTALL_MODPACK, progress100, R.string.fabric_dl_progress, mUtils.getName());
    }
}
