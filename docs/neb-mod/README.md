# Amethyst NEB 1.21.11 client

This is a source-vendored integration fork of Not Enough Bandwidth, pinned to upstream
commit `92edd82f24ec96ca1378c980538b8f6a94f820e3` (branch `1.21.11`). See `UPSTREAM.md`
and `LICENSE`. On `feature/network-bandwidth-optimization`, it pairs with the consolidated Paper
compression plugin. Usage: [`../NETWORK_COMPRESSION_GUIDE.md`](../NETWORK_COMPRESSION_GUIDE.md);
debugging: [`../NETWORK_COMPRESSION_DEBUG.md`](../NETWORK_COMPRESSION_DEBUG.md).

For Git checkout/update, Windows APK/server builds and the LDPlayer check, see
[`../NEB_WINDOWS_TESTING.md`](../NEB_WINDOWS_TESTING.md). All required NEB source and
build files are in these two repositories; the sibling upstream clone and transfer
archives are not build dependencies. The generated NEB JAR stays out of Git.

Run `build-neb.cmd` on Windows, or `./gradlew test bundleForLauncher` with Java 21.
The normal APK build also runs `bundleForLauncher` automatically. Since solecraft.9 it
bundles ONE remapped jar, `amethyst-neb.jar`, which nests (Jar-in-Jar) the Fabric API
modules the mod calls (`fabric-api-base`, `fabric-networking-api-v1`,
`fabric-lifecycle-events-v1`, `fabric-key-binding-api-v1`, `fabric-command-api-v2`),
zstd-jni and LevelDB. If a full Fabric API is also installed, Fabric Loader keeps the
newest copy of each module. The APK dependency includes Android Zstd JNI 1.5.7-6 for
arm64-v8a, armeabi-v7a, x86 and x86_64. Previous Solecraft cache jars, duplicate NEB jars
and the separate `fabric-api-neb.jar` installed by older APKs (unless another mod needs
Fabric API) are renamed with a disabled suffix only after NEB installs successfully;
device cache data is retained for rollback.

The Paper extension offers its stable cache namespace before index negotiation, allowing
early terrain packets to seed the cache. Only a successful native compression self-test
and matching version handshake activate NEB. The cache verifies SHA-256 truncated to the
64-bit NEB key over the complete encoded chunk/light body. Cached chunks re-enter the
ordinary vanilla handler, preserving lighting, updates and chunk-batch accounting.

Completed saves use small incremental hash updates once per second. The initial Bloom
filter fits Paper's regular C2S payload limit. Cache writes use a bounded queue and carry
a connection generation so a delayed save cannot reach another server's database.
LevelDB writes are synced; malformed entries are dropped and requested again.

Device files: `<gameDir>/neb_cache/<server-hash>/`; the only settings file:
`<gameDir>/config/solecraft-network-compression.json` (a pre-solecraft.9
`NotEnoughBandwidthConfig.json` is migrated once). Defaults: 256 MiB cache target,
16,384-entry eviction threshold, Zstd level 3, window log 21, light stripping disabled,
and update checks disabled. LevelDB's file/compaction overhead makes the disk target a
soft limit. Entry/disk eviction is checked periodically rather than scanning on every write.
The old `chunk-cache/v2` files use a different format and are not imported automatically.

The Paper adapter enables transport compression and persistent caching. It retains normal
Paper/Moonrise chunk tracking; changing client `advanced.dcc*` or `advanced.lightStripEnabled`
settings does not enable those server features. Keep light stripping disabled with this backend.

Batching (solecraft.10): the client advertises `neb:inline_frames_v1`, so a 1.2.0 server puts
entity-spawn bundles, cache references (`neb:chunk_hash`) and keep-alives inside its aggregates
instead of separate packets; the existing expansion before vanilla's `PacketBundler` handles them
unchanged (`InlineFramesTest`). Uploads wait up to `transport.uploadBatchMs` (default 200, 20-500)
for movement, tick-end, keep-alive, input, swing and hotbar packets only (`UploadBatchPolicy`);
every other packet sends the queued batch immediately. The packet recorder now logs through SLF4J
and bounds its queue by 16 MiB instead of 16 records. The join manifest (`neb:chunk_cache_manifest`)
is a Bloom filter sized to the cached hashes plus 512 instead of a fixed 16,384 entries, about 1.8 KB
instead of 19.6 KB for a 956-chunk cache (`ManifestFilterTest`).

Logging (solecraft.9): the game log gets `[NEB] compression active (...)` and one
`[NEB] session ...` summary per server session with whole-connection totals and peaks
(`logging.sessionSummary`). The former `[neb-client]` JSON records now go only to
`<gameDir>/neb-debug/neb-client-*.jsonl` when `debug.fileLogging` is true.

Tests cover the real NEB Zstd context against a fixture copied from the Paper codec,
matching indexed headers, a real light-bearing Minecraft chunk codec fixture, persistence,
server-switch isolation and the actual Android installer using JVM Android API fixtures.
Android/LDPlayer behavior and real B/s still require a device run. The production mod
contains none of the test fixtures. Keep `src/testFixtures/.../NebCompression.java` identical
to the server source when changing compression.

## Protocol 3 (solecraft.8)

Pair with `SolecraftNetworkCompression` 1.0.6. The configuration advertisement adds
`neb:field_codec_v1`; protocol 3 is selected only by a matching server. Older Paper
and Fabric NEB peers retain their existing formats and index tables.

The client reconstructs bounded, connection-local entity sync repeat frames before
normal vanilla decoding. It preserves every original packet and field bit; no
entity update is dropped. C2S keepalive aggregate input uses 11 rather than 31
bytes, and tick-end input uses 3 rather than 4 bytes. Zstd and the terrain cache
remain in use. Input-byte reductions are not whole-connection savings.

`[neb-client]` records `field_codec: true` after selection. Handshake offers and
`index_sync_callback` include `network_decode_checkpoint_available` and, when
available, `network_decode_to_callback_ms`. These compare network decode time
with the render-thread callback and help investigate delayed negotiation. They
do not claim to fix the 67-second delay observed in 11.14.01.

Protocol-3 recordings label actual transformed compressor input with
`neb:aggregate_fields_v1`. Use the updated server repository's family inspector.
The 11.14.01 recordings have dropped/missing completion records; retained-sample
replays suggest upload-aggregate improvements but cannot establish live savings.
Test APK/native rendering and fixed-duration framed game-byte rates on the device
with the existing cache preserved after installing the new paired builds.

## Terrain codec (solecraft.11; palette-order fix in solecraft.12; light coding in solecraft.14)

The client advertises `neb:chunk_codec_v1/<digest>` (config `transport.chunkCodec`, default true). Coded chunks are expanded and parsed on the network thread, verified against the server's content hash, saved to the terrain cache and handed to the vanilla handler; a failure falls back to `neb:chunk_request`.

solecraft.14 (paired with server plugin 1.4.0, digest `0d775cf3523c9eed`): format 3 also range-codes the sky and block light arrays, using the neighbouring light values and whether the block is air as context, with statistics shipped in the prior. Offline on recorded chunks, light drops from about 720 B (deflated) to about 180 B per chunk and a whole fresh chunk from about 3.1 KB to about 2.6 KB. Biomes cost only about 30 B per chunk and stay verbatim. solecraft.15 (server 1.5.0, digest `c4d5d936ed0c072f`) adds a per-chunk adaptive blend to the block-state model (about 5% fewer coded bytes on a held-out seed) and retrains the prior on 485 chunks.

Mismatched builds get different digests, so the codec stays off and plain chunks are sent.

## Generation probe (solecraft.13, Stage 2 feasibility)

Does nothing unless `debug.genSpikeChunks` (config file `solecraft-network-compression.json`) is greater than 0, or the game is started with `-Dneb.genSpike=N`. When a server starts (open a singleplayer world; the integrated server counts) it generates a square of N fresh overworld chunks far from spawn and logs one line:

`[NEB-GEN] seed=... chunks=64 (8x8 at chunk x,z) total=... ms (... ms/chunk) call-ms p50=... p95=... max=... | heap before=... MB after=... MB max=... MB | cpus=...`

solecraft.16 adds `debug.genSpikeDump` (or `-Dneb.genSpikeDump=true`): the probe then generates a fixed square around chunk 0,0 instead of a random far-away one, writes every block state to `<gameDir>/neb-gen-dump.bin` and logs one `[NEB-GEN-HASH] chunk x z <hash>` line per chunk plus an `all` line. Compare the dump with a server-side regeneration of the same seed to decide whether the phone's vanilla generation equals Paper's.

solecraft.17 adds a Stage 2 prototype, `debug.genSpikeBaselineSeed` (world seed as text, or `-Dneb.baselineProbe=<seed>`): when any server starts, a hidden headless `BaselineServer` (vanilla world generation only, no network, temporary directory) generates three 8x8-chunk regions around chunk 200,200 in a fixed staged order (10x10 block to CARVERS, FEATURES one chunk at a time row-major, FULL on the inner 8x8) and logs `[NEB-BASE]` lines with start-up time, ms per chunk, heap and the client frame rate. On a desktop the staged result differs from Paper's by about 2 cells per chunk, so a server baseline world can be reproduced exactly enough to send corrections against it. The staged order is also used by `genSpikeDump` unless `-Dneb.genSpikeSequential=true`.

It changes no packets. Use it to compare chunk-generation speed and memory between devices before deciding whether the client can predict terrain from the world seed.

## Stage 2 baseline coding (solecraft.25, server plugin 1.11.0)

On by default (`transport.baseline` in the client config and the plugin's config.yml; the plugin switches it off when anti-xray is on). The server sends its world seed (`neb:baseline_hello`) and a hidden vanilla world on the device generates, in a fixed staged order, up to 16 8x8-chunk regions that reach within the view distance plus 4 chunks of a point 4 chunks ahead of the moving player. The server keeps a second overworld, `neb_baseline`, with the same seed, generated the same way.

Both ends serialize each baseline chunk as a chunk packet body in one canonical form (heightmaps by type, palettes in order of first appearance, recomputed block count). The server writes the chunks it sends to such a client in the same form; the content is unchanged. A Paper server and a vanilla client otherwise serialize identical blocks differently: only 58% of sections matched byte for byte, against 97% in canonical form.

The phone reports the regions it holds (`neb:baseline_ready`) with, per chunk of a new region, 2 bytes over the light, a 3-byte mask of the sections holding more than one block state and 1 byte per such section; single-state sections are assumed equal and remain covered by the content hash. Format 6 of the terrain codec then codes a chunk as differences from the server's baseline chunk, using only the parts the client holds identically: one adaptive bit for an identical section, light array, biome container, block-entity list or light mask; changed sections use the block model with a hit/miss bit per cell; changed light arrays a differs bit per nibble. The content-hash check and `neb:chunk_request` remain as the safety net.

Measured on a desktop client (4 vCPU VM running server and client, view distance 6, 4.3 blocks/s): predicted chunks average 222 B against about 2.1 KB for the rest; walking into new terrain fell from 6.9 KB/s (format 5) to 3.7 KB/s; 1 of 608 predicted chunks failed its check. Not yet measured on a phone, where regions generate far more slowly.

## Matching the server's generator (solecraft.27, server plugin 1.13.0)

Generating the same 12 regions in the same order on a desktop gave identical blocks in 100% of chunks
between two Paper runs, 99% between two client runs, and 71% between Paper and the client: the two
generators differ systematically. One cause is that Paper answers light queries made during generation
with darkness until a chunk is lit; `BaselineRegionLightMixin` makes the hidden world (only that world)
do the same, which removed 39% of the differing blocks (73% of chunks identical). The rest, mostly trees,
leaf litter and grass, is not yet explained.

In the same versions, format 6 codes a changed section's cells with a "differs" chance chosen by which
neighbouring cells already differ (and leaves the baseline value out of the choice), and changed light
arrays with the cell model of `LightFrame`. On 596 recorded chunks the new models alone coded predicted
chunks about 12% smaller; in a live run predicted chunks averaged 266 B against 291 B and 302 B in two runs
of the previous versions. The generator change made no difference that stands out in a single live run.

## Light differences (solecraft.26, server plugin 1.12.0)

A client advertising `neb:light_delta_v1` keeps the server's last light arrays of each loaded chunk
(`LightStore`, filled by `ClientLightStoreMixin`). The server keeps the same arrays, run-length packed
(`LightState`), and sends a light update for a known chunk as `neb:light_delta` inside the aggregates:
zigzag chunk coordinates, two check bytes over the resulting arrays, then a range-coded stream
(`LightFrame`, identical on both sides) with the four masks and, per array, only the cells that differ
from the held one. The probabilities start fixed and adapt within one update, so no shared tables are
needed. The client rebuilds the complete vanilla packet and passes it to the normal handler. If it does
not hold the base or the check differs, it applies nothing and sends `neb:light_request`; the server
forgets that chunk's light and sends the chunk again (at most 512 per connection). This replaces the
light reuse of solecraft.25; with an older client or server, light updates are sent as vanilla.

## Cheaper prediction, joins and uploads (solecraft.28, server plugin 1.14.0)

Both sides must be updated together: the chunk coding and the prediction have new capability names, so a
mixed pair falls back to ordinary compressed chunks.

- **Reports.** `neb:baseline_ready` now carries a `BaselineReport`: the regions the client wants (most
  urgent first) and holds, sent when either set changes, and a fingerprint of each held chunk shortly
  before the server may send it (one chunk beyond the view distance, once per chunk). A neighbouring
  chunk costs one byte of position, three bytes of head and one byte per mixed section. The server
  generates only the regions clients ask for, instead of everything within view distance plus 8, and runs
  the order-independent terrain stage (to carvers) of a region in parallel.
- **Fingerprint hash.** The 16-bit fold now ends with a mixing step. Without it a section differing by a
  single block passed the one-byte check about one time in 25 (4 of 99 recorded cases; the cause of every
  rebuild failure examined); with it, none of those 99 did.
- **Failures.** A predicted chunk that cannot be rebuilt is requested with `neb:chunk_request` as before,
  but the server now answers with the compact coding without prediction, and only falls back to the
  ordinary packet if that fails too.
- **Chunk frames.** `neb:chunk_v2` is zigzag x and z, 4 bytes of the content hash, the minimum height in
  sections and the coded body, whose first byte now also flags trusted light, all sections usable and the
  usual three heightmaps.
- **Joins and teleports** (server `transport.near-terrain-first`): only send distance 2 at first, widened as
  the client's reports and the server's regions cover more, restored when complete, when the client already
  stores the terrain, when progress stops, or after 45 s. `neb:baseline_hello` carries the usual send
  distance, so the client keeps preparing for that.
- **Uploads.** Movement packets are written by `MoveCodec` (server `transport.compact-movement`, channel
  `neb:move_codec_v1`): positions rounded to 1/2^20 block, rotations to 1/64 degree, as differences from
  steady motion. A client with its cache enabled advertises `neb:implicit_cache_v1`, and then neither
  side needs `neb:chunk_cache_update`. `transport.uploadBatchMs` defaults to 400 (a stored 200 is
  migrated).
- **Memory.** The hidden world stops preparing regions while less than 160 MB of the heap is free, and
  pauses outside the overworld.

## Matching terrain and cheaper walking (solecraft.29, server plugin 1.15.0)

- **Server random precision.** The server build in Paper-Server computes `nextDouble` of both world
  random generators in float precision: the decompiled sources lost a `(double)` cast
  (`XoroshiroRandomSource`, `BitRandomSource`), where the official game multiplies in double. Terrain
  therefore differed in a few blocks of many chunks. The plugin detects this (`RandomPrecision`), says so
  in `neb:baseline_hello`, and `XoroshiroPrecisionMixin`/`LegacyPrecisionMixin` make the client compute
  the same while prediction runs. In a controlled run all 340 chunks then matched through every terrain
  stage (before: about one chunk in five differed).
- **One generation order.** The client reports the regions in the order it generates them and the server
  generates in that order; light and blocks along region edges depend on it.
- **Fingerprints.** Block entities are written in one order with sorted compound keys; one byte covers the
  light arrays that hold more than one value, another the block entities and light masks, and each is
  trusted on its own. Arrays of a single value are coded directly (codec format 6/8, new goldens).
- **Waiting per chunk** (server `transport.near-terrain-first`, `ChunkHold`) replaces shrinking the send
  distance after joins and teleports: a chunk the client does not store, outside the 3x3 around the
  player, waits (at most 6 s next to it, 30 s further) until both sides hold its terrain; later packets
  about it wait with it. If nothing becomes ready for 12 s (25 s at first), all are sent and waiting
  pauses for a minute.
- **Far entities** (server `transport.pace-far-entities`, `EntityPacer`): beyond 24 blocks, movement is
  gathered for 0.4 s and sent as one packet of each kind; any other packet about the entity sends it first.

## Regions from an empty world and batched light (solecraft.30, server plugin 1.16.0)

- **Fresh regions.** Both sides generate every region from an empty world and drop all chunks afterwards
  without saving them (`BaselineChunkSaveMixin`, `BaselineServer.dropChunks`). Before, a chunk kept
  features from earlier regions only if it had not been unloaded in between: the server never unloaded
  (a world without saving does not, so it also grew without limit), the client unloaded within a second,
  and pauses between regions made about a quarter of the chunks differ in a controlled run. Now both
  sides produced identical blocks for all 1,536 chunks of that run, with or without pauses. The price is
  that the ring around a region is generated again each time (client 2.9 -> 4.9 s per region on the test
  machine), and the prediction is about 6% further from the real world's chunks.
- **Loot tables** are left out of the canonical block entities: Paper does not send them, vanilla does
  (decorated pots in trial chambers).
- **Faster server generation.** Features are requested as soon as the chunks they share with have
  finished, and all full chunks at once, instead of one after another with a server tick between them.
- **Light batches** (`neb:light_batch`, capability `neb:light_batch_v1`, server `transport.light-batch-ms`
  500): updates of all chunks within the window are merged per chunk and coded together, with
  probabilities carried from batch to batch (`LightFrame.Sender`/`Receiver`). About half the updates of a
  recorded walk changed nothing the client did not hold; they now cost a few bytes. A batch that cannot
  be followed is refused, its chunks are requested again and the server starts the probabilities afresh.

## Kept terrain, region checks and block batches (solecraft.31, server plugin 1.17.0)

- **Generated regions are kept** in `<gameDir>/neb_prediction/` (`cache.predictionMaxSizeMB`, `RegionCache`)
  and read instead of generated. The hidden server starts only for the first region that is missing.
- **Rejoining.** The last place on each server is remembered (`LastPlaces`). While connecting, the kept
  regions around it are read (nothing is generated before the server confirms its terrain) and reported
  just before the handshake acknowledgment, so the first chunks can already be coded against them. The
  server accepts that report before the transport is active and reads its own copies at join.
- **The game keeps its workers.** The hidden world has its own small low-priority pool (`HiddenWorkers`,
  `HiddenWorkerMixin`) and asks for the noise stage of a whole region at once. While it waits, its server
  thread sleeps up to half a millisecond at a time (`BaselineServer.await`) instead of vanilla's 0.1 ms
  wait, which had cost 40% of a processor core during generation.
- **One check per region** (`BaselineReport.Check`): a digest of the block terrain plus two bytes per
  chunk over light and block entities. The server disputes a region whose digest differs
  (`neb:baseline_dispute`); only then are its chunks reported one by one. Block entity data and an empty
  compound are written the same way (generator `v15`, capability `neb:baseline_v2/`).
- **Block batches** (`neb:block_batch`, capability `neb:block_batch_v1`, server `transport.block-batch-ms`):
  changes of blocks more than 16 blocks from the player, gathered for up to 500 ms (`BlockBatch`).

## Faster chunk unpacking (solecraft.32)

The chunk coder's context tables moved from boxed Java maps to arrays (`LongMap`). The bytes are the same,
so solecraft.31 and .32 work with the same servers. On the test machine unpacking a chunk went from about
9 ms to under 4 ms.
