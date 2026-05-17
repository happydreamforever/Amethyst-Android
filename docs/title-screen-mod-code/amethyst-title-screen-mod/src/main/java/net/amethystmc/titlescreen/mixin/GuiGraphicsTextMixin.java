package net.amethystmc.titlescreen.mixin;

import net.amethystmc.titlescreen.AmethystTitleScreenClient;
import net.amethystmc.titlescreen.ScreensConfig;
import net.amethystmc.titlescreen.TextTransformer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies {@link ScreensConfig.Defaults} text rewrites and font scale to every
 * screen-side {@code drawString} call.
 *
 * <p>By mixing on {@link GuiGraphics} rather than {@code Font} we stay screen-only —
 * in-world text (signs, name tags, written books, debug overlays not routed through
 * GuiGraphics) is untouched. Tooltips, HUD overlays, chat, every {@code Screen}
 * subclass still go through this path.
 *
 * <p>Two independent effects:
 *
 * <ol>
 *   <li><b>Text rewrite</b> via {@link ModifyVariable} on the {@code String} and
 *       {@code Component} parameters of the 6-arg {@code drawString} overloads. The
 *       FormattedCharSequence path is left alone — FCS is an opaque glyph-by-glyph
 *       visitor and rewriting it would drop styling. Most game UI calls one of the
 *       higher-level overloads before reaching FCS, so this is enough in practice.</li>
 *   <li><b>Font scale</b> via {@code @Inject} HEAD/RETURN pushing a uniform scale on
 *       the GuiGraphics 2D matrix stack. The scale is centered at (0, 0) so
 *       half-scale text shifts toward the top-left — fine for a diagnostic sweep,
 *       less fine for "production pretty." Disabled when {@code defaults.fontScale}
 *       is null or 1.0.</li>
 * </ol>
 *
 * <p>If a drawString overload's descriptor changes in a future Minecraft version,
 * Mixin will report a remap warning at build time but won't fail — the other
 * overloads still match. Update the targets here when bumping Minecraft.
 */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsTextMixin {

    // ─── Text rewrite ────────────────────────────────────────────────────────

    @ModifyVariable(
            method = "drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private String amethyst$rewriteStringArg(String original) {
        ScreensConfig.Defaults d = currentDefaults();
        return d == null ? original : TextTransformer.apply(original, d);
    }

    @ModifyVariable(
            method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private Component amethyst$rewriteComponentArg(Component original) {
        ScreensConfig.Defaults d = currentDefaults();
        if (d == null || !d.hasTextTransform() || original == null) return original;
        // Stringify, rewrite, return a fresh literal. Loses style on Component-styled
        // text (color/hover/click), which is fine for the diagnostic sweep — and the
        // user can revert by clearing the defaults block.
        String transformed = TextTransformer.apply(original.getString(), d);
        return Component.literal(transformed);
    }

    // ─── Font scale: push/pop a uniform scale matrix around each draw call ──

    @Inject(
            method = "drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V",
            at = @At("HEAD")
    )
    private void amethyst$pushScaleStr(CallbackInfo ci) {
        amethyst$pushFontScale();
    }

    @Inject(
            method = "drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V",
            at = @At("RETURN")
    )
    private void amethyst$popScaleStr(CallbackInfo ci) {
        amethyst$popFontScale();
    }

    @Inject(
            method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V",
            at = @At("HEAD")
    )
    private void amethyst$pushScaleComp(CallbackInfo ci) {
        amethyst$pushFontScale();
    }

    @Inject(
            method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V",
            at = @At("RETURN")
    )
    private void amethyst$popScaleComp(CallbackInfo ci) {
        amethyst$popFontScale();
    }

    @Inject(
            method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V",
            at = @At("HEAD")
    )
    private void amethyst$pushScaleFcs(CallbackInfo ci) {
        amethyst$pushFontScale();
    }

    @Inject(
            method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V",
            at = @At("RETURN")
    )
    private void amethyst$popScaleFcs(CallbackInfo ci) {
        amethyst$popFontScale();
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private void amethyst$pushFontScale() {
        ScreensConfig.Defaults d = currentDefaults();
        if (d == null || !d.hasFontScale()) return;
        GuiGraphics self = (GuiGraphics) (Object) this;
        self.pose().pushMatrix();
        float s = d.fontScaleOr(1.0f);
        self.pose().scale(s, s);
    }

    private void amethyst$popFontScale() {
        ScreensConfig.Defaults d = currentDefaults();
        if (d == null || !d.hasFontScale()) return;
        GuiGraphics self = (GuiGraphics) (Object) this;
        self.pose().popMatrix();
    }

    private static ScreensConfig.Defaults currentDefaults() {
        ScreensConfig cfg = AmethystTitleScreenClient.config();
        if (cfg == null || !cfg.enabled) return null;
        return cfg.safeDefaults();
    }
}
