package cn.ussshenzhou.notenoughbandwidth.chunkcache;

import static org.junit.jupiter.api.Assertions.*;

import com.google.common.hash.BloomFilter;
import com.google.common.hash.Funnels;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ManifestFilterTest {
    private static byte[] bytes(BloomFilter<Long> filter) throws Exception {
        var out = new ByteArrayOutputStream(); filter.writeTo(out); return out.toByteArray();
    }
    private static LongOpenHashSet hashes(int count) {
        var random = new Random(7); var set = new LongOpenHashSet();
        while (set.size() < count) set.add(random.nextLong());
        return set;
    }

    @Test void filterIsSizedToTheCacheInsteadOfAFixedSixteenThousandEntries() throws Exception {
        var cached = hashes(956);   // the 11.23.02 phone cache
        byte[] manifest = bytes(ChunkCacheManager.manifestFilter(cached));
        assertTrue(manifest.length < 2_000, "was 19,638 bytes with the fixed filter; now " + manifest.length);
        var decoded = BloomFilter.readFrom(new ByteArrayInputStream(manifest), Funnels.longFunnel());
        cached.forEach((long h) -> assertTrue(decoded.mightContain(h), "no false negatives"));
        var others = hashes(20_000); others.removeAll(cached);
        long falsePositives = others.longStream().filter(decoded::mightContain).count();
        assertTrue(falsePositives < others.size() * 0.02, "false positives " + falsePositives);
    }

    @Test void filterStaysWithinWhatThePaperPluginAccepts() throws Exception {
        byte[] manifest = bytes(ChunkCacheManager.manifestFilter(hashes(40_000)));
        // NebPaperConnection.readBloom: at most 3,071 longs plus a 6-byte header.
        assertTrue(manifest.length <= 6 + 3071 * 8, "manifest " + manifest.length);
        assertTrue(bytes(ChunkCacheManager.manifestFilter(new LongOpenHashSet())).length > 6);
    }
}
