package cn.ussshenzhou.notenoughbandwidth.genspike;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GenSpikeTest {
    @Test void gridCoversTheRequestedChunkCount() {
        assertEquals(1, GenSpike.gridSide(1));
        assertEquals(8, GenSpike.gridSide(64));
        assertEquals(9, GenSpike.gridSide(65));
        assertEquals(1, GenSpike.gridSide(0));
    }

    @Test void percentilesUseTheNearestRank() {
        long[] values = {50, 10, 40, 20, 30};
        assertEquals(30, GenSpike.percentile(values, 0.5));
        assertEquals(50, GenSpike.percentile(values, 0.95));
        assertEquals(50, GenSpike.percentile(values, 1.0));
        assertEquals(0, GenSpike.percentile(new long[0], 0.5));
    }
}
