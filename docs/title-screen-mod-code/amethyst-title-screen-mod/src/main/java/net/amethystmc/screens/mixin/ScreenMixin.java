package net.amethystmc.screens.mixin;

import net.amethystmc.screens.AmethystScreensClient;
import net.amethystmc.screens.ScreenButtonApplier;
import net.amethystmc.screens.ScreenIdResolver;
import net.amethystmc.screens.ScreensConfig;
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
 * <p>An unconditional {@code [amethyst-screens] init <screenId> <fqn>} log line is
 * emitted on every screen open so you can confirm from the launch log that the
 * generic dispatch is actually running. If a screen opens and you don't see the
 * line, this mixin didn't apply (check Fabric's mixin-apply log).
 *
 * <p>Title-screen-specific things (logo replacement) live in {@code TitleScreenMixin}
 * and run independently.
 */
@Mixin(Screen.class)
public abstract class ScreenMixin {
    /**
     * Target the {@code public final void init(int, int)} entrypoint, NOT the
     * protected {@code init()V}. The no-arg {@code init()} is overridden by
     * every Screen subclass — a mixin on the base-class method silently never
     * fires for any actual screen (subclass dispatch routes the call to the
     * subclass's override and the base-class injection is bypassed).
     *
     * <p>{@code init(II)V} is declared {@code final}, so it's safe to mixin —
     * no subclass can shadow it. Inside the method, vanilla calls the
     * protected {@code init()} (which IS overridden) and then returns. Our
     * TAIL injection therefore runs after the subclass setup completes and
     * widgets are populated.
     */
    @Inject(method = "init(II)V", at = @At("TAIL"))
    private void amethyst$applyConfiguredRules(int width, int height, CallbackInfo ci) {
        Screen self = (Screen) (Object) this;
        ScreensConfig config = AmethystScreensClient.config();
        String screenId = ScreenIdResolver.resolve(self, config);
        System.err.println("[amethyst-screens] init " + screenId
                + " (" + self.getClass().getName() + ") enabled="
                + (config != null && config.enabled));
        if (config == null || !config.enabled) return;
        if (config.screen(screenId) == null) {
            System.err.println("[amethyst-screens] no rule for id=" + screenId
                    + " (fqn=" + self.getClass().getName() + ") — add a classMap"
                    + " entry or a matching screen rule to apply changes");
            return;
        }
        ScreenButtonApplier.apply(self, screenId, config);
    }
}
