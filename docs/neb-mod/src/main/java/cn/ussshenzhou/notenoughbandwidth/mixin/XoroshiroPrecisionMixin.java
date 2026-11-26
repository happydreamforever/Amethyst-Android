package cn.ussshenzhou.notenoughbandwidth.mixin;

import cn.ussshenzhou.notenoughbandwidth.genspike.ServerRandom;
import net.minecraft.util.math.random.Xoroshiro128PlusPlusRandom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The world generator's random, following the server's precision; see {@link ServerRandom}. */
@Mixin(Xoroshiro128PlusPlusRandom.class)
public abstract class XoroshiroPrecisionMixin {
    @Shadow private long next(int bits) { throw new AssertionError(); }

    @Inject(method = "nextDouble", at = @At("HEAD"), cancellable = true)
    private void nebServerPrecision(CallbackInfoReturnable<Double> result) {
        if (ServerRandom.singleXoroshiro()) result.setReturnValue(ServerRandom.single(next(53)));
    }
}
