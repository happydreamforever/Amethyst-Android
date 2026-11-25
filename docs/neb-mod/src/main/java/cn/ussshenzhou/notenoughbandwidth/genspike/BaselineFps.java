package cn.ussshenzhou.notenoughbandwidth.genspike;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;

/** Samples the client frame rate once a second while the hidden generator runs (no-op on a dedicated server). */
final class BaselineFps {
    private final java.util.List<Integer> samples = new java.util.concurrent.CopyOnWriteArrayList<>();
    private volatile boolean running = true;

    static BaselineFps create() {
        BaselineFps fps = new BaselineFps();
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            Thread t = new Thread(() -> {
                while (fps.running) {
                    try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                    fps.samples.add(Sampler.fps());
                }
            }, "neb-baseline-fps");
            t.setDaemon(true); t.start();
        }
        return fps;
    }

    void reset() { samples.clear(); }

    String summary() {
        if (samples.isEmpty()) return "n/a";
        int min = Integer.MAX_VALUE; long sum = 0;
        for (int s : samples) { min = Math.min(min, s); sum += s; }
        return "avg " + sum / samples.size() + " min " + min + " (" + samples.size() + " samples)";
    }

    private static final class Sampler {
        static int fps() { return net.minecraft.client.MinecraftClient.getInstance().getCurrentFps(); }
    }
}
