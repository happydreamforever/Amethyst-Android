package cn.ussshenzhou.notenoughbandwidth.chunkcodec;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class LightFrameClientTest {
    @Test void batchesRebuildExactlyAndAWrongBaseIsRefusedUntilAFreshOne() {
        Random random = new Random(5);
        byte[] base = new byte[LightFrame.ARRAY_BYTES];
        random.nextBytes(base);
        byte[] changed = base.clone();
        for (int i = 0; i < 60; i++) changed[random.nextInt(changed.length)] ^= (byte) (1 + random.nextInt(255));
        var update = new LightFrame.Update(new long[] {1 << 5, 1 << 3, 2, 0}, new byte[][] {changed, base});
        var entries = List.of(new LightFrame.Entry(-4, 100, update), new LightFrame.Entry(70000, -2, update));
        LightFrame.Source held = (x, z) -> (kind, bit) -> kind == 0 ? base : null;
        LightFrame.Sender sender = new LightFrame.Sender();
        LightFrame.Receiver receiver = new LightFrame.Receiver();
        for (int round = 0; round < 3; round++) {
            var rebuilt = receiver.read(sender.write(entries, held), held);
            assertEquals(2, rebuilt.size());
            for (int i = 0; i < 2; i++) {
                assertEquals(entries.get(i).x(), rebuilt.get(i).x());
                assertEquals(entries.get(i).z(), rebuilt.get(i).z());
                assertArrayEquals(LightFrame.writeVanilla(update), LightFrame.writeVanilla(rebuilt.get(i).update()));
            }
        }
        byte[] next = sender.write(entries, held);
        assertThrows(IllegalArgumentException.class, () -> receiver.read(next, (x, z) -> (kind, bit) -> changed));
        byte[] later = sender.write(entries, held);
        assertThrows(IllegalArgumentException.class, () -> receiver.read(later, held));
        assertArrayEquals(new int[] {70000, -2}, LightFrame.positions(later)[1]);
        sender.restart();
        assertEquals(2, receiver.read(sender.write(entries, held), held).size());
    }
}
