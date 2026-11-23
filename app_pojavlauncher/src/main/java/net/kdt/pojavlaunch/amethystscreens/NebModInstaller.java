package net.kdt.pojavlaunch.amethystscreens;

import android.content.Context;
import android.util.Log;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Installs the single bundled NEB client jar before the embedded Java runtime starts. Since
 * solecraft.9 amethyst-neb.jar nests the Fabric API modules it needs, so no separate API jar is installed.
 */
public final class NebModInstaller {
    private static final String NEB = "amethyst-neb.jar";
    /** Separate Fabric API copy that APKs before solecraft.9 installed next to NEB. */
    private static final String RETIRED_API = "fabric-api-neb.jar";
    /** Fabric API modules nested inside amethyst-neb.jar. */
    private static final Set<String> NESTED_API_MODULES = Set.of("fabric-api-base", "fabric-networking-api-v1",
        "fabric-lifecycle-events-v1", "fabric-key-binding-api-v1", "fabric-command-api-v2");
    private static final Pattern DEPENDS = Pattern.compile("\"depends\"\\s*:\\s*\\{([^}]*)\\}");
    private static final Pattern KEY = Pattern.compile("\"([A-Za-z0-9_.\\-]+)\"\\s*:");
    private NebModInstaller() {}

    /** True means the APK manages NEB; it must not install the legacy cache mod as well. */
    public static boolean installIfBundled(Context context, File gameDir, String version) {
        String prefix = "amethyst_screens_mod/mods/" + version + "/";
        try (InputStream probe = context.getAssets().open(prefix + NEB)) { /* asset availability */ }
        catch (IOException absent) { return false; }
        File mods = new File(gameDir, "mods");
        if (!mods.isDirectory() && !mods.mkdirs()) return true;
        File target = new File(mods, NEB);
        if (!copy(context, prefix + NEB, target, "neb-fabric")) return true;
        File[] existing = mods.listFiles();
        if (existing != null) for (File file : existing) {
            if (file.equals(target) || !file.getName().endsWith(".jar")) continue;
            if (file.getName().startsWith("solecraft-chunk-cache") || hasId(file, "solecraft_chunk_cache") || hasId(file, "neb-fabric")) {
                disable(mods, file, "duplicate cache mod");
            }
        }
        retireSeparateApi(mods, target);
        return true;
    }

    /** Disables the API copy older APKs installed, unless another installed mod still needs Fabric API. */
    private static void retireSeparateApi(File mods, File neb) {
        File api = new File(mods, RETIRED_API);
        if (!api.isFile() || !hasId(api, "fabric-api")) return;
        File[] existing = mods.listFiles();
        if (existing != null) for (File file : existing) {
            if (file.equals(api) || file.equals(neb) || !file.getName().endsWith(".jar")) continue;
            if (needsFabricApi(file)) return;
        }
        disable(mods, api, "separate Fabric API copy");
    }

    /** Preserves the old bytes for rollback; Fabric ignores files without the .jar suffix. */
    private static void disable(File mods, File file, String what) {
        File disabled = new File(mods, file.getName() + ".disabled-by-neb");
        if (disabled.exists()) disabled = new File(mods, file.getName() + ".disabled-by-neb-" + System.nanoTime());
        if (!file.renameTo(disabled)) Log.w("AmethystMods", "Could not disable " + what + " " + file, null);
    }

    /** True when a mod depends on full Fabric API, legacy "fabric", or a module NEB does not nest. */
    static boolean needsFabricApi(File file) {
        String json = modJson(file);
        if (json == null) return false;
        Matcher depends = DEPENDS.matcher(json);
        if (!depends.find()) return false;
        Matcher key = KEY.matcher(depends.group(1));
        while (key.find()) {
            String id = key.group(1);
            if (id.equals("fabric-api") || id.equals("fabric") || (id.startsWith("fabric-") && !NESTED_API_MODULES.contains(id))) return true;
        }
        return false;
    }

    private static boolean hasId(File file, String id) {
        String json = modJson(file);
        return json != null && Pattern.compile("\"id\"\\s*:\\s*\"" + Pattern.quote(id) + "\"").matcher(json).find();
    }

    private static String modJson(File file) {
        try (ZipFile jar = new ZipFile(file)) {
            ZipEntry entry = jar.getEntry("fabric.mod.json");
            if (entry == null || entry.getSize() > 65536) return null;
            try (InputStream input = jar.getInputStream(entry); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096]; int length, total = 0;
                while ((length = input.read(buffer)) != -1) {
                    if ((total += length) > 65536) return null;
                    bytes.write(buffer, 0, length);
                }
                return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (IOException invalid) { return null; }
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
