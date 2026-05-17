package net.amethystmc.titlescreen.mixin;

import net.amethystmc.titlescreen.AmethystTitleScreenClient;
import net.amethystmc.titlescreen.ScreensConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.LogoRenderer;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Title-screen-specific work. The generic button hide/replace/add path lives in
 * {@code ScreenMixin} now — anything that's true for every screen belongs there.
 * What stays here is only what's particular to the title screen: the
 * "Minecraft Java Edition" logo replacement.
 *
 * <p>The redirect intercepts {@code LogoRenderer.renderLogo(...)} inside
 * {@code TitleScreen.render(...)}. Three logo modes are honored from
 * {@link ScreensConfig.LogoRule}: {@code vanilla} (call original), {@code hide}
 * (no-op), {@code text} (draw a scaled, optionally pulsing string).
 *
 * <p>The mixin is keyed on {@code screen.id == "title"} or {@code "title_screen"} —
 * either form works, depending on whether the user remapped via
 * {@link ScreensConfig#classMap} or relies on the auto-derived id.
 */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {

    @Redirect(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/LogoRenderer;renderLogo(Lnet/minecraft/client/gui/GuiGraphics;IF)V"
            )
    )
    private void amethyst$replaceLogo(LogoRenderer instance, GuiGraphics graphics, int screenWidth, float fadeAlpha) {
        ScreensConfig.LogoRule logo = resolveLogo();
        if (logo == null || logo.isVanilla()) {
            instance.renderLogo(graphics, screenWidth, fadeAlpha);
            return;
        }
        if (logo.isHide()) return;
        if (logo.isText()) {
            renderTextLogo(graphics, screenWidth, fadeAlpha, logo);
        }
    }

    private static ScreensConfig.LogoRule resolveLogo() {
        ScreensConfig config = AmethystTitleScreenClient.config();
        if (config == null || !config.enabled) return null;
        // Honor either the legacy "title" id or the auto-derived "title_screen".
        ScreensConfig.ScreenRule rule = config.screen("title_screen");
        if (rule == null) rule = config.screen("title");
        return rule == null ? null : rule.logo;
    }

    private static void renderTextLogo(GuiGraphics graphics, int screenWidth, float fadeAlpha,
                                       ScreensConfig.LogoRule logo) {
        String text = logo.text == null || logo.text.isEmpty() ? "AMETHYST" : logo.text;
        Font font = Minecraft.getInstance().font;
        int y = logo.y != null ? logo.y : 30;
        int baseColor = logo.color != null ? logo.color : 0xFFFFFFFF;
        int alpha = (int) (Math.min(1f, Math.max(0f, fadeAlpha)) * ((baseColor >>> 24) & 0xFF));
        if (logo.animated) {
            double t = System.currentTimeMillis() / 500.0;
            float pulse = (float) (0.65 + 0.35 * Math.sin(t));
            alpha = (int) (alpha * pulse);
        }
        int color = (alpha << 24) | (baseColor & 0x00FFFFFF);
        if ((color & 0xFC000000) == 0) return;

        graphics.pose().pushMatrix();
        float scale = 4.0f;
        graphics.pose().scale(scale, scale);
        int scaledX = (int) (screenWidth / 2f / scale);
        int scaledY = (int) (y / scale);
        graphics.drawCenteredString(font, Component.literal(text), scaledX, scaledY, color);
        graphics.pose().popMatrix();
    }
}
