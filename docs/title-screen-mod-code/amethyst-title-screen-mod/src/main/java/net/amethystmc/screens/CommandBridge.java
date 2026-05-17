package net.amethystmc.screens;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Reader side of the file-based command queue described in
 * {@code org.lwjgl.glfw.AmethystCommandQueue} (launcher side). Each tick the
 * mod's MinecraftMixin calls {@link #drain()} to pick up any commands the
 * launcher published, deletes the file, and returns the contents.
 *
 * <p>We can't share Java statics with the launcher because Knot's classloader
 * lives in a different JVM than the Android Dalvik VM. Going through the
 * filesystem (shared cache dir via the TMPDIR env var) sidesteps the
 * classloader / JVM split entirely. Cost is one {@code listFiles} per tick
 * on an almost-always-empty dir -- a few microseconds.
 */
public final class CommandBridge {
    private static final String DIR_NAME = "amethyst-cmd";
    private static final File QUEUE_DIR = resolveQueueDir();
    private static boolean loggedAvailability = false;

    private CommandBridge() {
    }

    public static boolean isAvailable() {
        return QUEUE_DIR != null;
    }

    public static File queueDir() {
        return QUEUE_DIR;
    }

    /**
     * Atomically claim and read every queued command. Files matching
     * {@code *.cmd} are renamed into a sibling directory before reading so
     * the launcher can't see a half-deleted entry, and so a slow read
     * doesn't make us return the same command twice on the next tick.
     */
    public static List<String> drain() {
        List<String> out = new ArrayList<>();
        if (QUEUE_DIR == null || !QUEUE_DIR.isDirectory()) return out;
        File[] files = QUEUE_DIR.listFiles((d, name) -> name.endsWith(".cmd"));
        if (files == null || files.length == 0) return out;
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (File f : files) {
            String cmd;
            try {
                cmd = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
            } catch (IOException e) {
                System.err.println("[amethyst-screens] CommandBridge: read failed for "
                        + f + ": " + e);
                continue;
            } finally {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
            if (!cmd.isEmpty()) out.add(cmd);
        }
        return out;
    }

    public static void logAvailabilityOnce() {
        if (loggedAvailability) return;
        loggedAvailability = true;
        System.err.println("[amethyst-screens] CommandBridge: dir=" + QUEUE_DIR
                + " (TMPDIR=" + System.getenv("TMPDIR") + ")");
    }

    private static File resolveQueueDir() {
        String tmpdir = System.getenv("TMPDIR");
        if (tmpdir == null || tmpdir.isEmpty()) return null;
        return new File(tmpdir, DIR_NAME);
    }
}
