package net.solecraft.chunkcache;

/**
 * Duck interface implemented by the {@code DiscardedPayloadMixin}: vanilla's
 * {@code DiscardedPayload} record carries only the channel id and silently
 * discards payload bytes, but the Solecraft protocol (like Paper's server-side
 * patch of the same record) needs unknown-channel payloads to carry raw bytes
 * in both directions. The mixin adds the field and this interface exposes it.
 */
public interface SolecraftPayloadData {

    byte[] solecraft$data();

    void solecraft$setData(byte[] data);
}
