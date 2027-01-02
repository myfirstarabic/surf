package com.vidgrab.app;

/**
 * The rule that decides whether a finished file counts as a success. Pure so it can be tested
 * without a device: a track alone is not enough, real samples are required.
 */
public class MediaPolicy {

    public static final int MIN_BYTES = 100 * 1024;
    public static final long MIN_ELAPSED_MS = 1500;

    /** Null when the file may be called "تم"; otherwise the concrete reason it may not. */
    public static String check(int frames, long durationMs, int width, int height,
                              long bytes, long elapsedMs) {
        if (bytes <= 0) return "الملف فاضي";
        if (frames < 0) return "الملف مش مقروء كميديا";
        if (frames == 0) return "مفيش ولا فريم في الملف (0)";
        if (durationMs <= 0) return "مدة الفيديو صفر (الملف ما اتقفلش صح)";
        if (width <= 0 || height <= 0) return "أبعاد الفيديو صفر";
        if (elapsedMs >= MIN_ELAPSED_MS && bytes < MIN_BYTES) {
            return "الملف صغير جدًا (" + bytes + " بايت لـ" + (elapsedMs / 1000) + " ثانية)";
        }
        return null;
    }
}



