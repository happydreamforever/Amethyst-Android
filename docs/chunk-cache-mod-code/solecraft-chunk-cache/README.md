# Solecraft persistent terrain cache (client)

Fabric client mod for Minecraft 1.21.11, Java 21, Fabric Loader 0.19.2 or newer.
The matching Paper fork implements `solecraft:chunk_cache_v2`. Vanilla servers work
normally; the mod only activates when the server offers a compatible cache context.
No Fabric API dependency or Fabric server is required.

Build, test and copy the remapped mod into the APK's assets:

```text
./gradlew test bundleForLauncher
```

On Windows: `scripts\build-and-bundle.cmd`. The normal launcher APK asset merge also
builds the companion automatically, so separate manual mod installation is unnecessary.
The launcher removes older `solecraft-chunk-cache-*.jar` copies only after successfully
installing its bundled mod.

The store writes compressed snapshots to `<gameDir>/chunk-cache/v2`. Default limits
are 256 MiB and 16,384 files, configurable in
`<gameDir>/config/solecraft-chunk-cache.properties`. Files are kept across logout and
process restart. A server-validated SHA-256 digest protects against stale or damaged
terrain. Only completed saves are acknowledged; missing data requests a full resend.

Version 1 files are left intact, but v2 requires one cold visit to seed the new format.
Clearing the v2 cache is safe. Players, mobs, NPC movement, inventories and combat are
still live server state. Cached terrain includes blocks, biomes, heightmaps, lighting
and block-entity data carried in the chunk snapshot. Individual updates do not rewrite
the saved snapshot; server hash comparison detects changes on the next full chunk send.

For an easy device check: join and let terrain load, wait five seconds, log out, close
and reopen the app, then join the same spot. In `latestlog.txt`, look for
`[solecraft-chunk-cache] v2 ready`, `announced=`, and increasing `replayed=`. Check edited
terrain once too: changed chunks must download and show current server state.

`CacheProtocol.java` must remain identical to the Paper repository's copy. JVM tests
cover storage and protocol behavior plus the actual APK installer using small Android
API fixtures; a live LDPlayer connection test remains necessary for device validation.
