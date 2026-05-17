package org.lwjgl.glfw;

import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One-way command bridge from the Android (Dalvik) launcher to the Minecraft
 * (OpenJDK) JVM that PojavLauncher hosts in the same process. We can't share
 * a Java static queue between the two: they run in distinct classloaders /
 * distinct JVMs, with cross-JVM communication routed through native code in
 * libpojavexec.so. Adding a new JNI bridge for one feature isn't worth it.
 *
 * <p>Instead we use file-based IPC. The launcher writes the command into a
 * temp file in the shared Android cache dir (TMPDIR, which both processes
 * inherit); a mod-side mixin polls the same directory every client tick and
 * dispatches each pending command via player.connection.sendCommand. Each
 * write is atomic: write to ".cmd.tmp", then renameTo("<id>.cmd") so the
 * reader never sees a half-written file.
 */
public final class AmethystCommandQueue {
    private static final String TAG = "amethyst-launcher";
    private static final String DIR_NAME = "amethyst-cmd";
    private static final AtomicLong COUNTER = new AtomicLong();

    private AmethystCommandQueue() {
    }

    public static void enqueue(String command) {
        if (command == null || command.isEmpty()) return;
        File dir = queueDir();
        if (dir == null) {
            Log.w(TAG, "AmethystCommandQueue: TMPDIR unset, dropping cmd=" + command);
            return;
        }
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "AmethystCommandQueue: could not create " + dir);
            return;
        }
        String name = COUNTER.incrementAndGet() + "-" + UUID.randomUUID();
        File tmp = new File(dir, name + ".cmd.tmp");
        File ready = new File(dir, name + ".cmd");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(command.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(TAG, "AmethystCommandQueue: write failed: " + e);
            return;
        }
        if (!tmp.renameTo(ready)) {
            Log.w(TAG, "AmethystCommandQueue: rename failed for " + tmp);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        Log.i(TAG, "AmethystCommandQueue: enqueued cmd=" + command + " at " + ready);
    }

    /**
     * The shared queue directory. Resolved from the {@code TMPDIR} env var,
     * which PojavLauncher sets to the app's private cache dir and propagates
     * to the embedded JVM, so both processes resolve to the same path.
     */
    private static File queueDir() {
        String tmpdir = System.getenv("TMPDIR");
        if (tmpdir == null || tmpdir.isEmpty()) return null;
        return new File(tmpdir, DIR_NAME);
    }
}
