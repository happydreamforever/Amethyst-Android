package cn.ussshenzhou.notenoughbandwidth.mixin;

import cn.ussshenzhou.notenoughbandwidth.genspike.HiddenWorkers;
import net.minecraft.util.Util;
import net.minecraft.util.thread.NameableExecutor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Work started by the hidden baseline world goes to its own threads, not to the game's workers. */
@Mixin(Util.class)
public abstract class HiddenWorkerMixin {
    @Inject(method = "getMainWorkerExecutor", at = @At("HEAD"), cancellable = true)
    private static void nebOwnWorkers(CallbackInfoReturnable<NameableExecutor> result) {
        if (HiddenWorkers.onHiddenThread()) result.setReturnValue(HiddenWorkers.executor());
    }
}
