package cn.ussshenzhou.notenoughbandwidth.aggregation;

import cn.ussshenzhou.notenoughbandwidth.ModConstants;
import cn.ussshenzhou.notenoughbandwidth.NotEnoughBandwidthConfig;
import cn.ussshenzhou.notenoughbandwidth.config.ConfigHelper;
import cn.ussshenzhou.notenoughbandwidth.indextype.CustomPacketPrefixHelper;
import cn.ussshenzhou.notenoughbandwidth.stat.PacketTypeStatManager;
import cn.ussshenzhou.notenoughbandwidth.stat.SimpleStatManager;
import cn.ussshenzhou.notenoughbandwidth.util.PacketUtil;
import cn.ussshenzhou.notenoughbandwidth.zstd.DictionaryManager;
import cn.ussshenzhou.notenoughbandwidth.zstd.ZstdHelper;
import io.netty.buffer.ByteBufAllocator;
import io.netty.buffer.Unpooled;
import cn.ussshenzhou.notenoughbandwidth.network.NebConnectionRegistry;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.state.NetworkState;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.network.packet.Packet;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

public class PacketAggregationPacket implements CustomPayload {
    private static final Logger LOGGER = LoggerFactory.getLogger("NEB-Aggregation");

    public static final Id<PacketAggregationPacket> TYPE =
            new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "packet_aggregation_packet"));
    public static final Id<PacketAggregationPacket> COMPACT_TYPE =
            new Id<>(Identifier.of(ModConstants.NETWORK_NAMESPACE, "a"));

    public static final PacketCodec<RegistryByteBuf, PacketAggregationPacket> CODEC =
            PacketCodec.of(PacketAggregationPacket::write, PacketAggregationPacket::new);
    public static final PacketCodec<RegistryByteBuf, PacketAggregationPacket> COMPACT_CODEC =
            PacketCodec.of(PacketAggregationPacket::write, buffer -> new PacketAggregationPacket(buffer, true));

    public static boolean isAggregate(Identifier type) {
        return TYPE.id().equals(type) || COMPACT_TYPE.id().equals(type);
    }
    private final boolean compact;

    @Override
    public Id<? extends CustomPayload> getId() {
        return compact ? COMPACT_TYPE : TYPE;
    }

    private int bakedSize;
    /**
     * Wire bytes of this aggregation packet's inner CustomPayload blob (boolean +
     * optional varint header + compressed-or-raw payload), measured symmetrically
     * on encode and decode so per-PacketType accounting attributes the same total
     * on both sides. Distinct from {@link #bakedSize} which the SimpleStatManager
     * pipeline uses with different semantics on each side.
     */
    private int innerBlobSize;

    // ---- encode side ----
    private final ArrayList<AggregatedEncodePacket> packetsToEncode;
    private final NetworkState<?> protocolInfo;
    private ClientConnection connection;

    public PacketAggregationPacket(ArrayList<AggregatedEncodePacket> packetsToEncode,
                                   NetworkState<?> protocolInfo,
                                   ClientConnection connection) {
        this.packetsToEncode = packetsToEncode;
        this.protocolInfo = protocolInfo;
        this.connection = connection;
        this.compact = cn.ussshenzhou.notenoughbandwidth.network.NebConnectionRegistry.isCompact(connection);
    }

    public void write(RegistryByteBuf buffer) {
        int blobStartIdx = buffer.writerIndex();
        var rawBuf = new RegistryByteBuf(ByteBufAllocator.DEFAULT.buffer(), buffer.getRegistryManager());
        try {
            int[] subRawSizes = new int[packetsToEncode.size()];
            int prevWriterIdx = rawBuf.writerIndex();
            for (int i = 0; i < packetsToEncode.size(); i++) {
                encodeSubPacket(rawBuf, packetsToEncode.get(i));
                int newIdx = rawBuf.writerIndex();
                subRawSizes[i] = newIdx - prevWriterIdx;
                prevWriterIdx = newIdx;
            }

            cn.ussshenzhou.notenoughbandwidth.recording.PacketRecording.client(connection.channel, "aggregate_raw", "c2s",
                NebConnectionRegistry.isFieldCodec(connection) ? "neb:aggregate_fields_v1" : "neb:aggregate", rawBuf);
            int rawSize = rawBuf.readableBytes();
            if (rawSize > 1024 * 1024) throw new IllegalArgumentException("NEB outbound aggregate limit");
            if (protocolInfo.side() == net.minecraft.network.NetworkSide.SERVERBOUND
                && (rawSize > ClientAggregateBatcher.MAX_RAW_BYTES || packetsToEncode.size() > ClientAggregateBatcher.MAX_PACKETS)) {
                throw new IllegalArgumentException("NEB C2S aggregate limit");
            }
            if (DictionaryManager.isSampling()) {
                byte[] sample = new byte[rawSize];
                rawBuf.getBytes(rawBuf.readerIndex(), sample);
                DictionaryManager.collectSample(sample);
            }
            boolean compress = rawSize >= 32;
            buffer.writeBoolean(compress);
            if (compress) {
                buffer.writeVarInt(rawSize);
                var compressedBuf = new PacketByteBuf(ZstdHelper.compress(connection, rawBuf));
                try {
                    if (ConfigHelper.getConfigRead(NotEnoughBandwidthConfig.class).debugLog) {
                        LOGGER.debug("Aggregated and compressed: {} -> {} bytes ({} %)",
                                rawSize, compressedBuf.readableBytes(),
                                String.format("%.2f", 100f * compressedBuf.readableBytes() / rawSize));
                    }
                    buffer.writeBytes(compressedBuf);
                    this.bakedSize = compressedBuf.readableBytes();
                } finally {
                    compressedBuf.release();
                }
            } else {
                buffer.writeBytes(rawBuf);
                this.bakedSize = rawSize;
            }
            SimpleStatManager.outRaw(rawSize);
            this.innerBlobSize = buffer.writerIndex() - blobStartIdx;
            cn.ussshenzhou.notenoughbandwidth.network.ClientSessionLog.aggregateOut(connection, rawSize, this.innerBlobSize);
            recordPerTypeOut(subRawSizes, rawSize, this.innerBlobSize);
        } finally {
            rawBuf.release();
        }
    }

    private void recordPerTypeOut(int[] subRawSizes, int rawSize, int bakedSize) {
        if (rawSize <= 0 || subRawSizes.length == 0) return;
        var side = protocolInfo.side();
        long allocatedBaked = 0;
        for (int i = 0; i < subRawSizes.length; i++) {
            long subBaked;
            if (i == subRawSizes.length - 1) {
                subBaked = bakedSize - allocatedBaked;
                if (subBaked < 0) subBaked = 0;
            } else {
                subBaked = (long) Math.floor((double) subRawSizes[i] * bakedSize / rawSize);
                allocatedBaked += subBaked;
            }
            PacketTypeStatManager.record(side, packetsToEncode.get(i).type, subRawSizes[i], subBaked);
        }
    }

    private void encodeSubPacket(RegistryByteBuf raw, AggregatedEncodePacket packet) {
        boolean fields = NebConnectionRegistry.isFieldCodec(connection)
            && protocolInfo.side() == net.minecraft.network.NetworkSide.SERVERBOUND;
        if (packet.writePreparedFrame(raw, fields)) return;
        var d = new RegistryByteBuf(ByteBufAllocator.DEFAULT.buffer(), raw.getRegistryManager());
        try {
            packet.encode(d, protocolInfo, protocolInfo.side());
            if (fields && FieldPacketFrames.writeClient(packet.type, d, raw)) return;
            CustomPacketPrefixHelper.write(packet.type, raw);
            raw.writeVarInt(d.readableBytes());
            raw.writeBytes(d);
        } finally {
            d.release();
        }
    }

    // ---- decode side ----
    private RegistryByteBuf data;

    public PacketAggregationPacket(RegistryByteBuf buffer) {
        this(buffer, false);
    }

    private PacketAggregationPacket(RegistryByteBuf buffer, boolean compact) {
        this.protocolInfo = null;
        this.packetsToEncode = null;
        this.compact = compact;
        this.innerBlobSize = buffer.readableBytes();
        this.data = new RegistryByteBuf(buffer.retainedDuplicate(), buffer.getRegistryManager());
        buffer.readerIndex(buffer.writerIndex());
    }

    // ---- inbound pipeline ----
    /**
     * Expand before vanilla's PacketBundler. Structural packets such as bundle
     * delimiters must reach that handler, never Packet.apply() on the render thread.
     */
    public static boolean expandDecodedPacket(Packet<?> packet, ClientConnection connection,
                                              NetworkState<?> protocol, List<Object> output, int index) {
        if (!(PacketUtil.getTruePacket(packet) instanceof PacketAggregationPacket aggregate)) return false;
        if (index != output.size() - 1) throw new IllegalArgumentException("NEB expansion must replace the last decoder output");
        List<Packet<?>> decoded = aggregate.decodePackets(connection, protocol);
        output.remove(index);
        // Netty's CodecOutputList does not support indexed insertion at size().
        // The decoder has just appended this wrapper, so append its replacements.
        output.addAll(decoded);
        return true;
    }

    /** Local/custom delivery without the decoder cannot preserve the normal bundle stream. */
    public void handle(ClientConnection conn) {
        if (data != null) { data.release(); data = null; }
        LOGGER.error("NEB aggregate reached payload fallback outside the inbound decoder; closing {}", conn.getAddress());
        conn.disconnect(net.minecraft.text.Text.literal("NEB inbound pipeline unavailable; please reconnect"));
    }

    public List<Packet<?>> decodePackets(ClientConnection conn, NetworkState<?> inboundProtocol) {
        if (data == null) throw new IllegalStateException("NEB aggregate has already been consumed");
        if (compact && !cn.ussshenzhou.notenoughbandwidth.network.NebConnectionRegistry.isCompact(conn)) {
            data.release(); data = null;
            throw new IllegalStateException("Compact aggregate before protocol negotiation");
        }
        this.connection = conn;

        RegistryByteBuf raw;
        try {
            boolean compressed = data.readBoolean();
            if (compressed) {
                int size = data.readVarInt();
                if (size < 1 || size > 1024 * 1024) throw new IllegalArgumentException("NEB decompression limit");
                raw = new RegistryByteBuf(ZstdHelper.decompress(conn, data.retainedDuplicate(), size), data.getRegistryManager());
            } else {
                if (data.readableBytes() > 1024 * 1024) throw new IllegalArgumentException("NEB raw frame limit");
                raw = new RegistryByteBuf(data.retain(), data.getRegistryManager());
            }
        } catch (RuntimeException failure) { data.release(); data = null; throw failure; }
        cn.ussshenzhou.notenoughbandwidth.recording.PacketRecording.client(conn.channel, "aggregate_raw", "s2c",
            NebConnectionRegistry.isFieldCodec(conn) ? "neb:aggregate_fields_v1" : "neb:aggregate", raw);
        SimpleStatManager.inRaw(raw.readableBytes());
        cn.ussshenzhou.notenoughbandwidth.network.ClientSessionLog.aggregateIn(conn, raw.readableBytes(), this.innerBlobSize);

        var packetsToHandle = new ArrayList<AggregatedDecodePacket>();
        var subRawSizes = new ArrayList<Integer>();
        int totalSubRaw = 0;
        long expandedSize = 0;
        try {
            int prevReaderIdx = raw.readerIndex();
            while (raw.readableBytes() > 0) {
                raw.markReaderIndex();
                int namespace = raw.readVarInt();
                raw.resetReaderIndex();
                Identifier type;
                boolean delta = NebConnectionRegistry.isFieldCodec(conn) && namespace == FieldPacketFrames.NAMESPACE;
                if (delta) {
                    if (!NebConnectionRegistry.isFieldCodec(conn)
                        || inboundProtocol.side() != net.minecraft.network.NetworkSide.CLIENTBOUND) {
                        throw new IllegalArgumentException("Field frame without S2C protocol-3 negotiation");
                    }
                    raw.readVarInt();
                    if (raw.readVarInt() != FieldPacketFrames.ENTITY_SYNC_DELTA) {
                        throw new IllegalArgumentException("Unknown S2C field frame");
                    }
                    type = FieldPacketFrames.ENTITY_SYNC;
                } else type = CustomPacketPrefixHelper.read(raw);
                int size = raw.readVarInt();
                if (size < 0 || size > raw.readableBytes() || packetsToHandle.size() >= 512) throw new IllegalArgumentException("Invalid NEB sub-packet size/count");
                RegistryByteBuf subData;
                if (delta) {
                    byte[] encoded = new byte[size]; raw.readBytes(encoded);
                    byte[] expanded = NebConnectionRegistry.fieldDecoder(conn).decode(encoded);
                    subData = new RegistryByteBuf(Unpooled.wrappedBuffer(expanded), data.getRegistryManager());
                } else {
                    subData = new RegistryByteBuf(raw.readRetainedSlice(size), data.getRegistryManager());
                    if (NebConnectionRegistry.isFieldCodec(conn) && FieldPacketFrames.ENTITY_SYNC.equals(type)) {
                        byte[] full = new byte[size]; subData.getBytes(subData.readerIndex(), full);
                        NebConnectionRegistry.fieldDecoder(conn).remember(full);
                    }
                }
                int newIdx = raw.readerIndex();
                int subRaw = newIdx - prevReaderIdx;
                prevReaderIdx = newIdx;
                expandedSize += subRaw - size + subData.readableBytes();
                if (expandedSize > 1024 * 1024) {
                    subData.release();
                    throw new IllegalArgumentException("NEB expanded field aggregate exceeds 1 MiB");
                }
                if (type == null) {
                    LOGGER.error("Unknown packet type index in aggregated blob — skipping {} bytes", size);
                    subData.release();
                    continue;
                }
                packetsToHandle.add(new AggregatedDecodePacket(type, subData));
                subRawSizes.add(subRaw);
                totalSubRaw += subRaw;
            }
        } catch (RuntimeException malformed) {
            for (var sub : packetsToHandle) sub.getData().release();
            throw malformed;
        } finally {
            data.release();
            data = null;
            raw.release();
        }

        recordPerTypeIn(inboundProtocol.side(), packetsToHandle, subRawSizes, totalSubRaw, this.innerBlobSize);

        List<Packet<?>> decodedPackets = new ArrayList<>(packetsToHandle.size());
        try {
            for (var sub : packetsToHandle) {
                Packet<?> decoded = sub.decode(inboundProtocol);
                if (decoded == null) throw new IllegalArgumentException("Unknown NEB sub-packet " + sub.getType());
                decodedPackets.add(decoded);
            }
        } finally {
            for (var sub : packetsToHandle) sub.getData().release();
        }
        return decodedPackets;
    }

    private static void recordPerTypeIn(net.minecraft.network.NetworkSide side,
                                        ArrayList<AggregatedDecodePacket> sub,
                                        ArrayList<Integer> subRawSizes,
                                        int totalSubRaw,
                                        int bundleBaked) {
        int n = sub.size();
        if (n == 0 || totalSubRaw <= 0) return;
        long allocatedBaked = 0;
        for (int i = 0; i < n; i++) {
            int subRaw = subRawSizes.get(i);
            long subBaked;
            if (i == n - 1) {
                subBaked = bundleBaked - allocatedBaked;
                if (subBaked < 0) subBaked = 0;
            } else {
                subBaked = (long) Math.floor((double) subRaw * bundleBaked / totalSubRaw);
                allocatedBaked += subBaked;
            }
            PacketTypeStatManager.record(side, sub.get(i).getType(), subRaw, subBaked);
        }
    }

    public int getBakedSize() {
        return bakedSize;
    }

    public void setBakedSize(int bakedSize) {
        this.bakedSize = bakedSize;
    }
}
