# Minecraft Language Injection

This document explains how to change Minecraft language strings from Amethyst
for Minecraft 1.21.x profiles.

The reference implementation copied under `docs/language-injection-code/`
injects a generated resource pack before Minecraft starts. That means it can
override any client-side Minecraft translation key that is normally supplied by
`assets/minecraft/lang/*.json`, not only title screen buttons.

## What Can Be Changed

Language injection is the right tool for text-only changes:

- `Singleplayer` -> `Solo`
- `Multiplayer` -> `Servers`
- button labels
- menu labels
- Minecraft toast/system messages
- command feedback strings
- disconnect/status strings
- any other Minecraft text that uses a translation key

It is not enough for changing button size, position, click behavior, or custom
layout. Those need a client-side Minecraft mod or class transformer. The
recommended docs-only reference for that workflow is:

```text
docs/title-screen-mod-customization.md
```

## When To Use A Mod Instead

Use a Minecraft mod instead of language injection if the requested behavior is:

- hide `Singleplayer`
- add a new button
- change button click behavior
- change button size or position
- show different labels dynamically per account/profile/server

Those changes belong to a title-screen customization mod, not a language JSON.

This does not change Amethyst Android UI strings or Android notifications. For
those, update Android resources under:

```text
app_pojavlauncher/src/main/res/values/strings.xml
app_pojavlauncher/src/main/res/values-*/strings.xml
```

It also cannot rewrite arbitrary literal text that a server, mod, or command
sends without using a Minecraft translation key.

## Important Constraint

Minecraft does not read language overrides directly from Android resources.
The vanilla client reads translations from:

- the vanilla Minecraft client resources
- enabled resource packs
- mods loaded by the Minecraft client

So there are two possible Amethyst-owned implementations:

1. **Amethyst-managed resource pack injection**
   - Amethyst bundles a JSON file in the APK.
   - Before launching Minecraft, Amethyst generates or updates a small resource
     pack for the current profile.
   - Amethyst enables that pack in `options.txt`.
   - The user does not manually edit the game directory, but Amethyst still
     writes a generated resource pack/options entry because vanilla Minecraft
     requires it.

2. **No game-directory write at all**
   - Use a Minecraft mod, Java agent, or class transformer to override language
     loading at runtime.
   - This is more complex and version-sensitive.
   - Use this only if writing a generated resource pack to the profile directory
     is not acceptable.

For text changes, use the resource-pack injection path.

## Reference Implementation

The implementation is not currently active in the app source. It is preserved
as reference code under:

```text
docs/language-injection-code/
```

Edit Minecraft language overrides here:

```text
docs/language-injection-code/app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/en_us.json
```

The injector code is here:

```text
docs/language-injection-code/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleLanguageInjector.java
docs/language-injection-code/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/MinecraftResourcePackUtils.java
```

The launch hook is here:

```text
docs/language-injection-code/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java
```

`Tools.launchMinecraft(...)` calls:

```java
TitleLanguageInjector.inject(activity, gamedir, versionId);
```

before the Java VM starts. This gives Amethyst a chance to generate and enable
the resource pack for the selected profile.

To activate this workflow, copy the files from `docs/language-injection-code/`
back into the repository root so the paths become:

```text
app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/en_us.json
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleLanguageInjector.java
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/MinecraftResourcePackUtils.java
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java
```

## Packaged Source File

Keep the source translation JSON in Amethyst assets:

```text
app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/en_us.json
```

In the reference copy, that file is located at:

```text
docs/language-injection-code/app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/en_us.json
```

Example content:

```json
{
  "menu.singleplayer": "Solo",
  "menu.multiplayer": "Servers",
  "menu.online": "Realms",
  "menu.options": "Settings",
  "menu.quit": "Exit"
}
```

To change more English strings, add more keys to this same file.

For the vanilla title screen with these buttons:

```text
Singleplayer
Multiplayer
Minecraft Realms
Options...
Quit Game
```

use these keys:

```json
{
  "menu.singleplayer": "Solo",
  "menu.multiplayer": "Servers",
  "menu.online": "Realms",
  "menu.options": "Settings",
  "menu.quit": "Exit"
}
```

Minecraft language keys must match the keys used by the target Minecraft
version. Common key groups include:

```text
menu.*
multiplayer.*
selectWorld.*
options.*
commands.*
disconnect.*
chat.*
gui.*
resourcePack.*
```

For more languages, add sibling files:

```text
app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/es_es.json
app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/fr_fr.json
```

The reference Java implementation writes only `en_us.json` into the generated
pack. If you add more language files, also update `TitleLanguageInjector` so it
writes each asset into the resource pack under:

```text
assets/minecraft/lang/<language_code>.json
```

For example:

```text
assets/minecraft/lang/es_es.json
assets/minecraft/lang/fr_fr.json
```

## What To Update For Each Change

For normal text changes, update only:

```text
app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/en_us.json
```

or, while keeping this as documentation-only reference code:

```text
docs/language-injection-code/app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/en_us.json
```

For additional language files, update:

```text
app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/<language_code>.json
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleLanguageInjector.java
```

or the matching paths under:

```text
docs/language-injection-code/
```

For a different asset folder or generated pack name, update these constants in
`TitleLanguageInjector.java`:

```java
SOURCE_LANG_ASSET
PACK_FILE_NAME
PACK_OPTION_VALUE
```

For a different launch timing or a preference toggle, update the call site in:

```text
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java
```

## Generated Resource Pack Layout

Before launch, Amethyst generates this pack:

```text
<gameDir>/resourcepacks/amethyst-title-language.zip
  pack.mcmeta
  assets/minecraft/lang/en_us.json
```

`<gameDir>` comes from:

```java
File gamedir = Tools.getGameDirPath(minecraftProfile);
```

The best hook is inside:

```text
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java
```

in `launchMinecraft(...)`, after `gamedir` is calculated and after any launcher
code that may save `options.txt`, but before `JREUtils.launchJavaVM(...)`.

## Implementation Shape

The helper lives at:

```text
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleLanguageInjector.java
```

In the reference copy:

```text
docs/language-injection-code/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleLanguageInjector.java
```

Current API:

```java
public final class TitleLanguageInjector {
    public static void inject(Context context, File gameDir, String versionId) throws IOException {
        // 1. Read assets/amethyst_title_overrides/lang/en_us.json.
        // 2. Create <gameDir>/resourcepacks/amethyst-title-language.zip.
        // 3. Write pack.mcmeta.
        // 4. Write assets/minecraft/lang/en_us.json into the zip.
        // 5. Ensure options.txt enables file/amethyst-title-language.zip.
    }
}
```

It is called from `Tools.launchMinecraft(...)`:

```java
File gamedir = Tools.getGameDirPath(minecraftProfile);
TitleLanguageInjector.inject(activity, gamedir, versionId);
```

Keep this after `gamedir` exists and before launch arguments are generated.
It must also stay after any code path that calls `MCOptionUtils.save()`, because
that save rewrites `options.txt` from Amethyst's loaded option map and can wipe
the generated pack entry if it runs after injection.

## Enabling The Pack

Minecraft only applies the JSON if the resource pack is enabled.
Amethyst should update:

```text
<gameDir>/options.txt
```

Look for the `resourcePacks:` line and append:

```text
file/amethyst-title-language.zip
```

Rules for the updater:

- Preserve existing user-selected packs.
- Do not duplicate `file/amethyst-title-language.zip`.
- Keep the Amethyst pack last so it wins over vanilla and older packs.
- If the line does not exist, create it.
- If Minecraft changes the syntax in a later version, update only this helper.

## `pack.mcmeta`

Do not hardcode the pack format forever. It changes between Minecraft releases.
The current implementation reads `pack_format` from the target client jar's
`pack.mcmeta` and falls back to `46` if it cannot be resolved.

Example:

```json
{
  "pack": {
    "pack_format": 46,
    "description": "Amethyst title screen language overrides"
  }
}
```

If Minecraft shows an incompatible-pack warning, check
`MinecraftResourcePackUtils.resolvePackFormat(...)`.

## Recommended Toggle

Add a launcher preference so this can be enabled/disabled without deleting
files:

```text
preference_amethyst_title_language_override
```

When disabled, Amethyst should remove only its own `resourcePacks` entry. It
should not delete or reorder the user's packs.

## Testing

1. Copy the reference implementation into the active app source.
2. Build and install Amethyst.
3. Launch a Minecraft 1.21.x profile once.
4. Confirm `<gameDir>/resourcepacks/amethyst-title-language.zip` exists.
5. Confirm `options.txt` includes `file/amethyst-title-language.zip`.
6. Start Minecraft and check the title screen.
7. Check any other changed UI/system/command strings.
8. Change the JSON in Amethyst assets, rebuild, and verify the text changes
   after the next launch.

## When To Use A Mod Instead

Use a Minecraft mod instead of language injection if the requested behavior is:

- hide `Singleplayer`
- add a new button
- change button click behavior
- change button size or position
- show different labels dynamically per account/profile/server

Those changes belong to a title-screen customization mod, not a language JSON.
