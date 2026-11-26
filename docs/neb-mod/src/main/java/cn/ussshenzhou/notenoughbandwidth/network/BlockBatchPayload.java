package cn.ussshenzhou.notenoughbandwidth.network;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Server to client: changes of blocks away from the player, gathered for a moment and sent together.
 *
 * @param frame the changes, see {@code BlockBatch}
 */
public record BlockBatchPayload(byte[] frame) implements CustomPayload {
    public static final Id<BlockBatchPayload> TYPE = new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "block_batch"));
    public static final PacketCodec<RegistryByteBuf, BlockBatchPayload> CODEC = PacketCodec.of(BlockBatchPayload::write, BlockBatchPayload::read);

    private void write(RegistryByteBuf buf) {
        throw new UnsupportedOperationException("neb:block_batch is sent by the Paper plugin only");
    }

    private static BlockBatchPayload read(RegistryByteBuf buf) {
        byte[] frame = new byte[buf.readableBytes()];
        buf.readBytes(frame);
        return new BlockBatchPayload(frame);
    }

    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
