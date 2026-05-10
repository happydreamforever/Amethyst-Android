package net.amethystmc.titlescreen;

import com.mojang.realmsclient.RealmsMainScreen;
import net.amethystmc.titlescreen.mixin.ScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Util;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class TitleScreenButtonApplier {
    private TitleScreenButtonApplier() {
    }

    public static void apply(TitleScreen screen, TitleScreenConfig config) {
        if (config == null || !config.enabled) {
            System.err.println("[amethyst-title-screen] config null or disabled, skipping");
            return;
        }

        TitleScreenConfig.ScreenRule rule = config.screen("title");
        if (rule == null) {
            System.err.println("[amethyst-title-screen] no rule for screen id=title, skipping");
            return;
        }

        ScreenAccessor access = (ScreenAccessor) screen;
        List<Button> currentButtons = findButtons(access);
        StringBuilder keys = new StringBuilder();
        for (Button b : currentButtons) {
            String k = translationKey(b);
            keys.append(k == null ? "<non-translatable>" : k).append(",");
        }
        System.err.println("[amethyst-title-screen] mixin fired; found " + currentButtons.size()
                + " button(s): " + keys);

        List<Button> buttonsToAdd = new ArrayList<>();
        Set<Button> buttonsToRemove = new LinkedHashSet<>();

        for (TitleScreenConfig.ButtonRule buttonRule : rule.safeButtons()) {
            if (buttonRule == null) {
                continue;
            }

            Button target = findButtonByTranslationKey(currentButtons, buttonRule.matchTranslationKey);
            System.err.println("[amethyst-title-screen]   rule id=" + buttonRule.id
                    + " mode=" + buttonRule.mode
                    + " match=" + buttonRule.matchTranslationKey
                    + " -> " + (target == null ? "NO MATCH" : "matched"));

            if (buttonRule.isAdd()) {
                buttonsToAdd.add(buildButton(screen, buttonRule, null, buttonRule.matchTranslationKey));
                continue;
            }

            if (target == null) {
                continue;
            }

            buttonsToRemove.add(target);
            if (!buttonRule.isHide()) {
                buttonsToAdd.add(buildButton(screen, buttonRule, target, buttonRule.matchTranslationKey));
            }
        }

        removeButtons(access, buttonsToRemove);
        for (Button button : buttonsToAdd) {
            access.amethyst$addRenderableWidget(button);
        }
        System.err.println("[amethyst-title-screen] removed=" + buttonsToRemove.size()
                + " added=" + buttonsToAdd.size());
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
        if (key == null || key.isBlank()) {
            return null;
        }
        for (Button button : buttons) {
            if (key.equals(translationKey(button))) {
                return button;
            }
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
        if (buttons.isEmpty()) {
            return;
        }

        access.amethyst$getChildren().removeAll(buttons);
        access.amethyst$getRenderables().removeAll(buttons);
        access.amethyst$getNarratables().removeAll(buttons);
    }

    private static Button buildButton(TitleScreen screen, TitleScreenConfig.ButtonRule rule, Button target, String fallbackKey) {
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

    private static int resolveX(Screen screen, TitleScreenConfig.Axis axis, int width, int fallback) {
        if (axis == null) {
            return fallback;
        }

        String anchor = normalizedAnchor(axis.anchor);
        if (anchor.endsWith("right") || "right".equals(anchor)) {
            return screen.width - width + axis.offset;
        }
        if (anchor.endsWith("left") || "left".equals(anchor)) {
            return axis.offset;
        }
        return screen.width / 2 + axis.offset;
    }

    private static int resolveY(Screen screen, TitleScreenConfig.Axis axis, int height, int fallback) {
        if (axis == null) {
            return fallback;
        }

        String anchor = normalizedAnchor(axis.anchor);
        if (anchor.startsWith("bottom") || "bottom".equals(anchor)) {
            return screen.height - height + axis.offset;
        }
        if (anchor.startsWith("top") || "top".equals(anchor)) {
            return axis.offset;
        }
        return screen.height / 2 + axis.offset;
    }

    private static String normalizedAnchor(String anchor) {
        return anchor == null ? "center" : anchor.toLowerCase(Locale.ROOT);
    }

    private static void runAction(Screen screen, TitleScreenConfig.Action action, String fallbackKey) {
        String type = action != null && action.type != null ? action.type : "minecraft";
        if ("open_url".equalsIgnoreCase(type)) {
            openUrl(action);
            return;
        }

        String name = action != null && action.name != null ? action.name : actionNameForKey(fallbackKey);
        runMinecraftAction(screen, name);
    }

    private static void openUrl(TitleScreenConfig.Action action) {
        if (action == null || action.url == null || action.url.isBlank()) {
            return;
        }

        try {
            Util.getPlatform().openUri(URI.create(action.url));
        } catch (IllegalArgumentException ignored) {
            // Ignore invalid launcher-provided URLs instead of crashing the title screen.
        }
    }

    private static String actionNameForKey(String translationKey) {
        if ("menu.singleplayer".equals(translationKey)) {
            return "singleplayer";
        }
        if ("menu.multiplayer".equals(translationKey)) {
            return "multiplayer";
        }
        if ("menu.online".equals(translationKey)) {
            return "realms";
        }
        if ("menu.options".equals(translationKey)) {
            return "options";
        }
        if ("menu.quit".equals(translationKey)) {
            return "quit";
        }
        return "noop";
    }

    private static void runMinecraftAction(Screen screen, String name) {
        Minecraft minecraft = Minecraft.getInstance();
        if ("singleplayer".equalsIgnoreCase(name)) {
            minecraft.setScreen(new SelectWorldScreen(screen));
        } else if ("multiplayer".equalsIgnoreCase(name)) {
            minecraft.setScreen(new JoinMultiplayerScreen(screen));
        } else if ("realms".equalsIgnoreCase(name)) {
            minecraft.setScreen(new RealmsMainScreen(screen));
        } else if ("options".equalsIgnoreCase(name)) {
            minecraft.setScreen(new OptionsScreen(screen, minecraft.options));
        } else if ("quit".equalsIgnoreCase(name)) {
            minecraft.stop();
        }
    }
}
