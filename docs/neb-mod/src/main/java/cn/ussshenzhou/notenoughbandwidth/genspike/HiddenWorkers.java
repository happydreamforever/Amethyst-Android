package cn.ussshenzhou.notenoughbandwidth.genspike;

import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.util.thread.NameableExecutor;

/**
 * The hidden world's own few low-priority threads. Vanilla generation uses the game's one pool of workers,
 * which also builds the terrain the player sees; preparing terrain must never make the real world appear
 * later, so threads working for the hidden world are given this pool instead
 * ({@link cn.ussshenzhou.notenoughbandwidth.mixin.HiddenWorkerMixin}).
 */
public final class HiddenWorkers {
    private static final ThreadLocal<Boolean> HIDDEN = new ThreadLocal<>();
    private static final AtomicInteger NAMES = new AtomicInteger();
    private static NameableExecutor executor;

    private HiddenWorkers() {}

    /** Marks the calling thread as working for the hidden world. */
    public static void mark() { HIDDEN.set(Boolean.TRUE); }

    public static boolean onHiddenThread() { return HIDDEN.get() != null; }

    /** Few threads: about half the processor cores stay free for the game even while the hidden world is busy. */
    static int threads(int processors) { return Math.max(1, Math.min(3, processors / 2 - 1)); }

    public static synchronized NameableExecutor executor() {
        if (executor == null) {
            executor = new NameableExecutor(new ForkJoinPool(threads(Runtime.getRuntime().availableProcessors()), Worker::new,
                (thread, failure) -> org.slf4j.LoggerFactory.getLogger("NEB-Baseline").warn("[NEB-BASE] worker failed: {}", failure.toString()), true));
        }
        return executor;
    }

    private static final class Worker extends ForkJoinWorkerThread {
        Worker(ForkJoinPool pool) {
            super(pool);
            setName("neb-baseline-worker-" + NAMES.incrementAndGet());
            setPriority(Thread.MIN_PRIORITY);
            setDaemon(true);
        }

        @Override protected void onStart() {
            super.onStart();
            mark();
        }
    }
}
