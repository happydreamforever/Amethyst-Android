# Minecraft Title Screen Mod Customization

This document describes the recommended workflow for changing the actual
Minecraft title screen UI from Amethyst Launcher.

Use this when the request is about screen layout or button behavior, not only
translated text.

## When To Use A Mod Instead

Use a Minecraft mod instead of language injection if the requested behavior is:

- hide `Singleplayer`
- add a new button
- change button click behavior
- change button size or position
- show different labels dynamically per account/profile/server

Those changes belong to a title-screen customization mod, not a language JSON.

## Why This Is Better For Buttons

`assets/minecraft/lang/en_us.json` only controls translation values. It can
change `Singleplayer` to `Solo`, but it cannot remove the button, move it,
resize it, replace its click action, or add another widget.

The Minecraft title screen is created inside Minecraft's Java client. For
Minecraft 1.21.11, the practical customization point is a client-side mod that
uses a mixin on the title screen after vanilla widgets are created.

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

5. The installer only does this for supported Minecraft versions. The current
   reference checks whether the selected `versionId` contains `1.21.11`, so it
   works for both plain `1.21.11` and Fabric-style IDs such as
   `fabric-loader-...-1.21.11`.
6. Fabric loads the mod.
7. The mod reads `config/amethyst-title-screen.json`.
8. The title-screen mixin runs after vanilla title-screen widgets are created.
9. The mod hides, replaces, moves, resizes, or adds buttons based on the JSON.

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

From the mod reference folder:

```bash
cd docs/title-screen-mod-code/amethyst-title-screen-mod
JAVA_HOME=/path/to/jdk-21 /path/to/gradle-9.2-or-newer/bin/gradle build
```

The Android repo wrapper is Gradle 8.13, which is intentionally left
unchanged. Build this standalone Fabric mod with Java 21 and Gradle 9.2 or
newer. For example:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 /tmp/gradle-9.2.0/bin/gradle build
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
Solo
Servers
```

and hides `Minecraft Realms`.

Button modes:

- `replace`: remove the matched vanilla button and add a configured button.
- `hide`: remove the matched vanilla button.
- `add`: add a new button without matching a vanilla button.

Vanilla title-screen button keys:

```text
menu.singleplayer
menu.multiplayer
menu.online
menu.options
menu.quit
```

Example:

```json
{
  "id": "singleplayer",
  "mode": "replace",
  "matchTranslationKey": "menu.singleplayer",
  "label": "Solo",
  "x": {
    "anchor": "center",
    "offset": -102
  },
  "y": {
    "anchor": "top",
    "offset": 104
  },
  "width": 98,
  "height": 20,
  "action": {
    "type": "minecraft",
    "name": "singleplayer"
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
6. Confirm the title screen shows the configured labels/layout.
7. Confirm click actions still open the expected Minecraft screens.

This workflow requires a Fabric profile. A strict vanilla profile cannot load a
Fabric mod jar; it would need a Java agent or another class-transformer path.

## References

- Fabric 1.21.11 guidance: https://fabricmc.net/2025/12/05/12111.html
- Fabric Loom plugin guidance: https://docs.fabricmc.net/develop/loom/
- Fabric mod metadata: https://wiki.fabricmc.net/documentation:fabric_mod_json
- Fabric mixin registration: https://wiki.fabricmc.net/tutorial:mixin_registration
