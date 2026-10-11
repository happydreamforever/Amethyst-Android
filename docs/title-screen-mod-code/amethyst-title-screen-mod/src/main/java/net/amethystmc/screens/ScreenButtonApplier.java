package net.amethystmc.screens;

import com.mojang.realmsclient.RealmsMainScreen;
import net.amethystmc.screens.mixin.ScreenAccessor;
import net.amethystmc.screens.solecraft.SolecraftAuthScreen;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Util;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reads {@link ScreensConfig} and applies the matching {@link ScreensConfig.ScreenRule}
 * to a given screen — hiding vanilla buttons, replacing them, or adding new ones. Pure
 * function over the (screen, screen-id, config) triple; no state.
 *
 * <p>This used to be {@code TitleScreenButtonApplier}, hardcoded to {@code TitleScreen}.
 * It now takes any {@link Screen} subclass and a string {@code screenId}. The id is
 * resolved by {@link ScreenIdResolver} (auto-derived from the class simple name, with
 * {@link ScreensConfig#classMap} as an optional rename layer).
 */
public final class ScreenButtonApplier {
    private static final String LOG_PREFIX = "[amethyst-screens]";

    private ScreenButtonApplier() {
    }

    public static void apply(Screen screen, String screenId, ScreensConfig config) {
        if (config == null || !config.enabled) return;
        if (screen == null || screenId == null) return;

        ScreensConfig.ScreenRule rule = config.screen(screenId);
        if (rule == null) return;

        ScreenAccessor access = (ScreenAccessor) screen;
        List<Button> currentButtons = findButtons(access);
        logFoundButtons(screenId, currentButtons);

        List<Button> buttonsToAdd = new ArrayList<>();
        Set<Button> buttonsToRemove = new LinkedHashSet<>();

        for (ScreensConfig.ButtonRule buttonRule : rule.safeButtons()) {
            if (buttonRule == null) continue;
            if (buttonRule.isVanilla()) {
                // Template / documentation-only entry. Skip without touching the vanilla button.
                continue;
            }
            Button target = findButtonByTranslationKey(currentButtons, buttonRule.matchTranslationKey);
            logRule(screenId, buttonRule, target);

            if (buttonRule.isAdd()) {
                buttonsToAdd.add(buildButton(screen, buttonRule, null, buttonRule.matchTranslationKey));
                continue;
            }
            if (target == null) continue;

            if (buttonRule.isHide()) {
                buttonsToRemove.add(target);
                continue;
            }

            // Replace mode. If the rule doesn't override the action, mutate
            // the vanilla button in place so its original click handler stays
            // bound -- the user is just relabeling / repositioning, not
            // changing behavior. Replacing the Button instance instead would
            // bind our generic runAction(...) which, for an unknown
            // translation key, falls through to "noop" and the click silently
            // does nothing. (See e.g. selectServer.direct, which isn't in
            // actionNameForKey's switch but still wants to open vanilla's
            // DirectJoinServerScreen.) If the rule does specify an action,
            // fall back to remove+rebuild so our action runs instead.
            if (buttonRule.action == null) {
                mutateButtonInPlace(screen, buttonRule, target);
                continue;
            }
            buttonsToRemove.add(target);
            buttonsToAdd.add(buildButton(screen, buttonRule, target, buttonRule.matchTranslationKey));
        }

        removeButtons(access, buttonsToRemove);
        for (Button button : buttonsToAdd) {
            access.amethyst$addRenderableWidget(button);
        }
        if (!buttonsToRemove.isEmpty() || !buttonsToAdd.isEmpty()) {
            System.err.println(LOG_PREFIX + " " + screenId
                    + " removed=" + buttonsToRemove.size()
                    + " added=" + buttonsToAdd.size());
        }
    }

    private static List<Button> findButtons(ScreenAccessor access) {
        List<Button> buttons = new ArrayList<>();
        for (GuiEventListener child : access.amethyst$getChildren()) {
            if (child instanceof Button button) {
                buttons.add(button);
            }
        }
        return buttons;
    }

    private static Button findButtonByTranslationKey(List<Button> buttons, String key) {
        if (key == null || key.isBlank()) return null;
        for (Button button : buttons) {
            if (key.equals(translationKey(button))) return button;
        }
        return null;
    }

    private static String translationKey(Button button) {
        ComponentContents contents = button.getMessage().getContents();
        if (contents instanceof TranslatableContents translatable) {
            return translatable.getKey();
        }
        return null;
    }

    private static void removeButtons(ScreenAccessor access, Set<Button> buttons) {
        if (buttons.isEmpty()) return;
        access.amethyst$getChildren().removeAll(buttons);
        access.amethyst$getRenderables().removeAll(buttons);
        access.amethyst$getNarratables().removeAll(buttons);
    }

    /**
     * Apply a replace rule that doesn't override the action by mutating the
     * vanilla button in place: change its message, optional width/height,
     * and recompute its position against the rule's anchors. The button
     * instance stays the same, so its onPress (the vanilla click handler)
     * is preserved.
     */
    private static void mutateButtonInPlace(Screen screen, ScreensConfig.ButtonRule rule, Button target) {
        if (rule.label != null && !rule.label.isBlank()) {
            target.setMessage(Component.literal(rule.label));
        }
        if (rule.width != null) target.setWidth(rule.width);
        if (rule.height != null) target.setHeight(rule.height);
        int width = target.getWidth();
        int height = target.getHeight();
        if (rule.x != null) target.setX(resolveX(screen, rule.x, width, target.getX()));
        if (rule.y != null) target.setY(resolveY(screen, rule.y, height, target.getY()));
    }

    private static Button buildButton(Screen screen, ScreensConfig.ButtonRule rule, Button target, String fallbackKey) {
        int width = rule.width != null ? rule.width : target != null ? target.getWidth() : 200;
        int height = rule.height != null ? rule.height : target != null ? target.getHeight() : 20;
        int x = resolveX(screen, rule.x, width, target != null ? target.getX() : screen.width / 2 - width / 2);
        int y = resolveY(screen, rule.y, height, target != null ? target.getY() : screen.height / 4 + 48);
        Component message = rule.label == null || rule.label.isBlank()
                ? target != null ? target.getMessage() : Component.literal(rule.id == null ? "" : rule.id)
                : Component.literal(rule.label);

        return Button.builder(message, button -> runAction(screen, rule.action, fallbackKey))
                .bounds(x, y, width, height)
                .build();
    }

    private static int resolveX(Screen screen, ScreensConfig.Axis axis, int width, int fallback) {
        if (axis == null) return fallback;
        String anchor = normalizedAnchor(axis.anchor);
        if (anchor.endsWith("right") || "right".equals(anchor)) return screen.width - width + axis.offset;
        if (anchor.endsWith("left") || "left".equals(anchor)) return axis.offset;
        return screen.width / 2 + axis.offset;
    }

    private static int resolveY(Screen screen, ScreensConfig.Axis axis, int height, int fallback) {
        if (axis == null) return fallback;
        String anchor = normalizedAnchor(axis.anchor);
        if (anchor.startsWith("bottom") || "bottom".equals(anchor)) return screen.height - height + axis.offset;
        if (anchor.startsWith("top") || "top".equals(anchor)) return axis.offset;
        return screen.height / 2 + axis.offset;
    }

    private static String normalizedAnchor(String anchor) {
        return anchor == null ? "center" : anchor.toLowerCase(Locale.ROOT);
    }

    private static void runAction(Screen screen, ScreensConfig.Action action, String fallbackKey) {
        String type = action != null && action.type != null ? action.type : "minecraft";

        if ("open_url".equalsIgnoreCase(type)) {
            openUrl(action);
            return;
        }

        String name = action != null && action.name != null ? action.name : actionNameForKey(fallbackKey);

        // Check third-party SPI handlers first — first one that claims the name wins.
        Collection<ActionHandler> handlers = FabricLoader.getInstance()
                .getEntrypoints("amethyst:action_handler", ActionHandler.class);
        for (ActionHandler handler : handlers) {
            try {
                if (handler.canHandle(name)) {
                    handler.handle(name, screen, action);
                    return;
                }
            } catch (Throwable t) {
                System.err.println(LOG_PREFIX + " action handler " + handler.getClass().getName()
                        + " threw: " + t);
            }
        }

        runMinecraftAction(screen, name, action);
    }

    private static void openUrl(ScreensConfig.Action action) {
        if (action == null || action.url == null || action.url.isBlank()) return;
        try {
            Util.getPlatform().openUri(URI.create(action.url));
        } catch (IllegalArgumentException ignored) {
            // ignore malformed URLs; don't crash the screen
        }
    }

    private static String actionNameForKey(String translationKey) {
        if ("menu.singleplayer".equals(translationKey)) return "singleplayer";
        if ("menu.multiplayer".equals(translationKey)) return "multiplayer";
        if ("menu.online".equals(translationKey)) return "realms";
        if ("menu.options".equals(translationKey)) return "options";
        if ("menu.quit".equals(translationKey)) return "quit";
        return "noop";
    }

    private static void runMinecraftAction(Screen screen, String name, ScreensConfig.Action action) {
        Minecraft minecraft = Minecraft.getInstance();
        if ("singleplayer".equalsIgnoreCase(name)) {
            minecraft.setScreen(new SelectWorldScreen(screen));
        } else if ("solecraft_servers".equalsIgnoreCase(name)) {
            minecraft.setScreen(new SolecraftAuthScreen(screen));
        } else if ("multiplayer".equalsIgnoreCase(name)) {
            minecraft.setScreen(new JoinMultiplayerScreen(screen));
        } else if ("direct_connect".equalsIgnoreCase(name)) {
            connectTo(screen, action == null ? null : action.address);
        } else if ("realms".equalsIgnoreCase(name)) {
            minecraft.setScreen(new RealmsMainScreen(screen));
        } else if ("options".equalsIgnoreCase(name)) {
            minecraft.setScreen(new OptionsScreen(screen, minecraft.options));
        } else if ("quit".equalsIgnoreCase(name)) {
            minecraft.stop();
        }
        // unknown / "noop" → do nothing
    }

    /**
     * One-tap join: open vanilla's {@link ConnectScreen} straight at {@code address}
     * ({@code host[:port]}), skipping the server list entirely. Same call the
     * Solecraft flow makes at the end of its auth screen, minus the auth.
     */
    private static void connectTo(Screen screen, String address) {
        String target = address == null || address.isBlank() ? "127.0.0.1:25565" : address;
        ServerData serverData = new ServerData(target, target, ServerData.Type.OTHER);
        ConnectScreen.startConnecting(screen, Minecraft.getInstance(),
                ServerAddress.parseString(target), serverData, false, null);
    }

    private static void logFoundButtons(String screenId, List<Button> buttons) {
        StringBuilder sb = new StringBuilder();
        for (Button b : buttons) {
            String k = translationKey(b);
            sb.append(k == null ? "<non-translatable>" : k).append(",");
        }
        System.err.println(LOG_PREFIX + " " + screenId + " mixin fired; found "
                + buttons.size() + " button(s): " + sb);
    }

    private static void logRule(String screenId, ScreensConfig.ButtonRule rule, Button target) {
        System.err.println(LOG_PREFIX + " " + screenId + "   rule id=" + rule.id
                + " mode=" + rule.mode
                + " match=" + rule.matchTranslationKey
                + " -> " + (target == null ? "NO MATCH" : "matched"));
    }
}
