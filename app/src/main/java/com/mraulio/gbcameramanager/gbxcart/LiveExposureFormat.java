package com.mraulio.gbcameramanager.gbxcart;

import java.util.Locale;

/** Human-readable exposure durations: microseconds, milliseconds or seconds. */
public final class LiveExposureFormat {
    private LiveExposureFormat() {}

    public static String format(int microseconds) {
        if (microseconds < 1000) return microseconds + " \u00b5s";
        if (microseconds < 1_000_000) {
            double milliseconds = microseconds / 1000.0;
            int decimals = milliseconds < 10 ? 2 : milliseconds < 100 ? 1 : 0;
            return trimmed(milliseconds, decimals) + " ms";
        }
        return trimmed(microseconds / 1_000_000.0, 2) + " s";
    }

    private static String trimmed(double value, int decimals) {
        String text = String.format(Locale.ROOT, "%." + decimals + "f", value);
        if (decimals > 0) {
            text = text.replaceAll("0+$", "");
            if (text.endsWith(".")) text = text.substring(0, text.length() - 1);
        }
        return text;
    }
}
