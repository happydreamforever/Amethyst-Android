package net.kdt.pojavlaunch.amethystscreens;

import android.content.Context;
import android.util.Log;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Installs the matched NEB client/API assets before the embedded Java runtime starts. */
public final class NebModInstaller {
    private static final String NEB = "amethyst-neb.jar";
    private static final String API = "fabric-api-neb.jar";
    private NebModInstaller() {}

    /** True means the APK manages NEB; it must not install the legacy cache mod as well. */
    public static boolean installIfBundled(Context context, File gameDir, String version) {
        String prefix = "amethyst_screens_mod/mods/" + version + "/";
        try (InputStream probe = context.getAssets().open(prefix + NEB)) { /* asset availability */ }
        catch (IOException absent) { return false; }
        File mods = new File(gameDir, "mods");
        if (!mods.isDirectory() && !mods.mkdirs()) return true;
        File[] existing = mods.listFiles();
        boolean hasApi = false;
        if (existing != null) for (File file : existing) if (file.getName().endsWith(".jar") && hasId(file, "fabric-api")) hasApi = true;
        if (!hasApi && !copy(context, prefix + API, new File(mods, API), "fabric-api")) return true;
        File target = new File(mods, NEB);
        if (!copy(context, prefix + NEB, target, "neb-fabric")) return true;
        existing = mods.listFiles();
        if (existing != null) for (File file : existing) {
            if (file.equals(target) || !file.getName().endsWith(".jar")) continue;
            if (file.getName().startsWith("solecraft-chunk-cache") || hasId(file, "solecraft_chunk_cache") || hasId(file, "neb-fabric")) {
                // Preserve the old bytes for rollback; Fabric ignores files without the .jar suffix.
                File disabled = new File(mods, file.getName() + ".disabled-by-neb");
                if (disabled.exists()) disabled = new File(mods, file.getName() + ".disabled-by-neb-" + System.nanoTime());
                if (!file.renameTo(disabled)) Log.w("AmethystMods", "Could not disable duplicate cache mod " + file, null);
            }
        }
        return true;
    }
    private static boolean hasId(File file, String id) {
        try (ZipFile jar = new ZipFile(file)) {
            ZipEntry entry = jar.getEntry("fabric.mod.json");
            if (entry == null || entry.getSize() > 65536) return false;
            try (InputStream input = jar.getInputStream(entry); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096]; int length, total = 0;
                while ((length = input.read(buffer)) != -1) {
                    if ((total += length) > 65536) return false;
                    bytes.write(buffer, 0, length);
                }
                return Pattern.compile("\"id\"\\s*:\\s*\"" + Pattern.quote(id) + "\"").matcher(new String(bytes.toByteArray(), StandardCharsets.UTF_8)).find();
            }
        } catch (IOException invalid) { return false; }
    }
    private static boolean copy(Context context, String asset, File target, String expectedId) {
        File temporary = null;
        try (InputStream input = context.getAssets().open(asset)) {
            temporary = File.createTempFile("neb-install-", ".tmp", target.getParentFile());
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[8192]; int length;
                while ((length = input.read(buffer)) != -1) output.write(buffer, 0, length);
                output.getFD().sync();
            }
            if (!hasId(temporary, expectedId)) throw new IOException("Invalid bundled mod " + asset);
            if (!temporary.renameTo(target)) {
                // Android normally replaces on rename; this also makes upgrades work in Windows JVM tests.
                File previous = new File(target.getParentFile(), target.getName() + ".previous-by-neb-" + System.nanoTime());
                if (!target.exists() || !target.renameTo(previous)) throw new IOException("Cannot preserve " + target);
                if (!temporary.renameTo(target)) {
                    previous.renameTo(target);
                    throw new IOException("Cannot replace " + target);
                }
            }
            return true;
        } catch (IOException failed) { Log.w("AmethystMods", "Could not install " + asset, failed); return false; }
        finally { if (temporary != null && temporary.exists()) temporary.delete(); }
    }
}
