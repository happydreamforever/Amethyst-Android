# Title Screen Button Customization

This document explains how to customize Minecraft title-screen buttons from
Amethyst for Minecraft 1.21.x profiles.

The target screen is Minecraft's Java title screen, not an Android XML layout.
In modern Minecraft this screen is implemented by:

```text
net.minecraft.client.gui.screens.TitleScreen
```

## What Requires A Mod Or Transformer

Use this path when changing any of these:

- button position
- button size
- button visibility
- button order
- button click action
- replacing a text button with an image button
- adding a new button
- removing `Singleplayer` or `Multiplayer`

Resource packs can change text and textures, but they cannot move widgets or
change click behavior. The Minecraft client must run customization code.

## Recommended Architecture

For Minecraft 1.21.x, use an Amethyst-owned client mod with Mixins.

Amethyst owns:

- the button configuration JSON
- button images
- the title-screen customization mod jar
- pre-launch injection/copy logic

Minecraft owns:

- rendering the title screen
- executing the custom widget logic inside the Java client

## Packaged Amethyst Assets

Store the desired title-screen configuration in APK assets:

```text
app_pojavlauncher/src/main/assets/amethyst_title_buttons/buttons.json
```

Example:

```json
{
  "version": 1,
  "buttons": [
    {
      "id": "singleplayer",
      "action": "singleplayer",
      "text": "Solo",
      "x": { "anchor": "center", "offset": -102 },
      "y": { "anchor": "top", "offset": 104 },
      "width": 98,
      "height": 20,
      "texture": "amethyst_title_buttons:textures/gui/title/singleplayer.png",
      "hoverTexture": "amethyst_title_buttons:textures/gui/title/singleplayer_hover.png"
    },
    {
      "id": "multiplayer",
      "action": "multiplayer",
      "text": "Servers",
      "x": { "anchor": "center", "offset": 4 },
      "y": { "anchor": "top", "offset": 104 },
      "width": 98,
      "height": 20,
      "texture": "amethyst_title_buttons:textures/gui/title/multiplayer.png",
      "hoverTexture": "amethyst_title_buttons:textures/gui/title/multiplayer_hover.png"
    }
  ]
}
```

If the images are fixed, put them inside the mod jar:

```text
assets/amethyst_title_buttons/textures/gui/title/singleplayer.png
assets/amethyst_title_buttons/textures/gui/title/singleplayer_hover.png
assets/amethyst_title_buttons/textures/gui/title/multiplayer.png
assets/amethyst_title_buttons/textures/gui/title/multiplayer_hover.png
```

If the images must be controlled by Amethyst without rebuilding the mod jar,
generate an Amethyst resource pack before launch and have the mod reference
textures from that pack.

## Pre-Launch Injection From Amethyst

Create a helper such as:

```text
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleButtonInjector.java
```

Suggested API:

```java
public final class TitleButtonInjector {
    public static void inject(Context context, File gameDir, String versionId) throws IOException {
        // 1. Copy the correct customization mod jar for the target Minecraft version.
        // 2. Write or update <gameDir>/config/amethyst-title-buttons.json.
        // 3. If textures are external, generate/update a resource pack.
        // 4. If using a resource pack, enable only the Amethyst-owned pack entry.
    }
}
```

Call it from:

```text
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java
```

inside `launchMinecraft(...)`, after:

```java
File gamedir = Tools.getGameDirPath(minecraftProfile);
```

and before:

```java
JREUtils.launchJavaVM(...)
```

This keeps the user experience Amethyst-owned: the user does not manually edit
the game directory.

## Mod Loader Choice

### Fabric Or Quilt Profile

This is the simplest implementation.

Amethyst copies:

```text
amethyst-title-buttons-1.21.x-fabric.jar
```

to:

```text
<gameDir>/mods/amethyst-title-buttons.jar
```

The mod uses Mixin to customize `TitleScreen`.

### NeoForge Profile

Use a NeoForge mod jar with the same config format. Keep the Amethyst-side
injection API identical so only the injected jar differs.

### Vanilla Profile

Vanilla has no mod loader, so a normal mod jar will not run.

For a strict vanilla profile, use a Java agent or classpath transformer:

```text
-javaagent:<amethyst-private-dir>/amethyst-title-buttons-agent.jar
```

This avoids relying on `<gameDir>/mods`, but it is more fragile because it must
transform Minecraft's obfuscated classes for each target version.

For 1.21.x, the practical recommendation is to use a Fabric/Quilt profile.

## Mixin Design

The mod should inject into `TitleScreen`.

Recommended behavior:

1. Let vanilla `TitleScreen.init()` run.
2. Find the vanilla target buttons by action or translation key.
3. Remove or hide only the buttons managed by Amethyst.
4. Add custom widgets based on `amethyst-title-buttons.json`.
5. Leave unrelated widgets alone, such as accessibility, language, copyright,
   Realms notifications, demo warnings, or mod-loader-added buttons.

Do not blindly clear every widget from the screen. Other mods may add their own
buttons, and Minecraft can add version-specific widgets.

## Custom Widget Behavior

Use a custom widget class for image buttons.

The widget should support:

- text fallback if the texture cannot load
- normal texture
- hover/focused texture
- disabled texture or alpha
- configurable width and height
- anchor-based coordinates
- narration text for accessibility
- click actions

Suggested actions:

```text
singleplayer
multiplayer
options
quit
open_url
open_screen
join_server
hidden
```

For `singleplayer` and `multiplayer`, call the same Minecraft methods that the
vanilla title screen uses. Avoid hardcoding screen construction in multiple
places; wrap actions in one mod-side command resolver.

## Coordinate Model

Use anchors instead of absolute-only positions so the layout works across phone
and tablet sizes.

Supported anchors:

```text
top_left
top
top_right
left
center
right
bottom_left
bottom
bottom_right
```

Example interpretation:

```json
{
  "x": { "anchor": "center", "offset": -102 },
  "y": { "anchor": "top", "offset": 104 },
  "width": 98,
  "height": 20
}
```

For a `center` x anchor:

```text
x = screenWidth / 2 + offset
```

For a centered button, decide whether `x` means the left edge or the center.
Document it and keep it stable. A good convention is:

```text
left = anchorX + offset
```

## Config Location

Amethyst writes:

```text
<gameDir>/config/amethyst-title-buttons.json
```

The mod reads that file on title-screen initialization.

Rules:

- If the file is missing, use mod defaults.
- If the file is invalid, log the error and use defaults.
- If an action is unknown, hide or disable only that button.
- Do not crash the game because of a bad customization file.

## Texture Strategy

There are two valid approaches.

### Static Textures

Put PNG files inside the mod jar.

Best when:

- the branding is fixed
- images change only when Amethyst is rebuilt
- no runtime texture editing is needed

### Amethyst-Generated Texture Pack

Amethyst creates:

```text
<gameDir>/resourcepacks/amethyst-title-buttons.zip
```

Best when:

- button images are selected from the Android launcher
- images are downloaded or generated by Amethyst
- button art changes without rebuilding the mod jar

If using this path, Amethyst must also enable its resource pack in
`options.txt`, while preserving the user's existing packs.

## Versioning

Button customization is version-sensitive.

Use one of these strategies:

- one mod jar per supported Minecraft version line
- one mod jar per loader and mappings version
- one Java agent per exact Minecraft version

For 1.21.x, keep the first implementation narrow:

```text
amethyst-title-buttons-1.21.x-fabric.jar
```

Add broader support only after the 1.21.x path is stable.

## Testing

1. Create or select a 1.21.x Fabric/Quilt profile.
2. Launch from Amethyst.
3. Confirm Amethyst copied the mod jar to `<gameDir>/mods`.
4. Confirm Amethyst wrote `<gameDir>/config/amethyst-title-buttons.json`.
5. Confirm Minecraft reaches the title screen.
6. Verify button position, size, image, hover state, and click action.
7. Change `buttons.json` in Amethyst assets, rebuild, and verify the next launch
   applies the new layout.
8. Test with another mod that adds a title-screen button to confirm unrelated
   widgets are preserved.

## Summary

For custom button layout and behavior, Amethyst should not try to modify Android
views. The title screen is inside Minecraft. Amethyst should inject a small
Minecraft-side customization layer before launch, then feed it JSON/images from
Amethyst-owned assets.
