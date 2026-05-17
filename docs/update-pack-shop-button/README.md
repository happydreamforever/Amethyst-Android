# Amethyst-Android update pack — Screens customization + on-screen Shop button

This pack collects every file changed in `main` since commit
`7199e2c` (15 commits, `2aab5d5..e6fe95e`). It covers two complete
features that ship together:

1. **Screens customization framework** — a Fabric mod (`amethyst_screens`)
   that hides, replaces, repositions, or adds buttons on every Minecraft
   screen (title, pause, options, multiplayer, every container, Realms,
   etc.) driven entirely from a JSON file in `<gameDir>/config/`.

2. **On-screen Shop button** — a new control type on the Android touch
   overlay that runs a chat command (e.g. `/shopgui`) with one tap, with
   *no* chat overlay flash on screen. Built on top of the screens mod's
   command-dispatch path.

The `files/` directory mirrors the project root, so applying the pack is
a single recursive copy:

```bash
cp -a docs/update-pack-shop-button/files/. <target-project-root>/
```

After copying, you still need to:

- Delete the legacy paths listed in [Files removed since 7199e2c](#files-removed-since-7199e2c).
- Rebuild the Android app (Android Studio or `./gradlew :app_pojavlauncher:assembleDebug`).
- If you're an existing user, follow [Refreshing existing installs](#refreshing-existing-installs).

---

## Architecture in one diagram

```
   Android touch overlay (Dalvik VM)              Minecraft client JVM (OpenJDK)
   ────────────────────────────────────           ─────────────────────────────
                                                  
   ControlButton                                  amethyst_screens mod
   (SPECIALBTN_COMMAND, e.g. "Shop")              ├── MinecraftMixin (tick HEAD)
        │                                         │     drains queue every tick
        │ enqueue(cmd)                            │
        ▼                                         │
   AmethystCommandQueue                           ▼
   (writes file atomically)                       CommandBridge
        │                                         (reads + deletes file)
        │                                         │
        ▼                                         ▼
   $TMPDIR/amethyst-cmd/<id>.cmd  ◀━━━━━━━━━━━━━━ same path, both JVMs
                                                  
                                                  player.connection.sendCommand("shopgui")
                                                  → server opens shop GUI
```

The two JVMs cannot share Java statics — they're distinct class
hierarchies hosted in one process by PojavLauncher, with native bridges
in `app_pojavlauncher/src/main/jni/` syncing specific state. We
sidestep that by using **file IPC** in the shared Android cache dir
(both JVMs inherit the same `TMPDIR` env var). One file per command,
atomic publish via `.cmd.tmp` → `.cmd` rename, polled once per client
tick.

---

## Part 1 — Customizing buttons on any screen

The mod reads `<gameDir>/config/amethyst-screens.json`. The launcher
overwrites that file from `app_pojavlauncher/src/main/assets/amethyst_screens_mod/config/amethyst_screens.json`
on every launch via `AmethystScreensInstaller`, so the bundled config
is the source of truth.

### 1.1 Resolve a screen → rule id

`ScreenIdResolver.resolve(...)` runs every time a screen opens:

1. Look up `screen.getClass().getName()` in `classMap`. The runtime
   FQN is **mojmap in dev** (`net.minecraft.client.gui.screens.TitleScreen`)
   but **intermediary in prod** (`net.minecraft.class_442`), so the
   bundled config keys *both forms* against the rule id.
2. If still no match, also try the intermediary FQN derived via
   `MappingResolver.unmapClassName("intermediary", runtimeFqn)`.
3. Otherwise, auto-derive: `snake_case(class.getSimpleName())`. In
   prod that gives `class_NNN`, which won't match a friendly rule id —
   so for any screen you care about, add a `classMap` entry.

The shipped config has 140 `classMap` entries covering every screen
rule in the file. Numbers were taken from Fabric's 1.21.11 intermediary
mappings (cached locally at
`~/.gradle/caches/fabric-loom/1.21.11/...`) — they are not guesses.

### 1.2 Per-screen rules

Each entry in the top-level `screens` array describes one screen:

```json
{
  "id": "join_multiplayer_screen",
  "_classFqn": "net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen",
  "buttons": [
    { "id": "direct-vanilla",
      "mode": "replace",
      "matchTranslationKey": "selectServer.direct",
      "label": "Dir" }
  ]
}
```

| Mode       | Effect                                                                                       |
|------------|----------------------------------------------------------------------------------------------|
| `vanilla`  | Documentation-only — leave the vanilla button untouched. Used as a template.                 |
| `hide`     | Remove the vanilla button (matched by `matchTranslationKey`).                                |
| `replace`  | Same button instance, mutated in place: new label / position / size. **Click handler preserved** unless the rule sets its own `action`. |
| `add`      | Insert a new button at the configured position. Requires an `action`.                        |

Replace-without-action mutates the existing vanilla Button via
`setMessage`/`setX`/`setY`/`setWidth`/`setHeight`, so e.g. relabeling
"Direct Connection" to "Dir" keeps the original handler that opens
the direct-connect screen.

### 1.3 Positioning a button

```json
"x": { "anchor": "right",  "offset": -10 },
"y": { "anchor": "bottom", "offset": -10 }
```

Anchors: `left` / `right` / `center` on X, `top` / `bottom` / `center`
on Y. The offset is in pixels relative to the anchor edge.

### 1.4 Button action types

```json
"action": { "type": "minecraft", "name": "multiplayer" }
"action": { "type": "open_url", "url": "https://example.com" }
"action": { "type": "command",   "command": "shopgui" }   // (in-game only; see Part 2)
```

`minecraft` action names: `singleplayer`, `multiplayer`, `realms`,
`options`, `quit`, `noop`. Third-party mods can register new types by
implementing `ActionHandler` and exposing the
`amethyst:action_handler` Fabric entrypoint.

### 1.5 End-to-end example — rename "Direct Connection" to "Dir"

```jsonc
// app_pojavlauncher/src/main/assets/amethyst_screens_mod/config/amethyst_screens.json
{
  "classMap": {
    "net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen": "join_multiplayer_screen",
    "net.minecraft.class_500":                                              "join_multiplayer_screen"
  },
  "screens": [
    {
      "id": "join_multiplayer_screen",
      "buttons": [
        { "id": "direct-vanilla", "mode": "replace",
          "matchTranslationKey": "selectServer.direct",
          "label": "Dir" }
      ]
    }
  ]
}
```

Launch log signal on success:

```
[amethyst-screens] init join_multiplayer_screen (net.minecraft.class_500) enabled=true
[amethyst-screens] join_multiplayer_screen   rule id=direct-vanilla mode=replace match=selectServer.direct -> matched
```

### 1.6 Discovering an unknown screen's intermediary FQN

Open the screen once and read the log:

```
[amethyst-screens] init class_476 (net.minecraft.class_476) ...
[amethyst-screens] no rule for id=class_476 (fqn=net.minecraft.class_476) — add a classMap entry...
```

Drop `"net.minecraft.class_476": "<your-id>"` into `classMap`, add a
matching `screens` entry, and the rule starts firing on the next open.

---

## Part 2 — The on-screen Shop button (`/shopgui` with one tap)

### 2.1 New control type — `SPECIALBTN_COMMAND` (-10)

`ControlData` gained:

- `public static final int SPECIALBTN_COMMAND = -10;`
- `public String commandString;` — the command name without leading slash.

The bundled `default.json` ships a Shop entry in the bottom-right corner
that types `shopgui` on tap, with the white `icons/shop.png` Material
icon as its visual:

```json
{ "keycodes": [-10,0,0,0],
  "name": "Shop",
  "commandString": "shopgui",
  "iconAsset": "icons/shop.png",
  "dynamicX": "${right} - ${margin}",
  "dynamicY": "${bottom} - ${margin}",
  "width": 50, "height": 50 }
```

The `iconAsset` field is new and works for any button — load any PNG
from `assets/...` to replace the text label.

### 2.2 Tap → command pipeline

```
ControlButton.sendCommandString
   │ guarded on CallbackBridge.isGrabbing() (must be in gameplay)
   ▼
AmethystCommandQueue.enqueue (Dalvik side, in package org.lwjgl.glfw)
   │ writes UTF-8 to $TMPDIR/amethyst-cmd/<counter>-<uuid>.cmd.tmp
   │ atomic renameTo() → .cmd
   ▼
file lands in shared cache dir   ◀── both JVMs see the same path
                                     via inherited TMPDIR env var
   ▲
   │ poll once per tick
CommandBridge.drain (JRE side, in mod)
   │ listFiles("*.cmd"), read+delete each, return as strings
   ▼
MinecraftMixin (HEAD of Minecraft.tick)
   │ for each cmd: player.connection.sendCommand(cmd)
   ▼
server receives unsigned ChatCommandPacket → opens shop GUI
```

### 2.3 Why file IPC and not a shared Java queue

The first attempt put `AmethystCommandQueue` in `org.lwjgl.glfw` and
called it directly from the mod. The launch log spelled out why that
doesn't work:

```
[amethyst-screens] CommandBridge: AmethystCommandQueue not visible
   from mod classloader -- cause=java.lang.ClassNotFoundException
```

PojavLauncher hosts the Android launcher (Dalvik) **and** the embedded
OpenJDK (Minecraft/Knot) as two distinct JVMs in one process. There's
no shared class hierarchy between them — `CallbackBridge` has separate
source files in `app_pojavlauncher/.../glfw/CallbackBridge.java` and
`jre_lwjgl3glfw/.../glfw/CallbackBridge.java`, with JNI bridges in
`app_pojavlauncher/src/main/jni/input_bridge_v3.c` syncing specific
state between them. Adding a JNI bridge per feature isn't worth it.

File IPC through the Android cache dir sidesteps all of that. Cost:
one `listFiles` per client tick on an almost-always-empty directory
(microseconds against the 50ms tick budget).

### 2.4 Why direct `sendCommand` and not GLFW typing

The original implementation opened the vanilla `ChatScreen` (T key),
typed each char as a GLFW char event, and pressed Enter. It worked but
flashed the chat input for ~200ms on every tap. Dispatching via
`player.connection.sendCommand` from inside the JVM bypasses the chat
screen entirely — no visible flash, ~50ms worst-case latency (one
client tick).

### 2.5 Adding your own command buttons

In `app_pojavlauncher/src/main/assets/default.json`, drop another
entry with `"keycodes":[-10,0,0,0]` and any `"commandString"` (e.g.
`"warp home"`, `"tpa someone"`). Position via the same anchor
expressions as the other buttons.

---

## Files in this pack

### Launcher (Android / Dalvik side)

| Path | Why |
|------|-----|
| `app_pojavlauncher/src/main/assets/amethyst_screens_mod/config/amethyst_screens.json` | Screens config — copied to `<gameDir>/config/amethyst-screens.json` on every launch. |
| `app_pojavlauncher/src/main/assets/amethyst_screens_mod/mods/1.21.11/amethyst-screens.jar` | Built mod jar — copied to `<gameDir>/mods/` for Fabric profiles only. |
| `app_pojavlauncher/src/main/assets/default.json` | Default on-screen control layout — adds the Shop button. |
| `app_pojavlauncher/src/main/assets/icons/shop.png` | White shopping-cart PNG used by the Shop button. |
| `app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/amethystscreens/AmethystScreensInstaller.java` | Copies the mod jar + config into `<gameDir>` before JLI_Launch. |
| `app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/customcontrols/ControlData.java` | `SPECIALBTN_COMMAND`, `commandString`, `iconAsset` fields. |
| `app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/customcontrols/buttons/ControlButton.java` | Dispatches command tap to the queue; loads + draws icon bitmap. |
| `app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java` | Calls `AmethystScreensInstaller.install(...)` in `launchMinecraft(...)`. |
| `app_pojavlauncher/src/main/java/org/lwjgl/glfw/AmethystCommandQueue.java` | Writes the command file in the shared cache dir. |

### Mod source (built into the jar)

| Path | Why |
|------|-----|
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/AmethystScreensClient.java` | Fabric `ClientModInitializer`. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/ScreensConfig.java` | JSON schema mapper (config + `classMap` + `screens` rules). |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/ScreenIdResolver.java` | Runtime FQN → rule id, with intermediary-FQN fallback. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/ScreenButtonApplier.java` | Hide / replace / add logic; in-place mutate preserves vanilla handler. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/ActionHandler.java` | SPI for third-party action types. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/TextTransformer.java` | Global text transforms (prefix / suffix / uppercase). |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/CommandBridge.java` | Drains `$TMPDIR/amethyst-cmd/*.cmd` on the mod side. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/ScreenMixin.java` | `init(II)V` TAIL injection — every screen dispatches through here. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/MinecraftMixin.java` | Tick HEAD injection — drains command queue and calls `sendCommand`. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/ScreenAccessor.java` | Mixin accessor to mutate Screen's widget lists. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/TitleScreenMixin.java` | Optional logo replacement on the title screen. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/LoadingOverlayMixin.java` | Optional Mojang-splash overpaint. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/AbstractWidgetMixin.java` | Global button scaling. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/GuiGraphicsTextMixin.java` | Global text-transform injection point. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/resources/amethyst-screens.mixins.json` | Mixin manifest (lists the 8 mixins above). |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/resources/fabric.mod.json` | Mod id `amethyst_screens`, entrypoint, mixin config, depends. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/resources/assets/amethyst_screens/screens.default.json` | In-jar default config (fallback if external file is missing). |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/gradle.properties` | Mod / MC / Fabric / Loom versions. |
| `docs/title-screen-mod-code/amethyst-title-screen-mod/gradle/wrapper/gradle-wrapper.{jar,properties}`, `gradlew` | Standalone build wrapper (Gradle 9.2.0, required by Loom 1.14.10). |

### Docs

| Path | Why |
|------|-----|
| `docs/screens-mod-customization.md` | Long-form user guide for the JSON schema (full reference). |
| `docs/title-screen-mod-customization.md` | Thin pointer to the screens guide for old bookmarks. |
| `docs/title-screen-mod-code/amethyst-android-integration/...` | Standalone integration snippets for porting the mod into a different launcher. |

---

## Files removed since 7199e2c

Delete these from the target project after applying the pack:

- `app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json`
- `app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/amethyst-title-screen.jar` (and the parent dirs once empty)
- `docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json`
- `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/AmethystTitleScreenClient.java`
- `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/TitleScreenButtonApplier.java`
- `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/TitleScreenConfig.java`
- `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/resources/assets/amethyst_title_screen/title_screen.default.json`

These are the legacy `amethyst_title_screen` mod id paths. The new mod
id is `amethyst_screens`; everything was renamed and moved to
`net.amethystmc.screens.*`.

---

## Refreshing existing installs

The launcher's installer uses `copyAssetFile(..., false)` (don't
overwrite), so existing user data is preserved:

- `<gameDir>/controlmap/default.json` — keeps the user's saved touch
  layout. Won't pick up the new Shop button or the new corner position
  automatically. Workaround: either delete the file on the device
  (next launch re-seeds it) or add a Shop button manually via the
  in-app controls editor (pick `SPECIAL_CMD` and set `commandString`
  via JSON).
- `<gameDir>/config/amethyst-screens.json` — this one *is* overwritten
  on every launch (different code path), so config changes ship
  automatically.

---

## Commit timeline (this pack covers all of these)

```
e6fe95e debug: catch+log around sendCommand to confirm dispatch reaches the wire
88b77ba fix:   cross-JVM command bridge via shared cache dir, not classloader
a62e2ff debug: log command-queue path end-to-end to diagnose Shop button no-op
7cf0936 feat:  silent command dispatch + PNG icon for on-screen Shop button
cee31f9 default-layout: move Shop button from top row to bottom-right corner
24a4f11 fix:   replace mode without explicit action preserves vanilla click handler
9b3a1e0 config: populate classMap for every screen rule
55ff23f feat:  command-string special button; ship Shop /shopgui in default layout
e13d016 refactor: rename mod to amethyst_screens; classMap supports intermediary FQN
d7dfa97 fix:   ScreenMixin targets init(II)V (the final entrypoint) instead of init()V
096e8f5 refactor: rename to AmethystScreensInstaller / amethyst-screens.jar
3b1f74a docs:  annotate every screen entry with vanilla label/text + kind hint
3e91a85 feat:  comprehensive vanilla-button template covering 70 screens / 367 buttons
74d8244 fix:   rename asset folder, add startup/per-screen heartbeat logs
2aab5d5 feat:  generalize title-screen mod to every Screen, add SPI for action types
```
