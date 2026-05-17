package net.amethystmc.screens;

import java.lang.reflect.Method;

/**
 * Reflective accessor for {@code org.lwjgl.glfw.AmethystCommandQueue}, the
 * launcher-side queue that on-screen "send command" buttons push to. The
 * queue class lives in the parent classloader (it ships with the Android app,
 * not with the mod), so we can't compile against it directly. Using
 * reflection keeps the mod buildable standalone and lets it degrade
 * gracefully when run under a launcher that doesn't ship the queue (no
 * bridge present, mod just no-ops).
 */
public final class CommandBridge {
    private static final Method POLL;

    static {
        Method m = null;
        Throwable failure = null;
        try {
            Class<?> c = Class.forName("org.lwjgl.glfw.AmethystCommandQueue");
            m = c.getMethod("poll");
            System.err.println("[amethyst-screens] CommandBridge: found AmethystCommandQueue,"
                    + " classLoader=" + c.getClassLoader());
        } catch (Throwable t) {
            failure = t;
        }
        POLL = m;
        if (POLL == null) {
            System.err.println("[amethyst-screens] CommandBridge: AmethystCommandQueue not visible"
                    + " from mod classloader -- on-screen command buttons will silently no-op."
                    + " cause=" + failure);
        }
    }

    private CommandBridge() {
    }

    public static boolean isAvailable() {
        return POLL != null;
    }

    public static String poll() {
        if (POLL == null) return null;
        try {
            return (String) POLL.invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }
}
