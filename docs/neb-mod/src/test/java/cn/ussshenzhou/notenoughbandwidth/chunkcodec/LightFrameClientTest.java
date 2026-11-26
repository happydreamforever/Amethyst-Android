package cn.ussshenzhou.notenoughbandwidth.chunkcodec;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

class LightFrameClientTest {
    @Test void changedLightRebuildsExactlyAndAWrongBaseIsRefused() {
        Random random = new Random(5);
        byte[] base = new byte[LightFrame.ARRAY_BYTES];
        random.nextBytes(base);
        byte[] changed = base.clone();
        for (int i = 0; i < 60; i++) changed[random.nextInt(changed.length)] ^= (byte) (1 + random.nextInt(255));
        var update = new LightFrame.Update(new long[] {1 << 5, 1 << 3, 2, 0}, new byte[][] {changed, base});
        byte[] frame = LightFrame.encode(update, (kind, bit) -> kind == 0 ? base : null);
        var rebuilt = LightFrame.decode(frame, (kind, bit) -> kind == 0 ? base : null);
        assertArrayEquals(update.masks(), rebuilt.masks());
        assertArrayEquals(LightFrame.writeVanilla(update), LightFrame.writeVanilla(rebuilt));
        assertThrows(IllegalArgumentException.class, () -> LightFrame.decode(frame, (kind, bit) -> null));
        assertThrows(IllegalArgumentException.class, () -> LightFrame.decode(frame, (kind, bit) -> changed));
    }
}
