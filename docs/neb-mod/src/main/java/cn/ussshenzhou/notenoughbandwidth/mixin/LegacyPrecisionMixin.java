package cn.ussshenzhou.notenoughbandwidth.mixin;

import cn.ussshenzhou.notenoughbandwidth.genspike.ServerRandom;
import net.minecraft.util.math.random.BaseRandom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The older random, still used by parts of world generation; see {@link ServerRandom}. */
@Mixin(BaseRandom.class)
public interface LegacyPrecisionMixin {
    @Inject(method = "nextDouble", at = @At("HEAD"), cancellable = true)
    private void nebServerPrecision(CallbackInfoReturnable<Double> result) {
        if (!ServerRandom.singleLegacy()) return;
        BaseRandom random = (BaseRandom) this;
        int high = random.next(26), low = random.next(27);
        result.setReturnValue(ServerRandom.single(((long) high << 27) + low));
    }
}
