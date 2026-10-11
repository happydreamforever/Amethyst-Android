package net.amethystmc.screens;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Top-level config for the Amethyst screens mod. Mapped from
 * {@code <gameDir>/config/amethyst-screens.json} (or the bundled default at
 * {@code assets/amethyst_screens/screens.default.json}) by Gson.
 *
 * <p>The same shape was previously {@code TitleScreenConfig}. The schema is bumped
 * to {@code 2} because two new top-level fields exist:
 * <ul>
 *   <li>{@link #defaults} — visual transformations applied across every screen.</li>
 *   <li>{@link #classMap} — optional FQN → screen-id rename map. Screen ids are
 *       otherwise auto-derived from the class simple name in {@code snake_case}.</li>
 * </ul>
 *
 * <p>Everything else — the {@link ScreenRule}, {@link ButtonRule}, {@link Axis},
 * {@link Action}, {@link LogoRule} inner classes — is unchanged from schema 1, so
 * old configs that don't use {@code defaults} / {@code classMap} still work.
 */
public final class ScreensConfig {
    private static final Gson GSON = new Gson();
    private static final String CONFIG_FILE = "amethyst-screens.json";
    private static final String DEFAULT_RESOURCE = "/assets/amethyst_screens/screens.default.json";

    public int schema = 2;
    public boolean enabled = true;
    public Defaults defaults;
    public Map<String, String> classMap;
    public List<ScreenRule> screens = Collections.emptyList();

    public static ScreensConfig disabled() {
        ScreensConfig config = new ScreensConfig();
        config.enabled = false;
        return config;
    }

    public static ScreensConfig load() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve(CONFIG_FILE);
        if (Files.isRegularFile(configPath)) {
            try (Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
                return normalize(GSON.fromJson(reader, ScreensConfig.class));
            } catch (IOException | JsonSyntaxException exception) {
                System.err.println("[amethyst-screens] Failed to load " + configPath + ": " + exception.getMessage());
            }
        }

        try (InputStream stream = ScreensConfig.class.getResourceAsStream(DEFAULT_RESOURCE)) {
            if (stream == null) {
                return disabled();
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return normalize(GSON.fromJson(reader, ScreensConfig.class));
            }
        } catch (IOException | JsonSyntaxException exception) {
            System.err.println("[amethyst-screens] Failed to load bundled config: " + exception.getMessage());
            return disabled();
        }
    }

    public ScreenRule screen(String id) {
        for (ScreenRule screen : safeScreens()) {
            if (id != null && id.equals(screen.id)) {
                return screen;
            }
        }
        return null;
    }

    public List<ScreenRule> safeScreens() {
        return screens == null ? Collections.emptyList() : screens;
    }

    public Defaults safeDefaults() {
        return defaults == null ? Defaults.EMPTY : defaults;
    }

    public String mappedScreenId(String classFqn) {
        if (classMap == null || classFqn == null) return null;
        return classMap.get(classFqn);
    }

    private static ScreensConfig normalize(ScreensConfig config) {
        return config == null ? disabled() : config;
    }

    /**
     * Global visual transformations applied uniformly across every screen the mod
     * touches. Each field is independently optional — null means "leave alone".
     *
     * <p>Used by {@code GuiGraphicsTextMixin}, {@code AbstractWidgetMixin}, and the
     * default-applier helpers.
     */
    public static final class Defaults {
        public static final Defaults EMPTY = new Defaults();

        /** Multiplier for every button's width and height. {@code null} = leave alone. */
        public Float buttonScale;
        /** Multiplier for every screen-rendered string's font size. {@code null} = leave alone. */
        public Float fontScale;
        /** String appended to every visible word. {@code null} = none. */
        public String textSuffix;
        /** String prepended to every visible word. {@code null} = none. */
        public String textPrefix;
        /** When {@code true}, uppercase every visible glyph. */
        public Boolean uppercase;

        public float buttonScaleOr(float fallback) {
            return buttonScale == null ? fallback : buttonScale;
        }

        public float fontScaleOr(float fallback) {
            return fontScale == null ? fallback : fontScale;
        }

        public boolean hasButtonScale() {
            return buttonScale != null && Math.abs(buttonScale - 1.0f) > 1e-6f;
        }

        public boolean hasFontScale() {
            return fontScale != null && Math.abs(fontScale - 1.0f) > 1e-6f;
        }

        public boolean hasTextTransform() {
            return (textSuffix != null && !textSuffix.isEmpty())
                    || (textPrefix != null && !textPrefix.isEmpty())
                    || Boolean.TRUE.equals(uppercase);
        }
    }

    public static final class ScreenRule {
        public String id;
        public List<ButtonRule> buttons = Collections.emptyList();
        public LogoRule logo;

        public List<ButtonRule> safeButtons() {
            return buttons == null ? Collections.emptyList() : buttons;
        }
    }

    public static final class LogoRule {
        public String mode = "vanilla";
        public String text;
        public Integer color;
        public Integer y;
        public boolean animated;

        public boolean isVanilla() {
            return mode == null || "vanilla".equalsIgnoreCase(mode);
        }

        public boolean isHide() {
            return "hide".equalsIgnoreCase(mode);
        }

        public boolean isText() {
            return "text".equalsIgnoreCase(mode);
        }
    }

    public static final class ButtonRule {
        public String id;
        public String mode = "add";
        public String matchTranslationKey;
        public String label;
        public Axis x;
        public Axis y;
        public Integer width;
        public Integer height;
        public Action action;

        /**
         * Passthrough mode: the rule is documentation-only. The applier logs it and
         * moves on; the vanilla button is left untouched. Use this as a template
         * entry in the shipped config so developers can see every screen's buttons
         * and flip a single rule to {@code hide} / {@code replace} / {@code add}
         * when they want to customize.
         */
        public boolean isVanilla() {
            return "vanilla".equalsIgnoreCase(mode)
                    || "passthrough".equalsIgnoreCase(mode)
                    || "none".equalsIgnoreCase(mode)
                    || "ignore".equalsIgnoreCase(mode);
        }

        public boolean isAdd() {
            return "add".equalsIgnoreCase(mode);
        }

        public boolean isHide() {
            return "hide".equalsIgnoreCase(mode);
        }
    }

    public static final class Axis {
        public String anchor = "center";
        public int offset;
    }

    public static final class Action {
        public String type = "minecraft";
        public String name;
        public String url;

        /**
         * Target {@code host[:port]} for the {@code direct_connect} action.
         * Parsed by {@code ServerAddress.parseString}, so SRV-record syntax
         * ({@code host:port}) is accepted. Ignored by every other action.
         */
        public String address;
    }
}
