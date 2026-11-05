# Amethyst NEB 1.21.11 client

This is a source-vendored integration fork of Not Enough Bandwidth, pinned to upstream
commit `92edd82f24ec96ca1378c980538b8f6a94f820e3` (branch `1.21.11`). See `UPSTREAM.md`
and `LICENSE`. On `feature/network-compression`, it pairs with the consolidated Paper
compression plugin. See [`../NETWORK_COMPRESSION_SETUP.md`](../NETWORK_COMPRESSION_SETUP.md).

For Git checkout/update, Windows APK/server builds and the LDPlayer check, see
[`../NEB_WINDOWS_TESTING.md`](../NEB_WINDOWS_TESTING.md). All required NEB source and
build files are in these two repositories; the sibling upstream clone and transfer
archives are not build dependencies. Generated NEB/Fabric API JARs stay out of Git.

Run `build-neb.cmd` on Windows, or `./gradlew test bundleForLauncher` with Java 21.
The normal APK build also runs `bundleForLauncher` automatically. It bundles the remapped
NEB mod and Fabric API, and the APK dependency includes Android Zstd JNI 1.5.7-6 for
arm64-v8a, armeabi-v7a, x86 and x86_64. Existing Fabric API installations are reused.
Previous Solecraft cache jars and duplicate NEB jars are renamed with a disabled suffix
only after NEB installs successfully; device cache data is retained for rollback.

The Paper extension offers its stable cache namespace before index negotiation, allowing
early terrain packets to seed the cache. Only a successful native compression self-test
and matching version handshake activate NEB. The cache verifies SHA-256 truncated to the
64-bit NEB key over the complete encoded chunk/light body. Cached chunks re-enter the
ordinary vanilla handler, preserving lighting, updates and chunk-batch accounting.

Completed saves use small incremental hash updates once per second. The initial Bloom
filter fits Paper's regular C2S payload limit. Cache writes use a bounded queue and carry
a connection generation so a delayed save cannot reach another server's database.
LevelDB writes are synced; malformed entries are dropped and requested again.

Device files: `<gameDir>/neb_cache/<server-hash>/`; settings:
`<gameDir>/config/NotEnoughBandwidthConfig.json`. Defaults: 256 MiB cache target,
16,384-entry eviction threshold, Zstd level 3, window log 21, light stripping disabled,
and update checks disabled. LevelDB's file/compaction overhead makes the disk target a
soft limit. Entry/disk eviction is checked periodically rather than scanning on every write.
The old `chunk-cache/v2` files use a different format and are not imported automatically.

The Paper adapter enables transport compression and persistent caching. It retains normal
Paper/Moonrise chunk tracking; changing client `dcc*` or `lightStripEnabled` settings does
not enable those server features. Keep light stripping disabled with this backend.

Tests cover the real NEB Zstd context against a fixture copied from the Paper codec,
matching indexed headers, a real light-bearing Minecraft chunk codec fixture, persistence,
server-switch isolation and the actual Android installer using JVM Android API fixtures.
Android/LDPlayer behavior and real B/s still require a device run. The production mod
contains none of the test fixtures. Keep `src/testFixtures/.../NebCompression.java` identical
to the server source when changing compression.
