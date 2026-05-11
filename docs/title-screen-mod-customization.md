# Minecraft In-Game Screen Mod Customization

This document describes the recommended workflow for changing the actual
Minecraft in-game screen UI from Amethyst Launcher. It applies to any
Minecraft `Screen`: title screen, pause menu, options screen, multiplayer
list, world selection, and so on.

Use this when the request is about screen layout or button behavior, not only
translated text.

## Related / Alternative Reference Approaches

This is the **canonical** path and is the only one that supports adding,
removing, moving, resizing, or rebinding screen buttons. Two narrower
approaches live alongside it as reference-only docs. Neither is wired into
the active app source today, but both are intentionally preserved because
they're useful starting points for specific use cases and may be reactivated
or partially adopted later. Treat them as **helpful and referable** even
when the recommended path for the task is this mod-based doc.

- [`docs/title-screen-button-customization.md`](title-screen-button-customization.md)
  — Amethyst-side button customization driven by a bundled resource pack plus
  an optional companion Minecraft jar. The reference Java sits under
  `docs/screen-button-customization-code/` and is **not** currently active in
  the app source. Useful when:
  - You want to ship button visuals (textures, labels) without building a
    Fabric mod, accepting the constraint that vanilla button geometry and
    click behavior stay untouched.
  - You're prototyping how Amethyst should *stage* artifacts under
    `<gameDir>` and want a smaller reference than the full Fabric mod build
    in this document.

- [`docs/title-screen-language-injection.md`](title-screen-language-injection.md)
  — Pure language-string overrides via a generated resource pack injected
  before Minecraft launches. The reference Java sits under
  `docs/language-injection-code/` and is **not** currently active in the app
  source. Useful when:
  - The only requested change is a **text relabel** of an existing button
    (e.g. `Singleplayer` → `Solo`) and you do **not** need to add, hide, or
    move widgets.
  - You want to override Minecraft system text (toasts, command feedback,
    disconnect strings) that has a translation key, without shipping a mod.

Both reference approaches link back to this document as the recommended
path; if your request needs more than a label rewrite or a static visual
overlay, use the mod-based workflow described in the rest of this file.

## What This Mod Can Do To A Button

For any in-game screen, the mod supports three operations on its buttons:

- **hide** — remove a vanilla button so it no longer renders or accepts clicks.
- **overlap** — place a custom button at the same position as a vanilla button
  so it visually covers it and intercepts clicks. The vanilla button can be
  preserved underneath or removed (see `Configure Buttons` below).
- **add** — add a brand-new button at chosen coordinates, with no vanilla
  button matched.

## When To Use A Mod Instead

Use a Minecraft mod (this document) instead of
[language injection](title-screen-language-injection.md) or
[resource-pack button customization](title-screen-button-customization.md)
if the requested behavior is:

- hide `Singleplayer` (or any vanilla button on any screen)
- overlap a vanilla button with a custom one
- add a new button
- change button click behavior
- change button size or position
- show different labels dynamically per account/profile/server

Those changes belong to a screen customization mod, not a language JSON or a
resource-pack overlay.

## Why This Is Better For Buttons

`assets/minecraft/lang/en_us.json` only controls translation values. It can
change `Singleplayer` to `Solo`, but it cannot remove the button, move it,
resize it, replace its click action, or add another widget.

In-game screens are created inside Minecraft's Java client. For Minecraft
1.21.11, the practical customization point is a client-side mod that uses a
mixin on each target screen, applied after vanilla widgets are created. The
reference mod ships with a mixin for `TitleScreen`; additional screens are
added by registering more mixins (see `Extending To Other Screens`).

## Vanilla vs Fabric

This customization mod **only works on a Fabric profile**. Selecting the plain
`1.21.11` profile in Amethyst will not change anything on the title screen,
even though Amethyst still copies the mod jar into `<gameDir>/mods/`. The
distinction is important to internalize because it's the single most common
reason "I changed the config and nothing happened."

### What `vanilla` is

`1.21.11` (no prefix) is the Minecraft client as Mojang ships it:

- Single jar: `<gameDir>/versions/1.21.11/1.21.11.jar`
- `mainClass` in the version JSON is `net.minecraft.client.main.Main`
- The JVM is launched with that class and only Mojang's libraries are wired in
- `<gameDir>/mods/` is **not read by anything**. Vanilla Minecraft has no
  concept of mods; the folder is meaningless to it. Dropping our
  `amethyst-title-screen.jar` there is a no-op.
- No mixin processor exists in this process. Nothing can intercept
  `TitleScreen.init()`. The buttons render exactly as Mojang wrote them.

### What `fabric-loader-X-1.21.11` is

A Fabric profile is a thin wrapper. Its version JSON `inheritsFrom: "1.21.11"`
and changes two things:

- `mainClass` becomes `net.fabricmc.loader.impl.launch.knot.KnotClient`
  (Fabric's entry point, not Minecraft's).
- `libraries[]` adds the Fabric loader, the SpongePowered Mixin processor,
  Fabric's ASM tree, intermediary mappings, access-widener, and
  `MixinExtras`. These are downloaded into `<gameDir>/libraries/` from
  `maven.fabricmc.net` (handled by `FabriclikeDownloadTask` + the PLAY-time
  self-heal in `MinecraftDownloader`).

When you PLAY this profile:

1. KnotClient starts in the JVM.
2. Knot scans `<gameDir>/mods/` for jars. `amethyst-title-screen.jar` is
   discovered. Its `fabric.mod.json` registers a client entrypoint and a
   `mixins.json`.
3. The Mixin processor reads `amethyst-title-screen.mixins.json` and finds
   `TitleScreenMixin`.
4. Knot proceeds to find vanilla Minecraft on the classpath, hands control to
   it, and invokes `Main.main(...)` through the Mixin-aware class loader.
5. When the Minecraft client constructs the `TitleScreen` and calls its
   `init()` method, the mixin runs at `@At("TAIL")` — *after* the vanilla
   buttons exist. `TitleScreenButtonApplier.apply(...)` reads the JSON
   config, hides/replaces/adds buttons, and the screen is what you see.

### Side-by-side

| Aspect | `1.21.11` (vanilla) | `fabric-loader-X-1.21.11` |
|---|---|---|
| JVM entry point | `net.minecraft.client.main.Main` | `net.fabricmc.loader.impl.launch.knot.KnotClient` |
| Reads `<gameDir>/mods/` | No | Yes |
| Our jar loaded | No | Yes |
| Title-screen mixin fires | No | Yes |
| `Singleplayer` button | Always rendered by vanilla | Hidden / overlaid / replaced per `title_screen.json` |
| Boot time | Slightly faster | A few seconds longer (Fabric remaps classes once on first launch) |
| Resource cost | Lowest | A bit more RAM (Mixin processor, Fabric Loader classes) |

### Verifying which one is running

Look at the launch banner in the Amethyst debug log:

```
Info: Selected Minecraft version: 1.21.11                  → vanilla, mod will NOT load
Info: Selected Minecraft version: fabric-loader-0.19.2-1.21.11   → Fabric, mod will load
```

And later in the Minecraft log:

```
[INFO] [FabricLoader/GameProvider]: Loading Minecraft 1.21.11 with Fabric Loader 0.19.2
[INFO] [FabricLoader/]: Loading 5 mods:
	- amethyst_title_screen 0.1.0
	- fabricloader 0.19.2
	...
[amethyst-title-screen] mixin fired; found 5 button(s): menu.singleplayer,...
```

If `[FabricLoader/...]` lines never appear, you're on vanilla — the customization can't take effect. If they appear but `[amethyst-title-screen]` does not, the jar isn't in `<gameDir>/mods/` or Fabric refused it (loader version mismatch in `fabric.mod.json`, etc.).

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

## Step-by-Step: Customize A Button

Every change starts in JSON. Java is only touched when you need a brand-new
*kind* of action, a brand-new screen, or a richer matcher than translation key
+ visible label.

### Two locations, one source of truth

The same shape of config exists in two places:

- `docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/resources/assets/amethyst_title_screen/title_screen.default.json`
  — bundled inside the mod jar. Used when no on-disk config is found in the
  game directory.
- `app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json`
  — bundled inside the Amethyst Android app. Copied to
  `<gameDir>/config/amethyst-title-screen.json` on every launch by
  `TitleScreenModInstaller.install(...)`.

The on-disk copy wins. Keep both files in sync so the docs/ jar reference
matches what the active app actually ships, and the in-jar default is a safe
fallback if the on-disk copy is ever deleted.

Build flow when you change either:

```
edit JSON
    └── if you changed the bundled default (inside the mod):
        cd docs/title-screen-mod-code/amethyst-title-screen-mod
        gradle build
        cp build/libs/amethyst-title-screen-0.1.0.jar \
           ../../../app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/amethyst-title-screen.jar
    └── if you only changed the Amethyst-side config:
        no rebuild needed; the Android app installer picks it up on next PLAY
```

For most customizations you only edit the Amethyst-side config and don't
rebuild the mod. Rebuild is only required when you change Java code or want a
new bundled default.

### Recipe 1: Rename a vanilla button (no behavior change)

Goal: `Singleplayer` button keeps doing what it does, but the label reads
`Solo` and is sized identically.

Edit `app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json`,
add inside `screens[0].buttons[]`:

```json
{
  "id": "singleplayer",
  "mode": "replace",
  "matchTranslationKey": "menu.singleplayer",
  "label": "Solo",
  "x": { "anchor": "center", "offset": -100 },
  "y": { "anchor": "top",    "offset": 104  },
  "width": 200,
  "height": 20,
  "action": { "type": "minecraft", "name": "singleplayer" }
}
```

What each field does, in order: identifier (only used in logs), what the mod
does to it (`replace` = remove vanilla + add a new one in its place), how to
locate the vanilla widget being replaced, the new visible text, where to put
it (anchor + offset relative to the screen), its size, and what to do on
click. `action.type = "minecraft"` + `action.name = "singleplayer"` routes the
click to the same screen vanilla would have opened — the world-selection
screen.

No rebuild. Next PLAY shows `Solo`.

### Recipe 2: Hide a button outright

Goal: remove `Realms` so users don't see it at all.

```json
{
  "id": "realms",
  "mode": "hide",
  "matchTranslationKey": "menu.online"
}
```

`hide` only needs `mode` + `matchTranslationKey`. Layout fields are ignored.
The mod looks up the vanilla button whose component is
`Component.translatable("menu.online")` (the Realms entry in Mojang's
`TitleScreen.createNormalMenuOptions`) and removes it from the screen's
`children`, `renderables`, and `narratables` lists. Nothing renders, nothing
intercepts clicks.

### Recipe 3: Hide a vanilla button and put a new one in its slot

Goal: hide `Singleplayer`, add a fresh button called `Mono` that opens the
same world-select screen but is conceptually "ours."

```json
{
  "id": "singleplayer",
  "mode": "hide",
  "matchTranslationKey": "menu.singleplayer"
},
{
  "id": "mono",
  "mode": "add",
  "label": "Mono",
  "x": { "anchor": "center", "offset": -102 },
  "y": { "anchor": "top",    "offset": 104  },
  "width": 98,
  "height": 20,
  "action": { "type": "minecraft", "name": "singleplayer" }
}
```

This is the shipped default. Two rules cooperate: the first deletes the
vanilla widget, the second adds a custom one occupying its position. The
custom button still routes to vanilla's singleplayer flow, so behavior is
unchanged from the user's perspective — only the label changes.

Why use this over the rename recipe? Two reasons:

- The `add`-mode button is independent of vanilla's existence; if Mojang
  someday ships a `TitleScreen` without `menu.singleplayer`, this layout
  still renders the `Mono` button.
- The two rules show the operations independently, which makes them easier
  to extend (add a second `add` entry next to it, etc.).

### Recipe 4: Add a brand-new button that does something not in vanilla

Goal: a `Website` button bottom-right that opens a URL.

```json
{
  "id": "website",
  "mode": "add",
  "label": "Website",
  "x": { "anchor": "bottom_right", "offset": -120 },
  "y": { "anchor": "bottom_right", "offset": -32  },
  "width": 100,
  "height": 20,
  "action": {
    "type": "open_url",
    "url": "https://example.com"
  }
}
```

`open_url` is the only built-in non-Minecraft action. It calls
`Util.getPlatform().openUri(...)`. On Android via Amethyst that fires the
system intent that picks a browser.

### Recipe 5: Add a button that does something the mod doesn't know about yet

Sometimes the action you want isn't in the table. Then you need Java. The
shape of the change is small and lives in two places:

**5a. Pick an action name.** Use kebab-case, e.g. `open_settings_screen`.

**5b. Add the rule in JSON:**

```json
{
  "id": "settings",
  "mode": "add",
  "label": "Settings",
  "x": { "anchor": "center", "offset": -102 },
  "y": { "anchor": "top",    "offset": 128  },
  "width": 98,
  "height": 20,
  "action": { "type": "minecraft", "name": "open_settings_screen" }
}
```

**5c. Teach the mod what `open_settings_screen` means.** Edit
`docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/TitleScreenButtonApplier.java`,
in `runMinecraftAction(...)`, add another `else if`:

```java
} else if ("open_settings_screen".equalsIgnoreCase(name)) {
    minecraft.setScreen(new OptionsScreen(screen, minecraft.options));
}
```

(`OptionsScreen` is already imported in the file. For other screens, add an
import alongside the existing screen imports.)

**5d. Rebuild the jar and copy it into the active asset path:**

```bash
cd docs/title-screen-mod-code/amethyst-title-screen-mod
gradle build
cp build/libs/amethyst-title-screen-0.1.0.jar \
   ../../../app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/amethyst-title-screen.jar
```

**5e. Rebuild Amethyst and reinstall.** Launch a Fabric profile and the
Settings button should open the options menu.

### Recipe 6: Change a button's behavior without changing its appearance

Goal: clicking `Multiplayer` opens your custom URL instead of the vanilla
multiplayer screen.

```json
{
  "id": "multiplayer-redirect",
  "mode": "replace",
  "matchTranslationKey": "menu.multiplayer",
  "label": "Multiplayer",
  "x": { "anchor": "center", "offset": -100 },
  "y": { "anchor": "top",    "offset": 124  },
  "width": 200,
  "height": 20,
  "action": {
    "type": "open_url",
    "url": "https://example.com/joinserver"
  }
}
```

`replace` strips the original vanilla button and adds a fresh one with the
same label (so users see no visual change), but the `action` runs different
code on click.

### Anchors and offsets, briefly

`anchor` picks a reference edge of the screen. `offset` is added to it.

```
top_left ────── top ────── top_right
   │                          │
   │                          │
  left          center        right
   │                          │
   │                          │
bottom_left ── bottom ── bottom_right
```

Buttons are positioned by their **top-left corner**. Standard vanilla button
size is 200×20. Vanilla's first menu row is at roughly `y.anchor=top,
y.offset=104`; the second row is +24; the third is +24 again.

### Confirming a change actually shipped

After PLAY:

- `<gameDir>/config/amethyst-title-screen.json` should match what you put in
  `app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json`. If it doesn't, `TitleScreenModInstaller.install(...)` didn't run (vanilla profile selected, or wrong MC version on the profile id).
- The Minecraft log should contain `[amethyst-title-screen]` lines listing
  the rules and what they matched. `mode=hide match=menu.X -> matched` is the
  signal that the matcher saw your vanilla target. `NO MATCH` for a `hide` or
  `replace` rule means either Mojang renamed the translation key in your MC
  version, or you mistyped it.

## Title Logo

Vanilla Minecraft renders the "Minecraft / Java Edition" logo via
`LogoRenderer.renderLogo(...)` invoked from `TitleScreen.render(...)`. The
mod can suppress or replace it. The same `title_screen.json` carries the
config under a new optional field `logo` on the title screen entry:

```json
{
  "id": "title",
  "logo": {
    "mode": "text",
    "text": "AMETHYST",
    "animated": true,
    "y": 36
  },
  "buttons": [...]
}
```

Field reference:

- `mode` — one of `"vanilla"` (default, no change), `"hide"` (logo gone, blank
  space above the buttons), `"text"` (custom string drawn in its place).
- `text` — string to draw when `mode` is `"text"`. Defaults to `"AMETHYST"`
  if omitted.
- `animated` — when `true`, the text alpha pulses sinusoidally (~2 Hz, never
  fully fades). When `false`, the text is static.
- `y` — vertical position from the top of the screen in pixels. Defaults to
  30, which is where vanilla's logo top is.
- `color` — optional ARGB integer (e.g. `4294901760` = `0xFFFF0000` for solid
  red). Defaults to opaque white. The alpha channel is multiplied by the
  fade-in alpha so the text fades in cleanly with the rest of the screen.

The text is drawn through `GuiGraphics.drawCenteredString(...)` with a 4×
scale matrix push, sized similarly to the vanilla logo. For full-image
replacement (custom texture instead of text) extend `LogoRule` with a
`texture` field and add a corresponding draw in the mixin — the redirect
point in `TitleScreenMixin.amethyst$replaceLogo(...)` is where any
alternative rendering plugs in.

How it's wired:

- `TitleScreenConfig.LogoRule` carries the parsed JSON, attached as
  `ScreenRule.logo`.
- `TitleScreenMixin` adds a `@Redirect` on the call to
  `LogoRenderer.renderLogo` inside `TitleScreen.render`. The redirect
  inspects the config and either calls through to the original (`vanilla`),
  does nothing (`hide`), or draws custom text (`text`).
- Because the redirect targets only the single invocation, fade-in / fade-
  out behavior of the rest of the title screen is preserved.

To restore vanilla logo behavior without rebuilding the mod, set
`logo.mode = "vanilla"` (or remove the `logo` block) in the
Amethyst-side `app_pojavlauncher/.../config/title_screen.json` — the new
JSON is copied into `<gameDir>/config/amethyst-title-screen.json` on each
launch and the mod re-reads it.

## Loading Overlay (Mojang Splash)

Before the title screen renders, Minecraft shows its own `LoadingOverlay`:
red background, "Mojang Studios" wordmark, progress bar. The Fabric mod
hides that overlay with a second mixin, `LoadingOverlayMixin`, which
`@Injects` at `TAIL` of `LoadingOverlay.render(...)` and paints an opaque
rectangle over everything vanilla just drew.

```java
@Mixin(LoadingOverlay.class)
public abstract class LoadingOverlayMixin {
    private static final int AMETHYST_LOADING_FILL_ARGB = 0xFF101418;

    @Inject(method = "render", at = @At("TAIL"))
    private void amethyst$overpaintLoadingScreen(GuiGraphics graphics, int mouseX, int mouseY,
                                                 float partialTick, CallbackInfo ci) {
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();
        graphics.fill(0, 0, w, h, AMETHYST_LOADING_FILL_ARGB);
    }
}
```

### Why TAIL instead of suppressing the draws

Two earlier attempts both broke the launch:

- A `@Redirect` on the texture `blit` calls turned the logo into a no-op,
  but vanilla had already done the corresponding pipeline bind and texture
  upload; the GL state was left half-set-up and MobileGlues hung on the
  next frame.
- The `@Redirect` handler also had a one-off argument-count mistake. The
  blit signature is
  `(RenderPipeline, Identifier, int, int, float, float, int, int, int, int, int, int, int)V`
  (11 primitives after the two object args, not 10). One missing `int`
  triggered `InvalidInjectionException`, which made the entire mixin apply
  fail and dragged the rest of the mod with it.

`@Inject(at = @At("TAIL"))` sidesteps both issues. Vanilla's render runs
unchanged — fade-in/out timing, progress polling, the `setOverlay(null)`
handoff that transitions to the title screen all keep working — and we
draw on top of its output. No state corruption, no fragile signature.

### Customization knobs

- **Fill color** — change `AMETHYST_LOADING_FILL_ARGB`. Any opaque ARGB int.
- **Show an image instead** — load a PNG from the mod jar's classpath as a
  `NativeImage`, register it once as a `DynamicTexture`, and
  `graphics.blit(...)` it full-screen inside the same TAIL injection. About
  30 extra lines. Not done yet — the current ship is a flat fill.
- **Disable entirely** — drop `"LoadingOverlayMixin"` from
  `amethyst-title-screen.mixins.json` (under the `client` array). Vanilla
  Mojang splash returns next launch.

### Mixins file

```
amethyst-title-screen.mixins.json
{
  "client": [
    "LoadingOverlayMixin",
    "ScreenAccessor",
    "TitleScreenMixin"
  ],
  ...
}
```

All three are registered together; the loader picks them up under one
`mixins[]` entry in `fabric.mod.json`.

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
