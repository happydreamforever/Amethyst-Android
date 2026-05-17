package net.amethystmc.screens.mixin;

import net.amethystmc.screens.CommandBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drain the launcher's file-based command queue on every client tick and
 * dispatch each pending command directly via the client's packet listener.
 * Avoids the vanilla chat screen entirely -- no flash on screen when the
 * user taps an on-screen "send command" button.
 *
 * <p>tick() runs on the render thread, where {@code sendCommand} is safe.
 * The drain happens regardless of which screen is open, so commands also
 * fire during gameplay (no menu / chat needed).
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {

    @Inject(method = "tick", at = @At("HEAD"))
    private void amethyst$drainCommandQueue(CallbackInfo ci) {
        CommandBridge.logAvailabilityOnce();
        if (!CommandBridge.isAvailable()) return;
        Minecraft mc = (Minecraft) (Object) this;
        LocalPlayer player = mc.player;
        if (player == null) return;
        ClientPacketListener connection = player.connection;
        if (connection == null) return;
        for (String cmd : CommandBridge.drain()) {
            System.err.println("[amethyst-screens] dispatching command from queue: " + cmd
                    + " player=" + player.getName().getString()
                    + " uuid=" + player.getUUID()
                    + " level=" + (mc.level == null ? "null" : "ready"));
            try {
                connection.sendCommand(cmd);
                System.err.println("[amethyst-screens] sendCommand returned for cmd=" + cmd);
            } catch (Throwable t) {
                System.err.println("[amethyst-screens] sendCommand THREW for cmd=" + cmd + ": " + t);
                t.printStackTrace();
            }
        }
    }
}
