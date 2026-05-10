# Minecraft In-Game Screen Mod Customization

This document describes the recommended workflow for changing the actual
Minecraft in-game screen UI from Amethyst Launcher. It applies to any
Minecraft `Screen`: title screen, pause menu, options screen, multiplayer
list, world selection, and so on.

Use this when the request is about screen layout or button behavior, not only
translated text.

## What This Mod Can Do To A Button

For any in-game screen, the mod supports three operations on its buttons:

- **hide** — remove a vanilla button so it no longer renders or accepts clicks.
- **overlap** — place a custom button at the same position as a vanilla button
  so it visually covers it and intercepts clicks. The vanilla button can be
  preserved underneath or removed (see `Configure Buttons` below).
- **add** — add a brand-new button at chosen coordinates, with no vanilla
  button matched.

## When To Use A Mod Instead

Use a Minecraft mod instead of language injection if the requested behavior is:

- hide `Singleplayer` (or any vanilla button on any screen)
- overlap a vanilla button with a custom one
- add a new button
- change button click behavior
- change button size or position
- show different labels dynamically per account/profile/server

Those changes belong to a screen customization mod, not a language JSON.

## Why This Is Better For Buttons

`assets/minecraft/lang/en_us.json` only controls translation values. It can
change `Singleplayer` to `Solo`, but it cannot remove the button, move it,
resize it, replace its click action, or add another widget.

In-game screens are created inside Minecraft's Java client. For Minecraft
1.21.11, the practical customization point is a client-side mod that uses a
mixin on each target screen, applied after vanilla widgets are created. The
reference mod ships with a mixin for `TitleScreen`; additional screens are
added by registering more mixins (see `Extending To Other Screens`).

## Reference Code

The implementation is documentation-only and is not active in the Amethyst app
source.

Reference folder:

```text
docs/title-screen-mod-code/
```

Fabric mod source:

```text
docs/title-screen-mod-code/amethyst-title-screen-mod/
```

Amethyst Android integration reference:

```text
docs/title-screen-mod-code/amethyst-android-integration/
```

The mod source contains:

```text
amethyst-title-screen-mod/build.gradle
amethyst-title-screen-mod/gradle.properties
amethyst-title-screen-mod/settings.gradle
amethyst-title-screen-mod/src/main/resources/fabric.mod.json
amethyst-title-screen-mod/src/main/resources/amethyst-title-screen.mixins.json
amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/
```

The Amethyst-side reference contains:

```text
amethyst-android-integration/app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json
amethyst-android-integration/app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/.gitkeep
amethyst-android-integration/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleScreenModInstaller.java
amethyst-android-integration/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.launchMinecraft.snippet.java
```

## Runtime Flow

1. Build the Fabric client mod jar.
2. Bundle the jar in Amethyst assets under the target Minecraft version.
3. Bundle Amethyst's JSON config in Amethyst assets.
4. Before Minecraft starts, Amethyst copies:

```text
<gameDir>/mods/amethyst-title-screen.jar
<gameDir>/config/amethyst-title-screen.json
```

5. Fabric loads the mod.
6. The mod reads `config/amethyst-title-screen.json`.
7. Each registered screen mixin runs after that screen's vanilla widgets are
   created.
8. The mod hides, replaces, overlaps, moves, resizes, or adds buttons based on
   the JSON entry whose `id` matches the screen.

The user does not manually edit the game directory. Amethyst owns the generated
mod/config copy.

## Minecraft Version Notes

The reference mod targets Minecraft `1.21.11`.

As checked on 2026-05-09, Fabric Meta reports Fabric Loader `0.19.2` for
Minecraft `1.21.11`, and Yarn `1.21.11+build.5` exists. The reference project
uses official Mojang mappings instead of Yarn names because Fabric's 1.21.11
guidance says 1.21.11 is still obfuscated and recommends moving toward Mojang
mappings for future versions.

The build uses:

```properties
minecraft_version=1.21.11
loader_version=0.19.2
loom_version=1.14.10
```

Re-check Fabric versions before shipping if this code is revived later.

## Build The Reference Mod

Requirements:

- Java 21 or newer
- Gradle 9.2 or newer (Fabric Loom `1.14.10` does not work with Gradle 8.x;
  the repository's own `gradlew` is pinned to 8.13 and is not used for this
  build)

From the mod reference folder:

```bash
cd docs/title-screen-mod-code/amethyst-title-screen-mod
gradle build
```

If you only have a non-system Gradle install, point at it directly. For example:

```bash
JAVA_HOME=/path/to/jdk-21 /path/to/gradle-9.2.0/bin/gradle build
```

Expected output:

```text
docs/title-screen-mod-code/amethyst-title-screen-mod/build/libs/amethyst-title-screen-0.1.0.jar
```

Copy that jar into the Amethyst asset path when activating the workflow:

```text
app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/amethyst-title-screen.jar
```

In the docs-only reference folder, the matching location is:

```text
docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/amethyst-title-screen.jar
```

## Configure Buttons

Edit this JSON when the workflow is active:

```text
app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json
```

In the docs-only reference folder, edit:

```text
docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json
```

The example changes the first title screen row from:

```text
Singleplayer
Multiplayer
Minecraft Realms
```

to:

```text
Mono
Servers
```

It does this with three operations: hide `Singleplayer`, add a new `Mono`
button at the same slot, replace `Multiplayer` with `Servers`, and hide
`Minecraft Realms`.

### Button Modes

Each button rule has a `mode` field. The mode selects which of the three
operations the mod performs.

| Mode      | Removes vanilla? | Adds custom? | Use case               |
|-----------|------------------|--------------|------------------------|
| `hide`    | yes              | no           | hide a vanilla button  |
| `replace` | yes              | yes          | overlap, vanilla gone  |
| `add`     | no               | yes          | overlap, vanilla kept; or new button at any coords |

`replace` and `add` differ only in whether the matched vanilla button is
removed. Both can be used to "overlap" a vanilla button — pick `replace` when
the vanilla button should disappear and `add` when it should remain rendered
underneath.

Vanilla title-screen button keys (other screens use their own keys; check the
screen source or run with `--debug` to find them):

```text
menu.singleplayer
menu.multiplayer
menu.online
menu.options
menu.quit
```

### Hide A Button

Drop a vanilla button without adding anything in its place. Only `mode` and
`matchTranslationKey` are required; layout fields are ignored.

```json
{
  "id": "realms",
  "mode": "hide",
  "matchTranslationKey": "menu.online"
}
```

### Overlap A Vanilla Button

Place a custom button at the same screen coordinates as the vanilla button.

Use `replace` when the vanilla button should be removed (cleanest — only one
button is rendered and only one accepts clicks):

```json
{
  "id": "singleplayer",
  "mode": "replace",
  "matchTranslationKey": "menu.singleplayer",
  "label": "Solo",
  "x": { "anchor": "center", "offset": -102 },
  "y": { "anchor": "top", "offset": 104 },
  "width": 98,
  "height": 20,
  "action": {
    "type": "minecraft",
    "name": "singleplayer"
  }
}
```

Use `add` with the same coords when the vanilla button must remain rendered
underneath (the custom button paints last, so it visually covers the vanilla
one and receives clicks first):

```json
{
  "id": "singleplayer-overlay",
  "mode": "add",
  "matchTranslationKey": "menu.singleplayer",
  "label": "Solo",
  "x": { "anchor": "center", "offset": -102 },
  "y": { "anchor": "top", "offset": 104 },
  "width": 98,
  "height": 20,
  "action": {
    "type": "minecraft",
    "name": "singleplayer"
  }
}
```

### Add A New Button

Add a button that does not correspond to any vanilla button. Omit
`matchTranslationKey`, choose anchors and offsets explicitly, and supply an
action.

```json
{
  "id": "website",
  "mode": "add",
  "label": "Website",
  "x": { "anchor": "bottom_right", "offset": -120 },
  "y": { "anchor": "bottom_right", "offset": -32 },
  "width": 100,
  "height": 20,
  "action": {
    "type": "open_url",
    "url": "https://example.com"
  }
}
```

Supported reference actions:

```text
singleplayer
multiplayer
realms
options
quit
open_url
noop
```

## Extending To Other Screens

The reference mod implements one screen target: `title`. The config schema
already takes a list under `screens[]`, keyed by `id`, so extending to other
in-game screens is mostly a Minecraft-side change.

Add a new screen entry to the JSON. Example for the pause menu:

```json
{
  "id": "pause",
  "buttons": [
    {
      "id": "back-to-game",
      "mode": "replace",
      "matchTranslationKey": "menu.returnToGame",
      "label": "Resume"
    },
    {
      "id": "report-issue",
      "mode": "add",
      "label": "Report Issue",
      "x": { "anchor": "bottom_right", "offset": -120 },
      "y": { "anchor": "bottom_right", "offset": -32 },
      "width": 100,
      "height": 20,
      "action": {
        "type": "open_url",
        "url": "https://example.com/report"
      }
    }
  ]
}
```

For each new screen, add a mixin that injects at the tail of `init()` and
delegates to the existing applier with the screen `id`. Pattern, mirroring
`TitleScreenMixin`:

```java
@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin {
    @Inject(method = "init", at = @At("TAIL"))
    private void amethyst$applyPauseScreenConfig(CallbackInfo ci) {
        TitleScreenButtonApplier.apply(
            (Screen) (Object) this,
            "pause",
            AmethystTitleScreenClient.config()
        );
    }
}
```

This requires generalizing `TitleScreenButtonApplier.apply(...)` to accept a
`Screen` plus a screen id, instead of a hard-coded `TitleScreen` and the
hard-coded `"title"` lookup at the top of the method. The button-matching,
button-building, and removal helpers in that class already operate on the
`Screen` base class via `ScreenAccessor`, so the change is small.

Register every new mixin in `amethyst-title-screen.mixins.json` so Fabric
loads it.

For screens whose vanilla actions you want to invoke after a `replace`,
extend `runMinecraftAction(...)` and `actionNameForKey(...)` with the new
keys (for example `menu.returnToGame` -> resume current world). Anything not
mapped falls back to `noop`, which is safe.

## Activate In Amethyst

Copy the Android integration reference files into the active app source:

```text
app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json
app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/amethyst-title-screen.jar
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleScreenModInstaller.java
```

Then update `Tools.launchMinecraft(...)` before the Minecraft JVM starts:

```java
TitleScreenModInstaller.install(activity, gamedir, versionId);
```

The reference snippet is stored at:

```text
docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.launchMinecraft.snippet.java
```

## Testing

1. Build the mod jar.
2. Copy the jar into the Amethyst assets path for `1.21.11`.
3. Activate the Android integration files.
4. Build Amethyst.
5. Launch a Fabric `1.21.11` profile from Amethyst.
6. Open each screen you configured (title, pause, options, etc.) and confirm
   it shows the configured labels/layout.
7. Confirm hidden buttons are gone, overlapped buttons cover the vanilla
   button, and added buttons render at the configured position.
8. Confirm click actions still open the expected Minecraft screens.

This workflow requires a Fabric profile. A strict vanilla profile cannot load a
Fabric mod jar; it would need a Java agent or another class-transformer path.

## References

- Fabric 1.21.11 guidance: https://fabricmc.net/2025/12/05/12111.html
- Fabric Loom plugin guidance: https://docs.fabricmc.net/develop/loom/
- Fabric mod metadata: https://wiki.fabricmc.net/documentation:fabric_mod_json
- Fabric mixin registration: https://wiki.fabricmc.net/tutorial:mixin_registration
