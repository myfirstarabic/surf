package com.vidgrab.app;

/** Turns a running byte counter into a bytes/second figure, throttled. */
public class Speed {
    private long lastBytes;
    private long lastTime;
    private long lastValue;

    /** Returns the new speed, or -1 when it is too early to report. */
    public long tick(long bytes) {
        long now = System.currentTimeMillis();
        if (lastTime == 0) {
            lastTime = now;
            lastBytes = bytes;
            return -1;
        }
        long dt = now - lastTime;
        if (dt < 600) return -1;
        long v = (bytes - lastBytes) * 1000L / dt;
        if (v < 0) v = 0;
        lastBytes = bytes;
        lastTime = now;
        lastValue = v;
        return v;
    }

    public long value() {
        return lastValue;
    }
}



