package net.amethystmc.screens;

import net.minecraft.client.gui.screens.Screen;

/**
 * Extension point for new {@link ScreensConfig.Action} types. Other Fabric mods can
 * provide handlers without touching this mod's source — register your implementation
 * as an entrypoint in your {@code fabric.mod.json}:
 *
 * <pre>{@code
 * "entrypoints": {
 *   "amethyst:action_handler": [
 *     "com.example.MyActionHandler"
 *   ]
 * }
 * }</pre>
 *
 * <p>At click time {@code ScreenButtonApplier} asks each registered handler — in
 * the order Fabric discovered them — whether it {@link #canHandle(String)} the
 * action's {@code name}. The first to say yes runs {@link #handle}. If no third-party
 * handler claims the action, the built-in handlers (singleplayer / multiplayer /
 * direct_connect / realms / options / quit / open_url / noop) run as a fallback.
 *
 * <p>Implementations are constructed once at mod-init time and reused for every
 * click, so they should be stateless or guarded with their own concurrency.
 */
public interface ActionHandler {
    /**
     * @param name the {@code action.name} field from the button rule's JSON. Never null.
     * @return {@code true} if this handler will run for that name. Don't side-effect.
     */
    boolean canHandle(String name);

    /**
     * Perform the action. Called on the render thread immediately after the user clicks.
     *
     * @param name the {@code action.name} field. Same value canHandle saw.
     * @param screen the screen the button lives on. Useful for {@code minecraft.setScreen(...)} arguments.
     * @param action the full {@link ScreensConfig.Action}. Includes {@code type}, {@code url}, and the raw {@code name}.
     */
    void handle(String name, Screen screen, ScreensConfig.Action action);
}
