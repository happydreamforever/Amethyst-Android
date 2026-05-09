# Minecraft Screen Button Customization

This document explains the Amethyst workflow for adding custom Minecraft
screen buttons, positioning them, styling them with images, and linking actions
to them.

For the recommended Minecraft-side implementation path, see:

```text
docs/title-screen-mod-customization.md
```

`Singleplayer` and `Multiplayer` on the title screen are only examples. The
same config shape can describe buttons for any Minecraft screen, as long as the
Minecraft-side companion mod or agent knows how to target that screen.

## Reference Implementation

The implementation is not currently active in the app source. It is preserved
as reference code under:

```text
docs/screen-button-customization-code/
```

When copied into the active app source, Amethyst prepares the customization
payload before Minecraft starts.

Edit the bundled button config here:

```text
docs/screen-button-customization-code/app_pojavlauncher/src/main/assets/amethyst_screen_buttons/buttons.json
```

Add optional button textures under:

```text
docs/screen-button-customization-code/app_pojavlauncher/src/main/assets/amethyst_screen_buttons/resourcepack/
```

Add an optional Minecraft-side companion mod jar under one of these paths:

```text
docs/screen-button-customization-code/app_pojavlauncher/src/main/assets/amethyst_screen_buttons/mods/amethyst-screen-buttons.jar
docs/screen-button-customization-code/app_pojavlauncher/src/main/assets/amethyst_screen_buttons/mods/<versionId>/amethyst-screen-buttons.jar
```

The Android-side injector is:

```text
docs/screen-button-customization-code/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleButtonInjector.java
```

It is called from:

```text
docs/screen-button-customization-code/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java
```

inside `Tools.launchMinecraft(...)`, after `gamedir` is known and before the
Minecraft JVM starts.

Shared resource-pack and `options.txt` handling lives in:

```text
docs/screen-button-customization-code/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/MinecraftResourcePackUtils.java
```

To activate this workflow, copy files from
`docs/screen-button-customization-code/` back into the repository root so the
paths become:

```text
app_pojavlauncher/src/main/assets/amethyst_screen_buttons/buttons.json
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleButtonInjector.java
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/MinecraftResourcePackUtils.java
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java
```

## What The Reference Implementation Writes At Launch

When active, on every launch, Amethyst writes:

```text
<gameDir>/config/amethyst-screen-buttons.json
```

If resource-pack files exist under
`app_pojavlauncher/src/main/assets/amethyst_screen_buttons/resourcepack/`,
Amethyst also generates:

```text
<gameDir>/resourcepacks/amethyst-screen-buttons.zip
```

and enables:

```text
file/amethyst-screen-buttons.zip
```

in:

```text
<gameDir>/options.txt
```

If a companion mod jar is bundled, Amethyst copies it to:

```text
<gameDir>/mods/amethyst-screen-buttons.jar
```

The user does not manually edit the game directory. Amethyst owns the generated
files.

## Important Runtime Boundary

Android code cannot directly add widgets inside Minecraft screens. Minecraft
draws those screens inside the Java client.

This implementation provides the Amethyst-side delivery path:

- config JSON
- image resource pack
- optional companion mod jar copy
- launch hook

The actual in-game rendering and click behavior must be implemented by a
Minecraft-side companion mod or Java agent that reads
`<gameDir>/config/amethyst-screen-buttons.json`.

For Fabric/Quilt/NeoForge profiles, use a client mod. For strict vanilla
profiles, a Java agent/class transformer is required and must be version-aware.

## Button Config Schema

The config root contains a list of screens. Each screen describes where buttons
should be inserted.

Current bundled example:

```json
{
  "schema": 1,
  "enabled": true,
  "screens": [
    {
      "id": "title",
      "targets": [
        "net.minecraft.client.gui.screens.TitleScreen"
      ],
      "strategy": "append",
      "buttons": [
        {
          "id": "singleplayer",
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
        },
        {
          "id": "multiplayer",
          "label": "Servers",
          "x": {
            "anchor": "center",
            "offset": 4
          },
          "y": {
            "anchor": "top",
            "offset": 104
          },
          "width": 98,
          "height": 20,
          "action": {
            "type": "minecraft",
            "name": "multiplayer"
          }
        }
      ]
    }
  ]
}
```

## Targeting Any Page

Add another entry to `screens`.

Example for a pause-menu-like target:

```json
{
  "id": "pause",
  "targets": [
    "net.minecraft.client.gui.screens.PauseScreen"
  ],
  "strategy": "append",
  "buttons": [
    {
      "id": "website",
      "label": "Website",
      "x": {
        "anchor": "bottom_right",
        "offset": -120
      },
      "y": {
        "anchor": "bottom_right",
        "offset": -32
      },
      "width": 100,
      "height": 20,
      "action": {
        "type": "open_url",
        "url": "https://example.com"
      }
    }
  ]
}
```

`targets` are a contract with the Minecraft-side companion. The companion mod
can match by class name, mapped screen id, or any other internal rule, but the
JSON should stay stable from Amethyst's side.

## Coordinates

Use anchors so layouts work across phone, tablet, and desktop-sized windows.

Recommended anchors:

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

Convention:

```text
left = anchorX + x.offset
top = anchorY + y.offset
```

For example:

```json
{
  "x": {
    "anchor": "center",
    "offset": -102
  },
  "y": {
    "anchor": "top",
    "offset": 104
  },
  "width": 98,
  "height": 20
}
```

The companion mod should clamp or skip buttons that would render outside the
current screen.

## Custom Button Images

To add a button image controlled by Amethyst, place PNG files under the
resource-pack asset root.

Example source files:

```text
app_pojavlauncher/src/main/assets/amethyst_screen_buttons/resourcepack/assets/amethyst_screen_buttons/textures/gui/title/singleplayer.png
app_pojavlauncher/src/main/assets/amethyst_screen_buttons/resourcepack/assets/amethyst_screen_buttons/textures/gui/title/singleplayer_hover.png
```

Reference them from `buttons.json`:

```json
{
  "id": "singleplayer",
  "label": "Solo",
  "texture": "amethyst_screen_buttons:textures/gui/title/singleplayer.png",
  "hoverTexture": "amethyst_screen_buttons:textures/gui/title/singleplayer_hover.png",
  "width": 98,
  "height": 20,
  "action": {
    "type": "minecraft",
    "name": "singleplayer"
  }
}
```

At launch, Amethyst copies everything under:

```text
app_pojavlauncher/src/main/assets/amethyst_screen_buttons/resourcepack/
```

into:

```text
<gameDir>/resourcepacks/amethyst-screen-buttons.zip
```

The companion mod can then load the texture by resource location.

## Actions

Actions are also a contract with the companion mod.

Recommended action types:

```text
minecraft
open_screen
open_url
join_server
run_command
send_chat
keybind
close_screen
hidden
noop
```

Examples:

```json
{
  "type": "minecraft",
  "name": "singleplayer"
}
```

```json
{
  "type": "minecraft",
  "name": "multiplayer"
}
```

```json
{
  "type": "open_url",
  "url": "https://example.com"
}
```

```json
{
  "type": "join_server",
  "host": "play.example.com",
  "port": 25565
}
```

```json
{
  "type": "run_command",
  "command": "/help"
}
```

The companion mod should decide which actions are valid on each screen. For
example, `run_command` only makes sense when a world/server session exists.

## Strategies

`strategy` controls how the companion mod applies the screen entry.

Recommended values:

```text
append
replace_matching
hide_matching
replace_all
```

Use `append` for new buttons.

Use `replace_matching` for cases like `Singleplayer` and `Multiplayer`, where
the companion mod should replace known vanilla buttons but leave unrelated
buttons alone.

Avoid `replace_all` unless the target screen is fully controlled by Amethyst.
It can break vanilla widgets and other mods.

## Companion Mod Expectations

The companion mod should:

- read `<gameDir>/config/amethyst-screen-buttons.json`
- ignore invalid screens/buttons instead of crashing
- preserve unrelated vanilla and modded widgets
- support text fallback when textures are missing
- support hover/focused texture states
- provide narration text for accessibility
- route actions through one action resolver
- log config errors clearly

For the title screen, the companion mod should target:

```text
net.minecraft.client.gui.screens.TitleScreen
```

and map:

```text
minecraft/singleplayer
minecraft/multiplayer
```

to the same behavior as the vanilla buttons.

## What To Update

For button layout, labels, actions, and target screens, update:

```text
app_pojavlauncher/src/main/assets/amethyst_screen_buttons/buttons.json
```

or, while keeping this as documentation-only reference code:

```text
docs/screen-button-customization-code/app_pojavlauncher/src/main/assets/amethyst_screen_buttons/buttons.json
```

For button images, add files under:

```text
app_pojavlauncher/src/main/assets/amethyst_screen_buttons/resourcepack/
```

or the matching path under:

```text
docs/screen-button-customization-code/
```

For the Minecraft-side runtime code, add or replace:

```text
app_pojavlauncher/src/main/assets/amethyst_screen_buttons/mods/amethyst-screen-buttons.jar
```

or version-specific jars:

```text
app_pojavlauncher/src/main/assets/amethyst_screen_buttons/mods/<versionId>/amethyst-screen-buttons.jar
```

For injection behavior, update:

```text
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleButtonInjector.java
```

or:

```text
docs/screen-button-customization-code/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleButtonInjector.java
```

For launch timing, update:

```text
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java
```

or:

```text
docs/screen-button-customization-code/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java
```

## Testing

1. Copy the reference implementation into the active app source.
2. Build and install Amethyst.
3. Launch the target Minecraft profile.
4. Confirm Amethyst wrote:

```text
<gameDir>/config/amethyst-screen-buttons.json
```

5. If textures are bundled, confirm Amethyst wrote and enabled:

```text
<gameDir>/resourcepacks/amethyst-screen-buttons.zip
```

6. If a companion mod is bundled, confirm Amethyst copied:

```text
<gameDir>/mods/amethyst-screen-buttons.jar
```

7. Confirm Minecraft reaches the target screen.
8. Verify button position, size, label, texture, hover state, and action.
9. Change `buttons.json`, rebuild, and verify the next launch applies the new
   layout.

## Summary

Amethyst owns the button customization data and injects it before launch.
Minecraft-side code owns actual screen widget rendering and action execution.
This split keeps the launcher workflow simple while keeping screen-specific
logic inside the Minecraft client where it can safely interact with widgets.
