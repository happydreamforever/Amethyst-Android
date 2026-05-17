package net.amethystmc.titlescreen.mixin;

import net.amethystmc.titlescreen.AmethystTitleScreenClient;
import net.amethystmc.titlescreen.ScreenButtonApplier;
import net.amethystmc.titlescreen.ScreenIdResolver;
import net.amethystmc.titlescreen.ScreensConfig;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin on the base {@link Screen} class. Every screen subclass — title, pause,
 * options, inventory, every container, Realms screens, even mod-added screens —
 * goes through this single dispatch at {@code init()} TAIL.
 *
 * <p>The dispatch is:
 * <ol>
 *   <li>Resolve the screen id via {@link ScreenIdResolver} (auto-derived from class
 *       simple name, or remapped via {@link ScreensConfig#classMap}).</li>
 *   <li>Call {@link ScreenButtonApplier#apply(Screen, String, ScreensConfig)}. If the
 *       config has no rule for that id, the call is a no-op.</li>
 * </ol>
 *
 * <p>Title-screen-specific things (logo replacement) live in {@code TitleScreenMixin}
 * and run independently.
 */
@Mixin(Screen.class)
public abstract class ScreenMixin {
    @Inject(method = "init()V", at = @At("TAIL"))
    private void amethyst$applyConfiguredRules(CallbackInfo ci) {
        Screen self = (Screen) (Object) this;
        ScreensConfig config = AmethystTitleScreenClient.config();
        if (config == null || !config.enabled) return;
        String screenId = ScreenIdResolver.resolve(self, config);
        ScreenButtonApplier.apply(self, screenId, config);
    }
}
