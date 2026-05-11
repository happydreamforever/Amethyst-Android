# Landing Image (Game-Launch Background)

This document covers the static image shown immediately after the user clicks
**PLAY** on the home screen, while the Minecraft JVM is still booting and the
GL surface has not started drawing yet.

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

## Commits

- `fa6e63c` — bundled the resized JPEG and wired up `MainActivity.java`.
