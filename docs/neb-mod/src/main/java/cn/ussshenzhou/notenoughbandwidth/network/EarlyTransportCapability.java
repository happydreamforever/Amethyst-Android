package cn.ussshenzhou.notenoughbandwidth.network;

import java.util.Arrays;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.minecraft.util.Identifier;
import org.slf4j.LoggerFactory;

/** Standard minecraft:register capability, sent before the configuration ends.
 * Paper preserves these channels in the game listener's connection cookie. */
public final class EarlyTransportCapability {
    public static final Identifier CHANNEL = Identifier.of("neb", "early_transport_v1");
    public static final Identifier COMPACT_CHANNEL = Identifier.of("neb", "compact_aggregate_v1");
    public static final Identifier FIELD_CHANNEL = Identifier.of("neb", "field_codec_v1");
    /** Accepts bundles, cache references and keep-alives inside aggregates (solecraft.10). */
    public static final Identifier INLINE_CHANNEL = Identifier.of("neb", "inline_frames_v1");
    /** Decodes batches of light updates sent as differences from the light it holds (solecraft.30). */
    public static final Identifier LIGHT_CHANNEL = Identifier.of("neb", "light_batch_v1");
    /** Reads changes of far blocks gathered into batches (solecraft.31). */
    public static final Identifier BLOCK_CHANNEL = Identifier.of("neb", "block_batch_v1");
    /** Writes movement packets compactly when the server lists this channel too (solecraft.28). */
    public static final Identifier MOVE_CHANNEL = Identifier.of("neb", "move_codec_v1");
    /** Stores every coded chunk it receives, so the server may rely on that instead of cache updates (solecraft.28). */
    public static final Identifier IMPLICIT_CACHE_CHANNEL = Identifier.of("neb", "implicit_cache_v1");

    private EarlyTransportCapability() {}

    public static RegistrationPayload advertisement() {
        var channels = new java.util.ArrayList<>(List.of(CHANNEL, COMPACT_CHANNEL, FIELD_CHANNEL, INLINE_CHANNEL, LIGHT_CHANNEL, MOVE_CHANNEL,
            BLOCK_CHANNEL));
        if (cn.ussshenzhou.notenoughbandwidth.config.NebConfig.get().cache.enabled) channels.add(IMPLICIT_CACHE_CHANNEL);
        // Carries the digest of this client's terrain-codec model, so only an identical server model is used.
        var codec = cn.ussshenzhou.notenoughbandwidth.chunkcodec.ChunkCodecSupport.get();
        if (codec != null && cn.ussshenzhou.notenoughbandwidth.config.NebConfig.get().transport.chunkCodec) {
            channels.add(codec.capability());
            if (cn.ussshenzhou.notenoughbandwidth.config.NebConfig.get().transport.baseline) channels.add(codec.baselineCapability());
        }
        return new RegistrationPayload(RegistrationPayload.REGISTER, channels);
    }

    public static void register() {
        ClientConfigurationConnectionEvents.START.register((handler, client) -> {
            var server = ((cn.ussshenzhou.notenoughbandwidth.mixin.ClientServerInfoAccessor) handler).neb$serverInfo();
            if (server != null) {
                String address = server.address;
                client.execute(() -> cn.ussshenzhou.notenoughbandwidth.genspike.BaselineClient.prepare(address));
            }
            // Pay the first native-library initialization cost before PLAY. Only
            // advertise when the same native roundtrip required by PLAY works.
            long started = System.nanoTime();
            try {
                byte[] probe = {1, 2, 3, 4};
                if (!Arrays.equals(probe, com.github.luben.zstd.Zstd.decompress(
                        com.github.luben.zstd.Zstd.compress(probe), probe.length))) {
                    throw new IllegalStateException("Zstd native roundtrip failed");
                }
                handler.sendPacket(ClientPlayNetworking.createC2SPacket(advertisement()));
                LoggerFactory.getLogger("NEB-EarlyTransport").info(
                    "[neb-early] early_transport_advertised phase=configuration channel={} compact_channel={} native_probe_ms={}",
                    CHANNEL, COMPACT_CHANNEL, (System.nanoTime() - started) / 1_000_000.0);
            } catch (RuntimeException | LinkageError unavailable) {
                LoggerFactory.getLogger("NEB-EarlyTransport").warn(
                    "Early transport unavailable; retaining ordinary login", unavailable);
            }
        });
    }
}
