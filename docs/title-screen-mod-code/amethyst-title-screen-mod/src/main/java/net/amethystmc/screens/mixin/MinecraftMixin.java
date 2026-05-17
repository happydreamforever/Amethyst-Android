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
 * Drain the launcher's command queue on every client tick. Each pending
 * command is sent straight to the server via the client's packet listener,
 * bypassing the vanilla chat screen and the visual flash that used to come
 * with typing the command through GLFW char events.
 *
 * <p>Tick is the right hookpoint because it runs on the render thread (where
 * sendCommand is safe to call) and fires regardless of which screen is open
 * -- so the player can tap the on-screen button mid-gameplay without first
 * navigating to chat.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    private static boolean amethyst$loggedFirstTick = false;

    @Inject(method = "tick", at = @At("HEAD"))
    private void amethyst$drainCommandQueue(CallbackInfo ci) {
        if (!amethyst$loggedFirstTick) {
            amethyst$loggedFirstTick = true;
            System.err.println("[amethyst-screens] MinecraftMixin tick injection active;"
                    + " bridge=" + CommandBridge.isAvailable());
        }
        if (!CommandBridge.isAvailable()) return;
        Minecraft mc = (Minecraft) (Object) this;
        LocalPlayer player = mc.player;
        if (player == null) return;
        ClientPacketListener connection = player.connection;
        if (connection == null) return;
        String cmd;
        while ((cmd = CommandBridge.poll()) != null) {
            System.err.println("[amethyst-screens] dispatching command from queue: " + cmd);
            connection.sendCommand(cmd);
        }
    }
}
