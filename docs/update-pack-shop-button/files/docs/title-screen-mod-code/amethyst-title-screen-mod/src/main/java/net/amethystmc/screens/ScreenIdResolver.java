package net.amethystmc.screens;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.MappingResolver;
import net.minecraft.client.gui.screens.Screen;

/**
 * Determines which {@link ScreensConfig.ScreenRule} (if any) applies to a given screen.
 *
 * <p>Resolution order:
 * <ol>
 *   <li>{@link ScreensConfig#classMap} lookup using the runtime FQN (named in dev,
 *       intermediary in prod).</li>
 *   <li>{@link ScreensConfig#classMap} lookup using the intermediary FQN, obtained via
 *       {@link MappingResolver#unmapClassName(String, String)}. This lets a single
 *       classMap entry keyed by an intermediary name like {@code net.minecraft.class_442}
 *       match in both dev and prod — and also lets a mojmap-keyed entry continue to
 *       work in dev.</li>
 *   <li>Auto-derive from the screen's class simple name in {@code snake_case}. Works
 *       in dev ({@code TitleScreen} → {@code title_screen}) but is degenerate in prod
 *       where simple names look like {@code class_442} — add a classMap entry for any
 *       screen you want to address by a friendly id in prod.</li>
 * </ol>
 */
public final class ScreenIdResolver {
    private ScreenIdResolver() {
    }

    public static String resolve(Screen screen, ScreensConfig config) {
        if (screen == null) return null;
        Class<?> clazz = screen.getClass();
        String runtimeFqn = clazz.getName();
        if (config != null) {
            String mapped = config.mappedScreenId(runtimeFqn);
            if (mapped == null || mapped.isBlank()) {
                String intermediaryFqn = toIntermediary(runtimeFqn);
                if (intermediaryFqn != null && !intermediaryFqn.equals(runtimeFqn)) {
                    mapped = config.mappedScreenId(intermediaryFqn);
                }
            }
            if (mapped != null && !mapped.isBlank()) return mapped;
        }
        return camelToSnake(clazz.getSimpleName());
    }

    /**
     * Converts a runtime class FQN to its intermediary form. In a prod (intermediary)
     * runtime this is a no-op; in a dev (named) runtime it maps named → intermediary.
     * Returns the input unchanged if Fabric's mapping resolver is unavailable or the
     * name has no mapping.
     */
    static String toIntermediary(String runtimeFqn) {
        if (runtimeFqn == null) return null;
        try {
            MappingResolver resolver = FabricLoader.getInstance().getMappingResolver();
            return resolver.unmapClassName("intermediary", runtimeFqn);
        } catch (Throwable ignored) {
            return runtimeFqn;
        }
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
