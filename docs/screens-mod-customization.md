# Amethyst Screens Mod — Customization Guide

This is the canonical guide for the **`amethyst_title_screen`** Fabric mod (kept under that id for historical reasons; functionally it now covers every screen in the game). The mod reads `<gameDir>/config/amethyst-screens.json` and rewrites the in-game UI accordingly.

**Scope of what this mod can do, from JSON alone:**

- Hide / replace / overlap / add buttons on **any** screen — title, pause, options, video, sound, controls, world select, world create, multiplayer, Realms, advancements, inventory, every container, every Mojang-shipped or third-party-shipped Screen subclass.
- Replace the title-screen "Minecraft Java Edition" logo with custom text (optionally animated).
- Hide the in-game Mojang loading splash.
- Apply uniform visual transformations across every screen: scale all buttons, scale all fonts, prefix / suffix / uppercase every visible word.

**What requires Java (small extension, not core):**

- Defining a brand-new **action type** that isn't `minecraft` / `open_url`. Third-party mods can register their own via the [`ActionHandler` SPI](#action-handler-spi-defining-new-action-types) without touching this mod.

The rest is JSON.

---

## Vanilla vs Fabric — required reading

The mod **only works on a Fabric profile**. Selecting plain `1.21.11` will not change anything; vanilla Minecraft has no concept of mods. The launcher copies the mod jar into `<gameDir>/mods/` either way — vanilla just ignores it.

To verify which one is running, look at the launch log:

```
Info: Selected Minecraft version: fabric-loader-0.19.2-1.21.11    ← mod will load
Info: Selected Minecraft version: 1.21.11                          ← mod will NOT load
```

And later, in the Minecraft client log:

```
[INFO] [FabricLoader/]: Loading N mods:
    - amethyst_title_screen 0.1.0
    ...
```

If you don't see that mod listed, the rest of this document doesn't apply to your current launch.

---

## Config file location

The mod loads `<gameDir>/config/amethyst-screens.json`. Amethyst's Android side copies this file on every launch from the bundled asset at:

```
app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/amethyst_screens.json
```

If you only want to customize what ships with the Amethyst app, edit that bundled file. If you want to override locally on a particular device, edit `<gameDir>/config/amethyst-screens.json` directly — Amethyst will overwrite it on the next launch, so back it up if you want it permanent.

The bundled default that lives inside the mod jar (`assets/amethyst_title_screen/screens.default.json`) is only used as a fallback when no on-disk config exists. Don't edit it for routine customization; edit the Amethyst-side bundled file instead.

---

## Schema v2 at a glance

```json
{
  "schema": 2,
  "enabled": true,

  "defaults": {
    "buttonScale": 1.0,
    "fontScale": 1.0,
    "textSuffix": null,
    "textPrefix": null,
    "uppercase": false
  },

  "classMap": {
    "net.minecraft.client.gui.screens.TitleScreen": "title"
  },

  "screens": [
    {
      "id": "title",
      "logo": { "mode": "text", "text": "AMETHYST", "animated": true, "y": 36 },
      "buttons": [
        { "id": "singleplayer", "mode": "hide", "matchTranslationKey": "menu.singleplayer" },
        { "id": "mono", "mode": "add", "label": "Mono",
          "x": { "anchor": "center", "offset": -102 },
          "y": { "anchor": "top",    "offset": 104  },
          "width": 98, "height": 20,
          "action": { "type": "minecraft", "name": "singleplayer" } }
      ]
    }
  ]
}
```

Three top-level fields beyond the legacy schema-1 shape:

| Field | Purpose |
|---|---|
| `defaults` | Global visual transformations applied to every screen the mod touches. See [Defaults](#defaults---global-visual-transformations). |
| `classMap` | Optional `class FQN → friendly id` rename map. Without it, the screen id is auto-derived from the class simple name in `snake_case` (see [Screen ID resolution](#screen-id-resolution)). |
| `screens` | Per-screen rules. Same shape as schema-1; each rule's `id` matches a resolved screen id from `classMap` or the auto-derived default. |

Set `"enabled": false` at the top level to disable the mod entirely without uninstalling.

---

## Screen ID resolution

Every screen's id is determined by this lookup, in order:

1. **`classMap` lookup** — if the screen's fully-qualified class name is a key in `classMap`, the value is used as the id.
2. **Auto-derive from class simple name** in `snake_case`. `TitleScreen` → `title_screen`, `PauseScreen` → `pause_screen`, `SelectWorldScreen` → `select_world_screen`.

The auto-derive layer means **every screen subclass is reachable from JSON immediately**, even ones added in future Minecraft versions or by third-party mods. You only need `classMap` when the auto-derived id is ugly and you want a shorter name.

```json
"classMap": {
  "net.minecraft.client.gui.screens.PauseScreen":   "pause",
  "net.minecraft.client.gui.screens.options.OptionsScreen": "options",
  "net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen": "multiplayer"
}
```

Then your `screens[]` entries use `id: "pause"`, `id: "options"`, `id: "multiplayer"` instead of the auto-derived `pause_screen` / `options_screen` / `join_multiplayer_screen`.

The bundled config remaps `TitleScreen → "title"` so the title-screen rule reads naturally. Everything else uses auto-derive by default.

---

## Defaults — global visual transformations

These apply uniformly to every screen the mod touches (which, with the generic `ScreenMixin`, is every screen subclass).

| Field | Type | Effect |
|---|---|---|
| `buttonScale` | float | Multiplier for every `AbstractWidget` (buttons, sliders, edit boxes) width and height. `0.5` shrinks everything by half. `null` / `1.0` = identity. |
| `fontScale` | float | Multiplier for every screen-rendered string's font size. `0.5` halves text. `null` / `1.0` = identity. |
| `textSuffix` | string | Appended to every visible word. `".c"` → `Singleplayer.c`. `null` = none. |
| `textPrefix` | string | Prepended to every visible word. `null` = none. |
| `uppercase` | boolean | When `true`, every visible glyph is uppercased. |

Word = a run of non-whitespace characters. Whitespace is preserved as-is.

### Diagnostic sweep recipe

Use this when you want to visually confirm the mod is reaching every screen — anything that doesn't get transformed is a surface the mod isn't touching, and you'll know exactly where to add coverage.

```json
"defaults": {
  "buttonScale": 0.5,
  "fontScale": 0.5,
  "textSuffix": ".c"
}
```

Walk the game: title → options → video / sound / controls / skin → multiplayer → add server → world select → world create → pause → inventory → chest → anvil → advancements → statistics → social → F3 debug → chat → death → disconnected.

Anything that still shows full-size buttons or non-`.c` text is a path the mod doesn't intercept — usually because the text was rendered via a code path our mixins don't cover (e.g., direct `Font.drawInBatch` for in-world signs, or a custom `FormattedCharSequence` overload). Note the screen and report it; we'll add coverage.

This config also ships as the default — open the bundled `amethyst_screens.json` and you'll see the sweep applied.

---

## Per-screen rules (`screens[]`)

Each entry is a `ScreenRule`. Shape unchanged from schema 1:

```json
{
  "id": "<resolved-screen-id>",
  "logo": { ... },                // title-screen only; ignored elsewhere
  "buttons": [ ButtonRule, ... ]
}
```

### Button rules

```json
{
  "id": "free-form identifier, used in logs only",
  "mode": "hide" | "replace" | "add",
  "matchTranslationKey": "menu.singleplayer",
  "label": "Mono",
  "x": { "anchor": "center|left|right|top_left|...", "offset": -102 },
  "y": { "anchor": "...",                          "offset": 104 },
  "width": 98, "height": 20,
  "action": { "type": "minecraft|open_url|<your_type>", "name": "singleplayer", "url": "https://..." }
}
```

Modes:

| `mode` | Removes the matched vanilla button? | Adds a new button? | Use case |
|---|---|---|---|
| `hide` | yes | no | Remove a vanilla button |
| `replace` | yes | yes | Overlap, vanilla removed |
| `add` | no | yes | New button at any coordinates, or overlay on top of vanilla |

Matching: `matchTranslationKey` finds the vanilla button whose `Component.translatable(...)` key matches. Use the keys from `assets/minecraft/lang/en_us.json` (e.g., `menu.singleplayer`, `menu.online`, `gui.done`). If a button uses a non-translatable component (literal text), it can't be matched today — you can hide it by class via a more specific mixin if needed.

Anchors:

```
top_left ─── top ─── top_right
   │                    │
  left      center     right
   │                    │
bottom_left ─ bottom ─ bottom_right
```

`offset` is added to the anchor in pixels. Positive `x.offset` moves right; positive `y.offset` moves down. Buttons are positioned by their top-left corner. Standard vanilla button size is 200 × 20.

### Built-in action types

| `action.type` | Required fields | Effect |
|---|---|---|
| `minecraft` | `action.name` ∈ `singleplayer`, `multiplayer`, `realms`, `options`, `quit` | Opens the corresponding vanilla screen, or quits the game for `quit`. |
| `open_url` | `action.url` | Opens the URL via `Util.getPlatform().openUri(...)`. On Android via Amethyst, fires the system browser intent. |
| `noop` | — | Does nothing. Useful for buttons that exist only as visual labels. |

If `action.name` is omitted, the mod derives one from the matched translation key (`menu.singleplayer` → `singleplayer`, etc.).

### Title screen logo

The `logo` field on the title-screen rule replaces (or hides) the "Minecraft / Java Edition" logo image.

```json
"logo": {
  "mode": "vanilla" | "hide" | "text",
  "text": "AMETHYST",
  "color": 4294967295,
  "y": 36,
  "animated": true
}
```

- `vanilla` (default if `logo` is absent) — render the original Mojang logo.
- `hide` — blank space where the logo used to be.
- `text` — draw the given `text` at 4× font scale centered at the top of the screen. `color` is ARGB; defaults to opaque white. `y` is the top offset in pixels; defaults to 30. `animated` makes the alpha pulse gently (sinusoid, never fully fades).

The logo is implemented by `@Redirect`-ing the call to `LogoRenderer.renderLogo(...)` inside `TitleScreen.render(...)`. Lives in `TitleScreenMixin`.

---

## Loading overlay (Mojang splash)

The vanilla "Mojang Studios" wordmark + red background + progress bar are hidden by `LoadingOverlayMixin`, which `@Injects` at TAIL of `LoadingOverlay.render(...)` and paints an opaque dark fill over the result.

There's no JSON knob for this today — it's an unconditional override. Change the fill color by editing the constant in `LoadingOverlayMixin.java`, or remove the mixin from `amethyst-title-screen.mixins.json` if you want the vanilla splash back. Both require rebuilding the mod jar.

---

## `ActionHandler` SPI: defining new action types

The five built-in action types (`minecraft`, `open_url`, plus the implicit `noop`) cover the common cases. If you need a new one — say `send_chat_command`, `open_my_settings_screen`, `run_macro` — you have two paths.

### Option A — Edit our applier (need to rebuild this mod)

In `ScreenButtonApplier.runMinecraftAction(...)`, add another branch:

```java
} else if ("open_my_settings_screen".equalsIgnoreCase(name)) {
    minecraft.setScreen(new MySettingsScreen(screen));
}
```

Then rebuild the mod jar and reship via Amethyst. Five steps; quick.

### Option B — Drop a separate mod (no rebuild of ours)

This is the preferred path when you're a **different developer** who wants to extend without forking us.

1. **Write an implementation** of [`net.amethystmc.titlescreen.ActionHandler`](../docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/ActionHandler.java) in your own Fabric mod:

   ```java
   package com.example;

   import net.amethystmc.titlescreen.ActionHandler;
   import net.amethystmc.titlescreen.ScreensConfig;
   import net.minecraft.client.gui.screens.Screen;

   public class MyActions implements ActionHandler {
       @Override
       public boolean canHandle(String name) {
           return "send_help_chat".equalsIgnoreCase(name);
       }

       @Override
       public void handle(String name, Screen screen, ScreensConfig.Action action) {
           // ... send /help to the current world, open a custom screen, etc.
       }
   }
   ```

2. **Register it as an entrypoint** in your mod's `fabric.mod.json`:

   ```json
   "entrypoints": {
     "amethyst:action_handler": [
       "com.example.MyActions"
     ]
   }
   ```

3. **Ship your mod jar** alongside ours. At click time, `ScreenButtonApplier` asks every registered handler — in Fabric discovery order — whether it `canHandle(name)`. The first to say yes runs `handle(...)`. If none claim it, the built-in actions take over as a fallback.

4. **Reference your new type from JSON**:

   ```json
   "action": { "type": "minecraft", "name": "send_help_chat" }
   ```

   (The `type` field is largely informational today — only `open_url` is special-cased. All other types route through the SPI handlers + built-in name dispatch by `action.name`. Use `"type": "minecraft"` or invent your own; the `name` is what matters.)

You don't need to fork or rebuild this mod. As long as your jar is in `<gameDir>/mods/`, Fabric will discover your handler.

### When to use which

- Forking + rebuilding (Option A) — fastest if you control this codebase and want one or two custom actions baked in.
- SPI (Option B) — required when distributing extensions independently, or when you want third-party developers to extend without sending pull requests.

---

## Adding coverage for a new screen — worked example

A teammate wants to hide the "Notifications" button on the Realms main screen.

1. **Find the class name.** Open the in-game log on the screen and look at the
   `[amethyst-screens] <screen_id> mixin fired; found N button(s): <translation-keys>` line. The screen id is auto-derived from the class simple name. If the auto-derived name is awkward, remap it.

2. **(Optional) Add a `classMap` entry** for a friendlier id:

   ```json
   "classMap": {
     "com.mojang.realmsclient.gui.screens.RealmsMainScreen": "realms_main"
   }
   ```

3. **Add a screen rule** in `screens[]`:

   ```json
   {
     "id": "realms_main",
     "buttons": [
       { "id": "hide-notifications", "mode": "hide", "matchTranslationKey": "mco.notifications.title" }
     ]
   }
   ```

4. **Edit either**:
   - `app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/amethyst_screens.json` — ships with the Amethyst APK; affects all users.
   - `<gameDir>/config/amethyst-screens.json` — local override; gets overwritten by Amethyst on next launch unless you also change the bundled file.

5. **Restart Amethyst, launch a Fabric profile, open the Realms screen** to verify. No Java changes, no rebuild.

If the matcher reports `NO MATCH` for the translation key, either:
- The button uses a non-translatable literal component (we can't match it from JSON; needs a more specific mixin).
- The translation key is different from what you guessed. Set the diagnostic-sweep `textSuffix` in `defaults`, open the screen, and read the suffixed text to find the right key in `assets/minecraft/lang/en_us.json`.

---

## Mixin layout reference

For developers reading the code:

| Mixin | Target | Job |
|---|---|---|
| `ScreenMixin` | `net.minecraft.client.gui.screens.Screen` | `@Inject` at TAIL of `init()`. Resolves screen id, calls `ScreenButtonApplier.apply(screen, id, config)`. Covers every Screen subclass uniformly. |
| `TitleScreenMixin` | `TitleScreen` | `@Redirect` on `LogoRenderer.renderLogo(...)` for logo replacement. Nothing else here — buttons go through `ScreenMixin`. |
| `LoadingOverlayMixin` | `LoadingOverlay` | `@Inject` at TAIL of `render()` to overpaint the Mojang splash. |
| `GuiGraphicsTextMixin` | `GuiGraphics` | `@ModifyVariable` on String/Component args of `drawString(...)` for text rewrites. `@Inject` HEAD/RETURN to push/pop a scale matrix for font scale. |
| `AbstractWidgetMixin` | `AbstractWidget` | `@ModifyVariable` on `setWidth(int)` / `setHeight(int)` args for button scale. |
| `ScreenAccessor` (interface mixin) | `Screen` | `@Accessor` / `@Invoker` on `children`, `renderables`, `narratables`, `addRenderableWidget(...)`. Used by `ScreenButtonApplier`. |

All registered in `amethyst-title-screen.mixins.json` under `client`.

---

## Build / ship / verify

```bash
# Build the mod jar
cd docs/title-screen-mod-code/amethyst-title-screen-mod
gradle build

# Ship it to the Amethyst APK's asset path
cp build/libs/amethyst-title-screen-0.1.0.jar \
   ../../../app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/amethyst-title-screen.jar

# Rebuild Amethyst APK, install on device
# PLAY a Fabric 1.21.11 profile
```

The `TitleScreenModInstaller` copies the bundled jar + config from the APK into `<gameDir>/mods/` and `<gameDir>/config/` on every PLAY, overwriting whatever's there. So shipping a new jar via APK update is enough — users don't need to clear the game dir.

To verify what shipped, grep the Minecraft log for `[amethyst-screens]`. You should see one `mixin fired` line per screen opened, with the resolved screen id and the buttons it found.

---

## Disabling without uninstalling

Set `"enabled": false` at the top of `amethyst_screens.json`. Every mixin honors the flag and skips its work — no buttons rewritten, no text rewritten, no scale applied, no logo replacement. The mod jar is still loaded by Fabric but has zero visible effect.

To revert just the defaults block (without disabling the per-screen rules):

```json
"defaults": {
  "buttonScale": 1.0,
  "fontScale": 1.0,
  "textSuffix": null,
  "textPrefix": null,
  "uppercase": false
}
```

Identity values; mixins early-out before allocating.

---

## Commits

- `dad74f7` — title-screen logo replacement (existing).
- `2614d36` — `LoadingOverlayMixin` (existing).
- `7199e2c` — LDPlayer runbook (existing).
- `(this work)` — generic `ScreenMixin` covering every screen, `GuiGraphicsTextMixin` + `AbstractWidgetMixin` for defaults-driven transforms, `ActionHandler` SPI, schema-2 config renamed to `amethyst-screens.json`.
