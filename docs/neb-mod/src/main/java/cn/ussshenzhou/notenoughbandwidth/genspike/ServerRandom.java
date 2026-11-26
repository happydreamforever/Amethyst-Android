package cn.ussshenzhou.notenoughbandwidth.genspike;

/**
 * How the connected server computes random decimal numbers. Some server builds were compiled from decompiled
 * game code that lost a cast and round {@code nextDouble} to a float; the hidden world has to do the same to
 * generate the same terrain. While prediction runs for such a server, every random of that kind in this game
 * follows it (the difference, under one part in ten million, shows nowhere else).
 */
public final class ServerRandom {
    public static final int SINGLE_XOROSHIRO = 1, SINGLE_LEGACY = 2;
    /** The system property is for the generation probe, which has no server to ask. */
    private static volatile int flags = Integer.getInteger("neb.serverRandom", 0);

    private ServerRandom() {}

    public static boolean singleXoroshiro() { return (flags & SINGLE_XOROSHIRO) != 0; }

    public static boolean singleLegacy() { return (flags & SINGLE_LEGACY) != 0; }

    static void use(int serverFlags) { flags = serverFlags; }

    /** What a single-precision server returns for these 53 random bits. */
    public static double single(long bits) { return (double) ((float) bits * 1.110223E-16F); }
}
