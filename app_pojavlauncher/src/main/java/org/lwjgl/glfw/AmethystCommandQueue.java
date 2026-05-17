package org.lwjgl.glfw;

import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * One-way bridge from the launcher's Android UI thread into the running
 * Minecraft client for chat commands. An on-screen "send command" button
 * enqueues its command string here; the Amethyst Screens mod runs a mixin
 * on {@code Minecraft.tick()} that drains the queue and dispatches each
 * entry directly via {@code player.connection.sendCommand(...)}.
 *
 * <p>The previous design opened the vanilla chat screen, typed each
 * character as a GLFW char event, and pressed Enter -- functional but
 * visibly flashed the chat input on every tap. Sending the command
 * straight to the server-bound connection skips the chat screen entirely.
 *
 * <p>This class lives under {@code org.lwjgl.glfw} on purpose: classes in
 * that package are loaded by the Android app's parent classloader, and
 * Knot (Fabric's classloader) delegates to it for non-mod classes -- so
 * the launcher and the mod see the SAME Class object and the same static
 * queue. The mod accesses it reflectively to avoid a compile-time
 * dependency on the launcher.
 */
public final class AmethystCommandQueue {
    private static final ConcurrentLinkedQueue<String> PENDING = new ConcurrentLinkedQueue<>();

    private AmethystCommandQueue() {
    }

    public static void enqueue(String command) {
        if (command == null || command.isEmpty()) return;
        PENDING.offer(command);
    }

    public static String poll() {
        return PENDING.poll();
    }
}
