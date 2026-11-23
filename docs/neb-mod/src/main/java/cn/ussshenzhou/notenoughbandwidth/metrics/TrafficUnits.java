package cn.ussshenzhou.notenoughbandwidth.metrics;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Readable traffic units, matching the server plugin's console. Decimal: 1 KB = 1,000 bytes. */
public final class TrafficUnits {
    private TrafficUnits() {}

    public static String rate(double bytesPerSecond) {
        return amount(bytesPerSecond) + "/s";
    }

    public static String bytes(double bytes) {
        return amount(bytes);
    }

    private static String amount(double value) {
        if (value < 1000) return String.format(Locale.ROOT, "%.0f B", value);
        String[] units = {"KB", "MB", "GB", "TB"};
        int unit = -1;
        do { value /= 1000; unit++; } while (value >= 1000 && unit < units.length - 1);
        String pattern = value < 10 ? "%.2f %s" : value < 100 ? "%.1f %s" : "%.0f %s";
        return String.format(Locale.ROOT, pattern, value, units[unit]);
    }

    public static String duration(double seconds) {
        long total = Math.max(0, Math.round(seconds));
        if (total < 60) return total + "s";
        if (total < 3600) return String.format(Locale.ROOT, "%dm%02ds", total / 60, total % 60);
        return String.format(Locale.ROOT, "%dh%02dm", total / 3600, (total % 3600) / 60);
    }

    public static String clock(long epochMillis) {
        return new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date(epochMillis));
    }

    /** Peak of a window, marked ">=" while the session is shorter than the window. */
    public static String peak(TrafficMeter.Snapshot snapshot, int seconds, long startedMillis, boolean withTime) {
        TrafficMeter.Peak peak = snapshot.peak(seconds);
        String text = (snapshot.sessionSeconds() < seconds ? ">=" : "") + rate(peak.combinedBytesPerSecond());
        return withTime && peak.endSecond() > 0 ? text + " at " + clock(startedMillis + peak.endSecond() * 1000L) : text;
    }
}
