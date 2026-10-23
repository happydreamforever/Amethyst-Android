package cn.ussshenzhou.notenoughbandwidth.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Completed new saves use eight bytes per hash, rather than resending the whole Bloom filter. */
public record ChunkCacheUpdatePayload(long[] hashes) implements CustomPayload {
    public static final Id<ChunkCacheUpdatePayload> TYPE = new Id<>(Identifier.of("neb", "chunk_cache_update"));
    public static final PacketCodec<PacketByteBuf, ChunkCacheUpdatePayload> CODEC = PacketCodec.of(
        (value, out) -> {
            if (value.hashes.length > 128) throw new IllegalArgumentException("Too many cache updates");
            out.writeVarInt(value.hashes.length); for (long hash : value.hashes) out.writeLong(hash);
        }, in -> {
            int count = in.readVarInt(); if (count < 0 || count > 128) throw new IllegalArgumentException("Invalid cache update");
            long[] hashes = new long[count]; for (int i = 0; i < count; i++) hashes[i] = in.readLong();
            return new ChunkCacheUpdatePayload(hashes);
        });
    @Override public Id<? extends CustomPayload> getId() { return TYPE; }
}
