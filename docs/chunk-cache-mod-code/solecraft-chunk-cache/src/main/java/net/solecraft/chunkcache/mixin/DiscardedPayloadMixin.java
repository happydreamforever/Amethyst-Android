package net.solecraft.chunkcache.mixin;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.Identifier;
import net.solecraft.chunkcache.SolecraftPayloadData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Teaches the vanilla client's {@link DiscardedPayload} to carry its bytes,
 * mirroring what Paper already does on the server: keep unknown-channel
 * payload data instead of discarding it. Without this the client can neither
 * receive the server's "solecraft:chunk_ref" bodies nor send announce/miss
 * payloads - vanilla skips unknown payload bytes at decode time and writes
 * nothing at encode time.
 */
@Mixin(DiscardedPayload.class)
public abstract class DiscardedPayloadMixin implements SolecraftPayloadData {

    @Unique
    private byte[] solecraft$data = new byte[0];

    @Override
    public byte[] solecraft$data() {
        return this.solecraft$data;
    }

    @Override
    public void solecraft$setData(byte[] data) {
        this.solecraft$data = data;
    }

    @Inject(method = "codec", at = @At("RETURN"), cancellable = true)
    private static <T extends FriendlyByteBuf> void solecraft$keepData(Identifier id, int maxSize, CallbackInfoReturnable<StreamCodec<T, DiscardedPayload>> cir) {
        if (!id.toString().equals(net.solecraft.chunkcache.protocol.CacheProtocol.CHANNEL)) return;
        cir.setReturnValue(StreamCodec.of(
            (output, value) -> {
                byte[] bytes = ((SolecraftPayloadData) (Object) value).solecraft$data();
                if (bytes.length > maxSize) throw new IllegalArgumentException("Cache payload too large");
                output.writeBytes(bytes);
            },
            buffer -> {
                int size = buffer.readableBytes();
                if (size < 0 || size > maxSize) {
                    throw new IllegalArgumentException("Payload may not be larger than " + maxSize + " bytes");
                }
                byte[] data = new byte[size];
                buffer.readBytes(data);
                DiscardedPayload payload = new DiscardedPayload(id);
                ((SolecraftPayloadData) (Object) payload).solecraft$setData(data);
                return payload;
            }));
    }
}
