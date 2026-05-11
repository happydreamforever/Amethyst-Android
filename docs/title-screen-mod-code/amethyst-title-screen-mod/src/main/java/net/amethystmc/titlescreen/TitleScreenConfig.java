package net.amethystmc.titlescreen;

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

public final class TitleScreenConfig {
    private static final Gson GSON = new Gson();
    private static final String CONFIG_FILE = "amethyst-title-screen.json";
    private static final String DEFAULT_RESOURCE = "/assets/amethyst_title_screen/title_screen.default.json";

    public int schema = 1;
    public boolean enabled = true;
    public List<ScreenRule> screens = Collections.emptyList();

    public static TitleScreenConfig disabled() {
        TitleScreenConfig config = new TitleScreenConfig();
        config.enabled = false;
        return config;
    }

    public static TitleScreenConfig load() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve(CONFIG_FILE);
        if (Files.isRegularFile(configPath)) {
            try (Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
                return normalize(GSON.fromJson(reader, TitleScreenConfig.class));
            } catch (IOException | JsonSyntaxException exception) {
                System.err.println("Failed to load " + configPath + ": " + exception.getMessage());
            }
        }

        try (InputStream stream = TitleScreenConfig.class.getResourceAsStream(DEFAULT_RESOURCE)) {
            if (stream == null) {
                return disabled();
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return normalize(GSON.fromJson(reader, TitleScreenConfig.class));
            }
        } catch (IOException | JsonSyntaxException exception) {
            System.err.println("Failed to load bundled title screen config: " + exception.getMessage());
            return disabled();
        }
    }

    public ScreenRule screen(String id) {
        for (ScreenRule screen : safeScreens()) {
            if (id.equals(screen.id)) {
                return screen;
            }
        }
        return null;
    }

    public List<ScreenRule> safeScreens() {
        return screens == null ? Collections.emptyList() : screens;
    }

    private static TitleScreenConfig normalize(TitleScreenConfig config) {
        return config == null ? disabled() : config;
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
        public String mode = "vanilla"; // "vanilla", "hide", "text"
        public String text;
        public Integer color;     // optional ARGB (e.g. 0xFFFFFFFF). Defaults to white.
        public Integer y;         // optional vertical offset from screen top. Defaults to 30.
        public boolean animated;  // true: pulse alpha over time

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
    }
}
