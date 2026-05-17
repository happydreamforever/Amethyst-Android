package net.amethystmc.titlescreen.mixin;

import net.amethystmc.titlescreen.AmethystTitleScreenClient;
import net.amethystmc.titlescreen.ScreensConfig;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Multiplies every widget's width and height by {@link ScreensConfig.Defaults#buttonScale}.
 * Sliders, edit boxes, image buttons — anything that subclasses {@link AbstractWidget}
 * goes through this when constructed or resized.
 *
 * <p>{@code Math.max(1, ...)} floor keeps widgets from collapsing to zero (which would
 * trip later layout math). Disabled (no-op) when {@code defaults.buttonScale} is null
 * or 1.0, so identity scale doesn't allocate at all.
 *
 * <p>Note this affects layout — many vanilla screens compute widget positions from
 * fixed pixel offsets, not from the parent's size, so half-size buttons leave gaps.
 * That's expected for a diagnostic sweep. For "production" use you'd typically only
 * customize specific buttons via per-screen rules, not the global scale.
 */
@Mixin(AbstractWidget.class)
public abstract class AbstractWidgetMixin {

    @ModifyVariable(method = "setWidth(I)V", at = @At("HEAD"), argsOnly = true)
    private int amethyst$scaleWidth(int original) {
        float s = currentButtonScale();
        if (s == 1.0f) return original;
        return Math.max(1, Math.round(original * s));
    }

    @ModifyVariable(method = "setHeight(I)V", at = @At("HEAD"), argsOnly = true)
    private int amethyst$scaleHeight(int original) {
        float s = currentButtonScale();
        if (s == 1.0f) return original;
        return Math.max(1, Math.round(original * s));
    }

    private static float currentButtonScale() {
        ScreensConfig cfg = AmethystTitleScreenClient.config();
        if (cfg == null || !cfg.enabled) return 1.0f;
        ScreensConfig.Defaults d = cfg.safeDefaults();
        if (!d.hasButtonScale()) return 1.0f;
        return d.buttonScaleOr(1.0f);
    }
}
