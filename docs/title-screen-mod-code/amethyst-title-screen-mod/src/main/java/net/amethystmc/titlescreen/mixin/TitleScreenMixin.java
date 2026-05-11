package net.amethystmc.titlescreen.mixin;

import net.amethystmc.titlescreen.AmethystTitleScreenClient;
import net.amethystmc.titlescreen.TitleScreenButtonApplier;
import net.amethystmc.titlescreen.TitleScreenConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.LogoRenderer;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {
    @Inject(method = "init", at = @At("TAIL"))
    private void amethyst$applyTitleScreenConfig(CallbackInfo ci) {
        TitleScreenButtonApplier.apply((TitleScreen) (Object) this, AmethystTitleScreenClient.config());
    }

    @Redirect(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/LogoRenderer;renderLogo(Lnet/minecraft/client/gui/GuiGraphics;IF)V"
            )
    )
    private void amethyst$replaceLogo(LogoRenderer instance, GuiGraphics graphics, int screenWidth, float fadeAlpha) {
        TitleScreenConfig.LogoRule logo = resolveLogo();
        if (logo == null || logo.isVanilla()) {
            instance.renderLogo(graphics, screenWidth, fadeAlpha);
            return;
        }
        if (logo.isHide()) {
            return;
        }
        if (logo.isText()) {
            renderTextLogo(graphics, screenWidth, fadeAlpha, logo);
        }
    }

    private static TitleScreenConfig.LogoRule resolveLogo() {
        TitleScreenConfig config = AmethystTitleScreenClient.config();
        if (config == null || !config.enabled) return null;
        TitleScreenConfig.ScreenRule rule = config.screen("title");
        return rule == null ? null : rule.logo;
    }

    private static void renderTextLogo(GuiGraphics graphics, int screenWidth, float fadeAlpha,
                                       TitleScreenConfig.LogoRule logo) {
        String text = logo.text == null || logo.text.isEmpty() ? "AMETHYST" : logo.text;
        Font font = Minecraft.getInstance().font;
        int y = logo.y != null ? logo.y : 30;
        int baseColor = logo.color != null ? logo.color : 0xFFFFFFFF;
        int alpha = (int) (Math.min(1f, Math.max(0f, fadeAlpha)) * ((baseColor >>> 24) & 0xFF));
        if (logo.animated) {
            // Soft sinusoidal pulse on alpha — half-second cycle, never fully fades out.
            double t = System.currentTimeMillis() / 500.0;
            float pulse = (float) (0.65 + 0.35 * Math.sin(t));
            alpha = (int) (alpha * pulse);
        }
        int color = (alpha << 24) | (baseColor & 0x00FFFFFF);
        if ((color & 0xFC000000) == 0) return; // fully transparent — nothing to draw
        // Draw at "logo size" — vanilla logo is ~136px tall; approximate with a scaled font.
        // In 1.21.11 GuiGraphics.pose() returns Matrix3x2fStack with pushMatrix/popMatrix/scale.
        graphics.pose().pushMatrix();
        float scale = 4.0f;
        graphics.pose().scale(scale, scale);
        int scaledX = (int) (screenWidth / 2f / scale);
        int scaledY = (int) (y / scale);
        graphics.drawCenteredString(font, Component.literal(text), scaledX, scaledY, color);
        graphics.pose().popMatrix();
    }
}
