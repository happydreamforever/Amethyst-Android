package net.amethystmc.titlescreen;

import net.fabricmc.api.ClientModInitializer;

/**
 * Fabric client entrypoint. Loads the {@link ScreensConfig} once at mod init and
 * exposes it via the static accessor. All mixins and helpers read from here.
 *
 * <p>Emits a single {@code [amethyst-screens] mod loaded ...} line at startup so
 * you can confirm from the launch log that the entrypoint actually ran. If you
 * don't see that line, neither the config nor any of our mixins are active and
 * the rest of the in-game customization will quietly do nothing.
 */
public final class AmethystTitleScreenClient implements ClientModInitializer {
    private static ScreensConfig config = ScreensConfig.disabled();

    @Override
    public void onInitializeClient() {
        config = ScreensConfig.load();
        ScreensConfig.Defaults d = config.safeDefaults();
        System.err.println("[amethyst-screens] mod loaded; enabled=" + config.enabled
                + " screens=" + config.safeScreens().size()
                + " buttonScale=" + d.buttonScale
                + " fontScale=" + d.fontScale
                + " textSuffix=" + d.textSuffix);
    }

    public static ScreensConfig config() {
        return config;
    }
}
