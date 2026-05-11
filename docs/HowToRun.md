# Running Amethyst on LDPlayer

Quick runbook for launching the Amethyst Android build inside the LDPlayer
emulator and confirming that the bundled Fabric 1.21.11 profile reaches the
Minecraft title screen.

## Prerequisites

- A built Amethyst APK (or the working `Amethyst-Android` project folder for
  manual sideload). For a fresh build:
  ```bash
  ./gradlew :app_pojavlauncher:assembleRelease
  ```
  Output lands under `app_pojavlauncher/build/outputs/apk/release/`.
- LDPlayer 9 (or later) installed on Windows with at least 4 GB allocated to
  the emulator instance.
- Network connectivity inside LDPlayer (the launcher fetches version files
  and dependencies on first run).

## Steps

1. **Copy the Amethyst folder (or APK) into LDPlayer.**
   Drag the built APK onto the LDPlayer window, or use the emulator's
   "Shared Folder" feature to expose the project / build output. When
   sideloading the APK, LDPlayer installs it automatically.

2. **Run the Amethyst app.** Open the launcher icon from the LDPlayer home
   screen. The first launch runs initial setup (extracts runtime libraries,
   prepares the game directory); allow it to finish before pressing PLAY.

3. **Select the `fabric-loader-…-1.21.11` profile.** Use the version selector
   next to the **PLAY** button. The bundled default profile is now Fabric
   1.21.11, so this entry should be present without any extra setup. If you
   only see vanilla `1.21.11`, switch to the Fabric entry — Amethyst's
   bundled title-screen mod only activates on a Fabric profile.

4. **Tap PLAY.** Amethyst hands off to the Minecraft JVM. You will see the
   Android-side landing image (see `landing-image-customization.md`) for a
   few seconds while the JVM boots.

5. **Wait through the black screen for the title screen.** Amethyst's Fabric
   mod intentionally hides the Mojang loading overlay (red background +
   wordmark + progress bar) via the `LoadingOverlayMixin`, so the screen
   stays black until Minecraft finishes its initial resource reload and the
   title screen renders. This is expected, **not** a freeze.

   Typical wait on LDPlayer with 4 GB RAM: 15–40 s on first run, 5–15 s on
   subsequent runs (resource pack and asset cache warm).

## What "ready" looks like

The title screen renders with the customized buttons defined in the bundled
title-screen mod config. If you have not changed any title-screen JSON,
expect the vanilla Mojang title screen layout with any Amethyst-side
overrides applied.

## Troubleshooting

- **Stays black for more than ~60 s on first run.** The JVM may be stalled
  on asset download. Check that LDPlayer has network access; pull
  `logcat | grep -i "openclaw\|pojav\|minecraft"` from `adb` to see
  what step is in progress.
- **Crash back to launcher home before the title screen.** Almost always
  means a missing or mismatched `1.21.11.jar` / `1.21.11.json` under
  `<gameDir>/versions/1.21.11/`. Re-select the profile to trigger a
  re-download, or drop the files in manually (Mojang Piston manifest URL is
  available in the docs/Internet history).
- **Vanilla title screen renders without Amethyst customizations.** You
  almost certainly launched the plain `1.21.11` profile instead of the
  Fabric one. Re-select `fabric-loader-…-1.21.11` and re-launch — see the
  `Vanilla vs Fabric` section in `title-screen-mod-customization.md` for
  why customizations require Fabric.

## Related docs

- [`title-screen-mod-customization.md`](title-screen-mod-customization.md) —
  what runs on the title screen and how to customize its buttons.
- [`landing-image-customization.md`](landing-image-customization.md) — the
  Android-side image shown between PLAY and the in-game loading overlay.
- [`title-screen-button-customization.md`](title-screen-button-customization.md),
  [`title-screen-language-injection.md`](title-screen-language-injection.md)
  — reference-only alternative approaches (not active in the current build,
  but useful for narrower customization needs).
