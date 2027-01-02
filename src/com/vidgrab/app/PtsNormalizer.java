package com.vidgrab.app;

import java.util.ArrayList;
import java.util.List;

/**
 * Timestamp normalisation and the pre-mux sample queue, kept out of the service so the rules can be
 * tested without a device.
 *
 * Rules (from the reference implementation):
 * - the first video sample defines the base; every timestamp becomes relative to it,
 * - audio that arrives before the first video is dropped,
 * - timestamps are monotonic per track (a late sample reuses the last one),
 * - samples that arrive before the muxer starts are queued up to a byte cap; past the cap they are
 *   dropped and counted instead of growing without bound.
 */
public final class PtsNormalizer {

    public static final int VIDEO = 0;
    public static final int AUDIO = 1;

    private final long[] lastPts = new long[2];
    private long baseUs = -1;
    private long pendingBytes;
    private final long pendingCap;
    private final List<Sample> pending = new ArrayList<Sample>();
    private int dropped;
    private boolean muxStarted;

    public static final class Sample {
        public boolean audio;
        public long ptsUs;
        public int flags;
        public int size;
    }

    public PtsNormalizer(long pendingCapBytes) {
        this.pendingCap = pendingCapBytes;
    }

    public boolean hasBase() {
        return baseUs >= 0;
    }

    public long base() {
        return baseUs;
    }

    public int dropped() {
        return dropped;
    }

    public int pendingCount() {
        return pending.size();
    }

    public long pendingBytes() {
        return pendingBytes;
    }

    public void muxStarted() {
        muxStarted = true;
    }

    /**
     * Normalises one sample. Returns null when the sample must be dropped (audio before the first
     * video, or a full queue). Otherwise returns the sample to write, or the queued copy.
     */
    public Sample accept(boolean audio, long presentationTimeUs, int size, int flags) {
        if (!audio && baseUs < 0) baseUs = presentationTimeUs;
        if (audio && baseUs < 0) return null;
        long t = presentationTimeUs - baseUs;
        if (t < 0) t = 0;
        int idx = audio ? AUDIO : VIDEO;
        if (t < lastPts[idx]) t = lastPts[idx];
        lastPts[idx] = t;

        Sample s = new Sample();
        s.audio = audio;
        s.ptsUs = t;
        s.size = size;
        s.flags = flags & 0x1;   // key frame only

        if (!muxStarted) {
            if (pendingBytes + size > pendingCap) {
                dropped++;
                return null;
            }
            pending.add(s);
            pendingBytes += size;
            return s;
        }
        return s;
    }

    /** Samples waiting for the muxer, in arrival order. */
    public List<Sample> takePending() {
        List<Sample> out = new ArrayList<Sample>(pending);
        pending.clear();
        pendingBytes = 0;
        return out;
    }

    public long lastPts(boolean audio) {
        return lastPts[audio ? AUDIO : VIDEO];
    }
}



