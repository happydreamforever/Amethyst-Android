# Landing Image (Game-Launch Background)

There are **two distinct "loading screens"** between PLAY and the title screen.
They're rendered by different things and customized separately:

1. **Android window background** (this document). Drawn by Amethyst itself on
   the Android side while the Minecraft JVM is booting and the GL surface is
   empty. Was solid black; now an Android drawable JPEG (`landing.jpg`).
2. **In-game loading overlay** (Mojang wordmark + red background + progress
   bar). Drawn by Minecraft inside the JVM, via `LoadingOverlay`. Hidden by
   the `LoadingOverlayMixin` in our Fabric mod — see
   `## Hiding The In-Game Loading Overlay` near the end of this document.

This document covers the static image shown immediately after the user clicks
**PLAY** on the home screen, while the Minecraft JVM is still booting and the
GL surface has not started drawing yet (item 1 above).

## What was there before

`MainActivity.onCreate(...)` painted the window background a solid black with
a `ColorDrawable(Color.BLACK)`. For the few seconds between the launcher
transitioning to `MainActivity` and Minecraft drawing its first frame on the
GL surface, the user saw nothing but black.

```java
// before
if (PREF_USE_ALTERNATE_SURFACE) getWindow().setBackgroundDrawable(null);
else getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK));
```

## What it does now

The window background is a JPEG image stored as an Android drawable resource.
A `null`-safe fallback to the original black keeps the launch robust in case
the resource ever fails to resolve.

```java
// after — MainActivity.java around line 160
if (PREF_USE_ALTERNATE_SURFACE) getWindow().setBackgroundDrawable(null);
else {
    android.graphics.drawable.Drawable landing =
            ResourcesCompat.getDrawable(getResources(), R.drawable.landing, null);
    getWindow().setBackgroundDrawable(
            landing != null ? landing : new ColorDrawable(Color.BLACK));
}
```

## Where the file lives

```
app_pojavlauncher/src/main/res/drawable-nodpi/landing.jpg
```

- **`drawable-nodpi/`** rather than `drawable/` is intentional. Android does
  not density-scale assets under `nodpi`; the image is loaded at its native
  pixel size and Android draws it scaled to the surface. This avoids huge
  memory blowups on high-density screens.
- The shipped file is **1920×1280**, JPEG quality 85, ~526 KB. That's plenty
  of resolution for any phone or tablet display and is a reasonable size for
  a brief loading-screen asset. The source file was 4272×2848 (≈2.3 MB);
  loading it at native size would have allocated ~37 MB of bitmap memory
  every launch, risking OOM on lower-RAM devices.
- The resource id is `R.drawable.landing` (Android derives the id from the
  filename, lowercase, sans extension).

## When it shows

```
home screen PLAY click
    │
    ▼
download / library setup (LauncherActivity progress UI)
    │
    ▼
LauncherActivity process is killed; MainActivity starts in :game process
    │
    ▼  ◀──── window background = R.drawable.landing
    │       The view tree is empty, GL surface not yet created.
    ▼
MainActivity.onCreate() finishes, GL surface inflated
    │
    ▼  ◀──── still background; GL surface is transparent until Minecraft draws
    ▼
Tools.launchMinecraft(...) execs the JVM
    │
    ▼
Minecraft JVM starts; Mojang splash → Datafixer → resource reload
    │
    ▼  ◀──── still background; Minecraft is drawing offscreen
    ▼
Minecraft draws its first frame onto the GL surface
    │
    ▼  ◀──── background is now occluded by the GL surface and not seen again
    ▼
TitleScreen renders
```

The visible window is roughly the duration of step 2 through step 5 — a few
seconds to a few tens of seconds depending on device speed.

## Branch: `PREF_USE_ALTERNATE_SURFACE`

This preference controls whether the in-game view uses `SurfaceView` (the
default) or `TextureView` (the alternate). Setting any non-null window
background while using `TextureView` causes a broken white render — an
existing comment in `MainActivity.java` already documents this. The
TextureView branch deliberately sets background to `null`. The landing image
therefore only appears in the default `SurfaceView` mode.

If you want the landing image to also show in TextureView mode, the cleanest
fix is a separate `ImageView` placed in the activity layout, not the window
background. That has not been done here because the default mode is
`SurfaceView` for the vast majority of users.

## Replacing the image

Drop a new JPEG (or PNG) at the same path:

```
app_pojavlauncher/src/main/res/drawable-nodpi/landing.jpg
```

Filename must stay `landing.<ext>` because the code references
`R.drawable.landing`. If you want a different identifier, also update
`MainActivity.java` to use the new resource id.

Recommended size: **≤ 2000 px on the long side**, JPEG at quality 80–85, or
PNG if you need transparency. Keep file size under ~1 MB if possible — this
image is loaded on every game launch.

If you want to shrink an oversized source image before committing, the
helper used during the original import was Python + Pillow:

```python
from PIL import Image
img = Image.open('source.jpg')
img.thumbnail((1920, 1920), Image.LANCZOS)
img.save('app_pojavlauncher/src/main/res/drawable-nodpi/landing.jpg',
         'JPEG', quality=85, optimize=True)
```

## Removing the landing image entirely

Revert `MainActivity.java` to:

```java
if (PREF_USE_ALTERNATE_SURFACE) getWindow().setBackgroundDrawable(null);
else getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK));
```

And delete `app_pojavlauncher/src/main/res/drawable-nodpi/landing.jpg`. The
launcher returns to the original solid-black behavior.

## Known interactions

- **Logger overlay (log scroller):** the in-app log scroller widget
  (`view_logger.xml`) is layered on top of the GL surface. If its parent
  container has no opaque background, the landing image bleeds through and
  the scroller is hard to read. This is fixed in
  `app_pojavlauncher/src/main/res/layout/view_logger.xml` by setting the
  root `ConstraintLayout`'s background to opaque. Without that fix, opening
  the in-app log view while still on the landing image renders mostly
  invisible text.

## Hiding The In-Game Loading Overlay

Once the JVM is up, the first thing Minecraft actually renders is its own
`LoadingOverlay`: red background, "Mojang Studios" wordmark in the center, a
progress bar around the edge as the initial resource reload runs. The
overlay then fades out into the title screen.

This is separate from the Android window background documented above —
Amethyst's window background only covers the gap between PLAY and the GL
surface coming alive; the moment Minecraft draws, the GL surface occludes
the window background and the in-game overlay takes over.

### The mixin

The Fabric mod ships `LoadingOverlayMixin` which `@Injects` at `TAIL` of
`LoadingOverlay.render(...)` and paints an opaque rectangle over the whole
screen. Net effect: Mojang wordmark gone, red background gone, progress bar
hidden — replaced by a flat dark fill until the title screen appears.

```
docs/title-screen-mod-code/amethyst-title-screen-mod/src/main/java/
└── net/amethystmc/titlescreen/mixin/LoadingOverlayMixin.java
```

Registered in `amethyst-title-screen.mixins.json` alongside `TitleScreenMixin`.

### Why TAIL, not @Redirect

Earlier attempts to `@Redirect` the texture `blit` calls broke the launch.
Two reasons:

- Vanilla's render does state mutation (texture upload, pipeline bind, etc.)
  before each blit. Skipping the blit leaves the GL state half-set-up and
  downstream frames can hang on certain GL implementations — MobileGlues on
  Android in particular.
- A `@Redirect` handler's argument list must match the original method's
  signature exactly (including primitive-type counts). One miscounted `int`
  parameter caused `InvalidInjectionException: @Redirect handler ... has an
  invalid signature` and the whole mixin apply failed, taking the mod jar
  with it.

`@Inject(at = @At("TAIL"))` is the safe pattern: vanilla render runs in full
(fade timing, progress polling, `setOverlay(null)` handoff all keep working)
and we draw on top of its output. No state corruption, no signature
hazards.

### Changing the fill color

The fill color is a single constant inside the mixin file:

```java
private static final int AMETHYST_LOADING_FILL_ARGB = 0xFF101418;
```

Edit it (any ARGB int), rebuild the mod jar, copy to the active asset path:

```bash
cd docs/title-screen-mod-code/amethyst-title-screen-mod
gradle build
cp build/libs/amethyst-title-screen-0.1.0.jar \
   ../../../app_pojavlauncher/src/main/assets/amethyst_title_screen_mod/mods/1.21.11/amethyst-title-screen.jar
```

### Replacing the fill with an image (future work)

The current mixin only paints a flat color. To show an actual image where
the Mojang wordmark used to be, the cleanest path is to load a PNG from the
mod jar's classpath as a `NativeImage`, register it once as a
`DynamicTexture`, and `graphics.blit(...)` it full-screen from inside the
same TAIL injection. That bypasses the resource-pack preload race that
defeated an earlier `mojangstudios.png` override attempt — the texture is
loaded by classpath, not by the resource manager, so timing doesn't matter.

About 30 extra lines on top of the current mixin, none of which are
particularly hazardous. Not done yet; the flat fill ships today.

### Disabling the overlay-hider

If you ever want the vanilla Mojang screen back:

- Remove `"LoadingOverlayMixin"` from the `client` array in
  `amethyst-title-screen.mixins.json`, **or**
- Delete `LoadingOverlayMixin.java`.

Either way rebuild the mod jar and copy it into the active asset path.

## Commits

- `fa6e63c` — bundled the resized JPEG and wired up `MainActivity.java`.
- `1fa5d1d` — this doc.
- `2614d36` — `LoadingOverlayMixin` (TAIL overpaint of the in-game splash).
