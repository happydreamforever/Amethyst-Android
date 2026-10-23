package cn.ussshenzhou.notenoughbandwidth.chunkcache;

import java.nio.ByteBuffer;
import java.security.*;

/** The NEB protocol carries a 64-bit key; hash every serialized terrain and light byte. */
public final class CacheDigest {
    public static final int MAX_BODY = 1024 * 1024;
    private CacheDigest() {}
    public static long hash(byte[] bytes) {
        try { return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(bytes)).getLong(); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
