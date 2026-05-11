package net.amethystmc.titlescreen.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LoadingOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hide the entire vanilla loading overlay (Mojang logo, red background, progress bar)
 * by overpainting at the TAIL of render.
 *
 * Why TAIL and not @Redirect: vanilla's render does state mutation between the texture
 * binding and the actual blit calls (texture upload, pipeline binding, etc.). Skipping
 * the draws with @Redirect leaves that state half-set-up and downstream frames can hang
 * on certain GL implementations (MobileGlues on Android in particular). Painting a
 * solid rectangle AFTER vanilla finishes preserves all of vanilla's own logic — fade
 * timing, progress polling, reload completion, the setOverlay(null) handoff — while
 * occluding everything it drew. No risk of state corruption.
 *
 * Result for the user: from the moment the JVM starts rendering until the title screen
 * appears, the screen is a solid dark fill. Mojang wordmark, red background, and the
 * progress bar are all hidden behind it.
 */
@Mixin(LoadingOverlay.class)
public abstract class LoadingOverlayMixin {
    // Dark slate fill. Single constant — change here to retint the loading screen.
    private static final int AMETHYST_LOADING_FILL_ARGB = 0xFF101418;

    @Inject(method = "render", at = @At("TAIL"))
    private void amethyst$overpaintLoadingScreen(GuiGraphics graphics, int mouseX, int mouseY,
                                                 float partialTick, CallbackInfo ci) {
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();
        graphics.fill(0, 0, w, h, AMETHYST_LOADING_FILL_ARGB);
    }
}
