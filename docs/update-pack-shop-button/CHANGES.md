# Changed file list — 7199e2c..HEAD

Authoritative path index, no narrative. Excludes paths under
`docs/update-pack-shop-button/` itself (those are mirrors of the
entries below).

---

## Added (22 files)

```
app_pojavlauncher/src/main/assets/amethyst_screens_mod/config/amethyst_screens.json
app_pojavlauncher/src/main/assets/amethyst_screens_mod/mods/1.21.11/amethyst-screens.jar
app_pojavlauncher/src/main/assets/icons/shop.png
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/amethystscreens/AmethystScreensInstaller.java
app_pojavlauncher/src/main/java/org/lwjgl/glfw/AmethystCommandQueue.java
docs/screens-mod-customization.md
docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/assets/amethyst_screens_mod/config/amethyst_screens.json
docs/title-screen-mod-code/amethyst-title-screen-mod/gradle/wrapper/gradle-wrapper.jar
docs/title-screen-mod-code/amethyst-title-screen-mod/gradle/wrapper/gradle-wrapper.properties
docs/title-screen-mod-code/amethyst-title-screen-mod/gradlew
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/ActionHandler.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/AmethystScreensClient.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/CommandBridge.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/ScreenButtonApplier.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/ScreenIdResolver.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/ScreensConfig.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/TextTransformer.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/AbstractWidgetMixin.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/GuiGraphicsTextMixin.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/MinecraftMixin.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/ScreenMixin.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/resources/assets/amethyst_screens/screens.default.json
```

## Modified (8 files)

```
app_pojavlauncher/src/main/assets/default.json
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.java
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/customcontrols/ControlData.java
app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/customcontrols/buttons/ControlButton.java
docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/Tools.launchMinecraft.snippet.java
docs/title-screen-mod-code/amethyst-title-screen-mod/gradle.properties
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/resources/fabric.mod.json
docs/title-screen-mod-customization.md
```

## Renamed (6 files — old path → new path)

```
docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/.gitkeep
  → docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/assets/amethyst_screens_mod/mods/1.21.11/.gitkeep

docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleScreenModInstaller.java
  → docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/amethystscreens/AmethystScreensInstaller.java

app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/titlecustomizer/TitleScreenModInstaller.java
  → app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/amethystscreens/AmethystScreensInstaller.java

docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/mixin/LoadingOverlayMixin.java
  → docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/LoadingOverlayMixin.java

docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/mixin/ScreenAccessor.java
  → docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/ScreenAccessor.java

docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/mixin/TitleScreenMixin.java
  → docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/screens/mixin/TitleScreenMixin.java

docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/resources/amethyst-title-screen.mixins.json
  → docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/resources/amethyst-screens.mixins.json
```

(Renamed-file *contents* are in the pack at the new path. Delete the
old paths from your target project manually.)

## Deleted (7 files)

Remove these from the target project after applying the pack:

```
app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json
app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/amethyst-title-screen.jar
docs/title-screen-mod-code/amethyst-android-integration/app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/config/title_screen.json
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/AmethystTitleScreenClient.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/TitleScreenButtonApplier.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/net/amethystmc/titlescreen/TitleScreenConfig.java
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/resources/assets/amethyst_title_screen/title_screen.default.json
```

Plus the old-path renamed files (also listed above).

After deletion the empty parent directories `amethyst_title_screen_mod/`,
`net/amethystmc/titlescreen/`, `assets/amethyst_title_screen/`, and
`net/kdt/pojavlaunch/titlecustomizer/` can be removed.

---

## Tallies

| Status   | Count |
|----------|------:|
| Added    | 22    |
| Modified | 8     |
| Renamed  | 6     |
| Deleted  | 7     |
| **Net new files on disk** | **+15** |
