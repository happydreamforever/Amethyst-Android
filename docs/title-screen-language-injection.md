# Title Screen Language Injection

This document explains how to change Minecraft title-screen words such as
`Singleplayer` and `Multiplayer` from Amethyst for Minecraft 1.21.x profiles.

## What Can Be Changed

Language injection is the right tool for text-only changes:

- `Singleplayer` -> `Solo`
- `Multiplayer` -> `Servers`
- button labels, warning text, menu labels, and other translated strings

It is not enough for changing button size, position, click behavior, or custom
layout. Those need a client-side Minecraft mod or class transformer.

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

For simple label changes, use the resource-pack injection path.

## Packaged Source File

Keep the source translation JSON in Amethyst assets, for example:

```text
app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/en_us.json
```

Example content:

```json
{
  "menu.singleplayer": "Solo",
  "menu.multiplayer": "Servers"
}
```

For more languages, add sibling files:

```text
app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/es_es.json
app_pojavlauncher/src/main/assets/amethyst_title_overrides/lang/fr_fr.json
```

## Generated Resource Pack Layout

Before launch, Amethyst should generate this pack:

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

in `launchMinecraft(...)`, after `gamedir` is calculated and before
`JREUtils.launchJavaVM(...)`.

## Implementation Shape

Create a small helper such as:

```text
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleLanguageInjector.java
```

Suggested API:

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

Call it from `Tools.launchMinecraft(...)`:

```java
File gamedir = Tools.getGameDirPath(minecraftProfile);
TitleLanguageInjector.inject(activity, gamedir, versionId);
```

Place it after `gamedir` exists and before launch arguments are generated.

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
For 1.21.x, store the value in one place and update it when upgrading Minecraft.

Example:

```json
{
  "pack": {
    "pack_format": 46,
    "description": "Amethyst title screen language overrides"
  }
}
```

If Minecraft shows an incompatible-pack warning, update `pack_format` for the
target version.

## Recommended Toggle

Add a launcher preference so this can be enabled/disabled without deleting
files:

```text
preference_amethyst_title_language_override
```

When disabled, Amethyst should remove only its own `resourcePacks` entry. It
should not delete or reorder the user's packs.

## Testing

1. Build and install Amethyst.
2. Launch a Minecraft 1.21.x profile once.
3. Confirm `<gameDir>/resourcepacks/amethyst-title-language.zip` exists.
4. Confirm `options.txt` includes `file/amethyst-title-language.zip`.
5. Start Minecraft and check the title screen.
6. Change the JSON in Amethyst assets, rebuild, and verify the text changes
   after the next launch.

## When To Use A Mod Instead

Use a Minecraft mod instead of language injection if the requested behavior is:

- hide `Singleplayer`
- add a new button
- change button click behavior
- change button size or position
- show different labels dynamically per account/profile/server

Those changes belong to a title-screen customization mod, not a language JSON.
