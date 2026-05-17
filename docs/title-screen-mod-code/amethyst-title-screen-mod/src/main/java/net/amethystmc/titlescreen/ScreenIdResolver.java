package net.amethystmc.titlescreen;

import net.minecraft.client.gui.screens.Screen;

/**
 * Determines which {@link ScreensConfig.ScreenRule} (if any) applies to a given screen.
 *
 * <p>Resolution order:
 * <ol>
 *   <li>{@link ScreensConfig#classMap} lookup — explicit FQN → id remap, lets you give
 *       a friendlier short name like {@code "pause"} for {@code PauseScreen}.</li>
 *   <li>Auto-derive from the screen's class simple name in {@code snake_case}.
 *       {@code TitleScreen} → {@code title_screen}, {@code PauseScreen} → {@code pause_screen}.</li>
 * </ol>
 *
 * <p>The auto-derive layer means every screen subclass — Mojang's, modded, future
 * versions' — is reachable from JSON immediately, without enumerating class names
 * up-front.
 */
public final class ScreenIdResolver {
    private ScreenIdResolver() {
    }

    public static String resolve(Screen screen, ScreensConfig config) {
        if (screen == null) return null;
        Class<?> clazz = screen.getClass();
        if (config != null) {
            String mapped = config.mappedScreenId(clazz.getName());
            if (mapped != null && !mapped.isBlank()) return mapped;
        }
        return camelToSnake(clazz.getSimpleName());
    }

    /**
     * {@code TitleScreen} → {@code title_screen}, {@code SelectWorldScreen} → {@code select_world_screen},
     * {@code HTMLScreen} → {@code h_t_m_l_screen} (acronym handling kept simple — users can
     * remap via {@link ScreensConfig#classMap} if the auto-derived id is ugly).
     */
    static String camelToSnake(String name) {
        if (name == null || name.isEmpty()) return name;
        StringBuilder sb = new StringBuilder(name.length() + 4);
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c)) {
                if (i > 0) sb.append('_');
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
