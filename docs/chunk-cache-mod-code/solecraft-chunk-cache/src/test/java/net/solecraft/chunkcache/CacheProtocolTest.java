package net.solecraft.chunkcache;

import net.solecraft.chunkcache.protocol.CacheProtocol;
import net.solecraft.chunkcache.protocol.CacheProtocol.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CacheProtocolTest {
    @Test void stableReadyWireFixture() throws Exception {
        byte[] bytes = CacheProtocol.frame(CacheProtocol.READY, 1, out -> {});
        assertEquals("02030000000000000001", HexFormat.of().formatHex(bytes));
        assertEquals(1, CacheProtocol.decode(bytes).session());
    }
    @Test void fullBodyAndReferenceRoundTrip() throws Exception {
        byte[] body = "terrain and lighting".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Entry entry = new Entry(-500, Integer.MAX_VALUE, CacheProtocol.hash(body));
        Frame full = CacheProtocol.decode(CacheProtocol.frame(CacheProtocol.FULL, 42, out -> CacheProtocol.writeBody(out, entry, body)));
        var input = CacheProtocol.input(full); assertEquals(entry, CacheProtocol.readEntry(input));
        assertArrayEquals(body, CacheProtocol.readBody(input, entry));
        Frame ref = CacheProtocol.decode(CacheProtocol.frame(CacheProtocol.REFERENCE, 42, out -> CacheProtocol.writeEntry(out, entry)));
        assertEquals(50, CacheProtocol.frame(CacheProtocol.REFERENCE, 42, out -> CacheProtocol.writeEntry(out, entry)).length);
        assertEquals(entry, CacheProtocol.readEntry(CacheProtocol.input(ref)));
    }
    @Test void rejectsUnsupportedVersionTruncationAndHugeCount() {
        assertThrows(IOException.class, () -> CacheProtocol.decode(new byte[9]));
        byte[] frame = CacheProtocol.frame(CacheProtocol.READY, 1, out -> {}); frame[0] = 1;
        assertThrows(IOException.class, () -> CacheProtocol.decode(frame));
        byte[] batch = CacheProtocol.frame(CacheProtocol.INVENTORY, 1, out -> out.writeShort(65535));
        assertThrows(IOException.class, () -> CacheProtocol.readEntries(CacheProtocol.input(CacheProtocol.decode(batch))));
    }
    @Test void bodyDigestMismatchCannotReplay() throws Exception {
        byte[] body = {1,2,3}; Entry entry = new Entry(0, 0, CacheProtocol.hash(body));
        byte[] frame = CacheProtocol.frame(CacheProtocol.FULL, 2, out -> CacheProtocol.writeBody(out, entry, body));
        frame[frame.length-1] ^= 1;
        var input = CacheProtocol.input(CacheProtocol.decode(frame)); CacheProtocol.readEntry(input);
        assertThrows(IOException.class, () -> CacheProtocol.readBody(input, entry));
    }
    @Test void rejectsTrailingBatchBytesAndOversizeControl() throws Exception {
        byte[] batch = CacheProtocol.frame(CacheProtocol.ACK, 1, out -> { out.writeShort(0); out.writeByte(1); });
        assertThrows(IOException.class, () -> CacheProtocol.readEntries(CacheProtocol.input(CacheProtocol.decode(batch))));
        assertThrows(IllegalArgumentException.class, () -> CacheProtocol.frame(CacheProtocol.ACK, 1, out -> out.write(new byte[8192])));
    }
    @Test void contextRoundTripAndBounds() throws Exception {
        Context context = new Context("world-uuid/epoch-1", "minecraft:overworld", -1, 4, 32);
        var frame = CacheProtocol.decode(CacheProtocol.frame(CacheProtocol.CONTEXT, 20, out -> CacheProtocol.writeContext(out, context)));
        assertEquals(context, CacheProtocol.readContext(CacheProtocol.input(frame)));
        assertThrows(IllegalArgumentException.class, () -> new Context("a", "b", 0, 0, 33));
    }
}
