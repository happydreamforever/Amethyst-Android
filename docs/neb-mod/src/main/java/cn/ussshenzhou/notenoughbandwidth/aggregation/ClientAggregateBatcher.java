package cn.ussshenzhou.notenoughbandwidth.aggregation;

import java.util.ArrayList;
import java.util.List;

/** Bounds actual serialized C2S bodies well below Paper's ordinary custom-payload cap. */
public final class ClientAggregateBatcher {
    public static final int MAX_RAW_BYTES = 16_384;
    public static final int MAX_PACKETS = 128;

    private ClientAggregateBatcher() {}

    public record Batch(List<AggregatedEncodePacket> packets, boolean ordinary) {
        public Batch { packets = List.copyOf(packets); }
    }

    /** Oversized originals remain between the same preceding and following packets. */
    public static List<Batch> split(List<AggregatedEncodePacket> packets) {
        List<Batch> result = new ArrayList<>();
        List<AggregatedEncodePacket> batch = new ArrayList<>();
        int size = 0;
        for (AggregatedEncodePacket packet : packets) {
            int bytes = packet.isPrepared() ? packet.preparedSize() : Integer.MAX_VALUE;
            if (bytes > MAX_RAW_BYTES) {
                if (!batch.isEmpty()) { result.add(new Batch(batch, false)); batch.clear(); }
                size = 0;
                result.add(new Batch(List.of(packet), true));
                continue;
            }
            if (!batch.isEmpty() && (size + bytes > MAX_RAW_BYTES || batch.size() >= MAX_PACKETS)) {
                result.add(new Batch(batch, false)); batch.clear(); size = 0;
            }
            batch.add(packet);
            size += bytes;
        }
        if (!batch.isEmpty()) result.add(new Batch(batch, false));
        return List.copyOf(result);
    }
}
