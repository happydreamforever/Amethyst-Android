package net.amethystmc.titlescreen;

import net.fabricmc.api.ClientModInitializer;

/**
 * Fabric client entrypoint. Loads the {@link ScreensConfig} once at mod init and
 * exposes it via the static accessor. All mixins and helpers read from here.
 *
 * <p>The class is still named {@code AmethystTitleScreenClient} because that's the
 * entrypoint id registered in {@code fabric.mod.json}; renaming would force a
 * matching change there for no functional gain. The scope has grown beyond the
 * title screen — this class is the single hub for the whole screens mod.
 */
public final class AmethystTitleScreenClient implements ClientModInitializer {
    private static ScreensConfig config = ScreensConfig.disabled();

    @Override
    public void onInitializeClient() {
        config = ScreensConfig.load();
    }

    public static ScreensConfig config() {
        return config;
    }
}
