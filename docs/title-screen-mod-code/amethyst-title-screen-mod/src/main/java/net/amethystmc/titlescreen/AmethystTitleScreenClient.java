package net.amethystmc.titlescreen;

import net.fabricmc.api.ClientModInitializer;

public final class AmethystTitleScreenClient implements ClientModInitializer {
    private static TitleScreenConfig config = TitleScreenConfig.disabled();

    @Override
    public void onInitializeClient() {
        config = TitleScreenConfig.load();
    }

    public static TitleScreenConfig config() {
        return config;
    }
}
