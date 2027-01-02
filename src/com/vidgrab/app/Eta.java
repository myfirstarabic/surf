package com.vidgrab.app;

/**
 * How much longer a download has left, worked out from the numbers a record already carries.
 *
 * A file download knows its total size, so the remainder is exact. An HLS job reports bytes but no
 * total, so the remainder is estimated from the average segment size so far — the estimate is
 * labelled by the same line either way, and it is never shown when the speed is unknown.
 */
public final class Eta {

    /** Shown instead of a number when there is nothing honest to show yet. */
    public static final String UNKNOWN = "جاري الحساب";

    /** "باقي 2:15", or {@link #UNKNOWN} while the speed or the size is still unknown. */
    public static String line(long done, long total, int segDone, int segTotal, long speed) {
        if (speed <= 0) return T.t(UNKNOWN);
        long remaining = remaining(done, total, segDone, segTotal);
        if (remaining < 0) return T.t(UNKNOWN);
        if (remaining == 0) return T.t("باقي لحظات");
        long secs = (remaining + speed - 1) / speed;      // round up: never promise 0:00
        if (secs < 1) secs = 1;
        return T.t("باقي ") + clock(secs);
    }

    /** Bytes left, or -1 when what we have cannot answer it. */
    static long remaining(long done, long total, int segDone, int segTotal) {
        if (total > 0 && done >= 0) {
            long r = total - done;
            return r > 0 ? r : 0;
        }
        // An HLS job has no byte total: use the average segment size seen so far.
        if (segTotal > 0 && segDone > 0 && done > 0) {
            long avg = done / segDone;
            long r = avg * (long) (segTotal - segDone);
            return r > 0 ? r : 0;
        }
        return -1;
    }

    /** 45s -> "أقل من دقيقة", 2:15, 1:05:30, or "2 يوم و 3 ساعة" for the very long ones. */
    static String clock(long secs) {
        if (secs < 60) return T.t("أقل من دقيقة");
        if (secs < 3600) {
            return String.format(java.util.Locale.US, "%d:%02d", secs / 60, secs % 60);
        }
        if (secs < 86400) {
            return String.format(java.util.Locale.US, "%d:%02d:%02d",
                    secs / 3600, (secs % 3600) / 60, secs % 60);
        }
        return (secs / 86400) + T.t(" يوم و ") + ((secs % 86400) / 3600) + T.t(" ساعة");
    }

    private Eta() { }
}
