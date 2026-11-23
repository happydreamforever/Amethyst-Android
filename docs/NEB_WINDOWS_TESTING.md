# Build and test the NEB integration on Windows

For the consolidated client/server plugin on `feature/network-bandwidth-optimization`, use
[the usage guide](NETWORK_COMPRESSION_GUIDE.md) and [the debug guide](NETWORK_COMPRESSION_DEBUG.md).
The instructions below describe the older patched-server deployment.

Use `feature/neb-integration` from both repositories:

- https://github.com/happydreamforever/Amethyst-Android
- https://github.com/happydreamforever/Paper-Server

The matching client and Paper adapter implement the pinned NEB 1.21.11 transport.
The client source is in this repository at `docs/neb-mod/`, with its upstream GPL license
and provenance. Its installer and Android native-library dependency are part of the APK
build. The server adapter, configuration, logging and feature patches are in Paper-Server.
Git contains the source and build instructions; no transfer ZIP or sibling NEB checkout
is required. Gradle generates the NEB/Fabric API asset JARs during the APK build.

All command blocks below use **Windows Command Prompt (`cmd.exe`)**. Adjust `C:\mojang`
to your checkout location. Stop at any error instead of continuing with older artifacts.

## Prerequisites

- Git and JDK 21 (`java -version` should report 21).
- For the APK, the project's Android build prerequisites: SDK platform 35, build tools
  34.0.0 and NDK 27.3.13750724, plus the existing runtime/native assets described in the
  repository README. Set `ANDROID_HOME` or `sdk.dir` in local.properties for your SDK.
- LDPlayer with the existing Fabric **1.21.11** profile. Use the matching new APK; pushing
  only the mod into an older APK can omit its required Android Zstd native library.
- An existing server `run` directory retains the world, plugins and configuration.
  A fresh server needs the normal Minecraft `eula.txt` setup before it can start.

If Paper patch generation asks for a Git author identity, configure your own name/email
in that checkout. Keep machine paths, credentials and generated output out of commits.

## First checkout

```bat
if not exist C:\mojang mkdir C:\mojang
cd /d C:\mojang
git clone --branch feature/neb-integration --recurse-submodules https://github.com/happydreamforever/Amethyst-Android.git
git clone --branch feature/neb-integration https://github.com/happydreamforever/Paper-Server.git
```

## Update existing checkouts

Commit or stash existing local work before switching/pulling. In particular, preserve
any local ByteCounter edits. If an earlier transfer patch is still uncommitted, preserve
that working tree and use a fresh clone for this test to avoid duplicate changes.

```bat
cd /d C:\mojang\Amethyst-Android
git fetch origin
git switch feature/neb-integration
git pull --ff-only origin feature/neb-integration
git submodule update --init --recursive

cd /d C:\mojang\Paper-Server
git fetch origin
git switch feature/neb-integration
git pull --ff-only origin feature/neb-integration
```

On a first switch, Git can create the local branch from `origin/feature/neb-integration`.
Use `git log -1 --oneline` and `git status --short --branch` to verify the checkout.

## Build and run the server

```bat
cd /d C:\mojang\Paper-Server
ops\neb\build-server.cmd
```

The script regenerates Paper's patches, then runs the NEB, persistent-cache and action-log
tests and builds `paper-server\build\libs\paper-bundler-1.21.11-R0.1-SNAPSHOT-mojmap.jar`.
Patching and compilation run as separate Gradle invocations to respect Paperweight's
task ordering. After a successful build, stop any existing server and run:

```bat
cd /d C:\mojang\Paper-Server
if not exist run mkdir run
cd run
java -Xms1G -Xmx4G -jar "..\paper-server\build\libs\paper-bundler-1.21.11-R0.1-SNAPSHOT-mojmap.jar" nogui
```

Keep this window open. The working directory is `run`, where the server reads its world,
plugins, properties and Paper configuration. The existing launcher may also be used if
it points at this newly built bundler and retains the required JVM settings.

## Build and open the client

In another Command Prompt:

The custom title-screen Connect button currently targets `100.99.99.21:25565`. If your
test server has a different address, update the `direct_connect` action's `address` in
`app_pojavlauncher/src/main/assets/amethyst_screens_mod/config/amethyst_screens.json`
before building. The launcher copies that bundled configuration on game launch, so a
device-only edit to `config/amethyst-screens.json` is overwritten on the next launch.

```bat
cd /d C:\mojang\Amethyst-Android
gradlew.bat :app_pojavlauncher:assembleDebug
```

The build automatically compiles the matching NEB fork, bundles Fabric API and packages
the Android Zstd natives. The debug application ID is `org.angelauramc.amethyst.debug`.
After a successful build:

```bat
explorer C:\mojang\Amethyst-Android\app_pojavlauncher\build\outputs\apk\debug
```

Drag the generated APK into LDPlayer to install it, then open Amethyst. If using ADB
instead, enable LDPlayer's ADB connection and make `adb` available in this terminal:

```bat
adb devices
```

Replace `YOUR_SERIAL` with LDPlayer's device serial from that output, then run from the
client repository (the `for %A` syntax is for the interactive Command Prompt):

```bat
for %A in ("app_pojavlauncher\build\outputs\apk\debug\*.apk") do adb -s YOUR_SERIAL install -r "%~fA"
adb -s YOUR_SERIAL shell am start -n org.angelauramc.amethyst.debug/net.kdt.pojavlaunch.TestStorageActivity
```

Launch the Fabric 1.21.11 profile and connect to the server computer's reachable LAN or
Tailscale IP on port 25565. Loopback inside the emulator refers to the emulator itself.

## One simple cache check

1. Join and wait for terrain to load. A fresh emulator has an empty cache.
2. Log out, close the app, reopen it and rejoin the same location on the same server/world.
3. Stand still for 60 seconds. Keep the app data and the same LDPlayer instance.

The server should log `[neb-paper] ... enabled NEB 1.21.11 batching, Zstd and persistent
chunk cache`, followed by cache reference/full/miss counters. The client JVM log should
show `Chunk cache opened`. References should be used on the repeated visit. Change one
block and rejoin to confirm changed terrain refreshes correctly.

Server `run\logs\latest.log` includes `[player-action]` and `[player-network]` JSON
records. Their settings are under `logging.player-actions` in `run\config\paper-global.yml`.
See the server's `ops/player-action-logging/README.md` for categories and sampling.

The cache is in `<gameDir>/neb_cache/<server-hash>/`. Existing Solecraft cache/duplicate
NEB JARs are preserved with disabled suffixes after installation. The older `chunk-cache/v2`
data is not imported automatically. Do not run two active terrain-cache mods together.

## Scope and validation

This integration enables persistent chunk/light snapshots, bounded cache recovery,
packet indexing/batching and stateful Zstd. Paper keeps its normal Moonrise tracking;
light stripping, delayed chunk unloading and dictionary training are not enabled.

The automated JVM checks cover 17 client NEB/installer tests, 22 legacy client cache tests,
23 Paper NEB tests, 13 server action-log tests and 10 legacy server cache tests. The server
bundler and client mod were built on Linux. A full APK needs the Android SDK/native build
environment; JVM tests do not establish real LDPlayer behavior or a bandwidth result.

Keep ByteCounter output along with the server log when comparing bandwidth. NEB summary
B/s cover aggregate bodies and exclude ordinary frames, reference wrappers and TCP/IP.
The goal below 1 KB/s still requires device/connection measurements after deployment.
