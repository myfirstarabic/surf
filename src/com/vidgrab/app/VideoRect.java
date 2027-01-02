package com.vidgrab.app;

/** The last video-element rect the page reported, in CSS pixels, plus its device pixel ratio. */
public class VideoRect {

    private static double left, top, width, height, dpr;
    private static long at;

    public static synchronized void set(double l, double t, double w, double h, double ratio) {
        left = l;
        top = t;
        width = w;
        height = h;
        dpr = ratio <= 0 ? 1 : ratio;
        at = System.currentTimeMillis();
    }

    public static synchronized void clear() {
        width = 0;
        height = 0;
        at = 0;
    }

    /** Fresh enough to crop to (the player may have moved since). */
    public static synchronized boolean fresh() {
        return width > 0 && height > 0 && System.currentTimeMillis() - at < 8000;
    }

    public static synchronized long ageMs() {
        return at == 0 ? Long.MAX_VALUE : System.currentTimeMillis() - at;
    }

    /** Converts to screen pixels, or null when nothing usable was reported. */
    public static synchronized RectSpec toScreen(int screenW, int screenH) {
        if (width <= 0 || height <= 0) return null;
        RectSpec r = RectSpec.fromCss(left, top, width, height, dpr, screenW, screenH);
        return r.usable() && !r.fullScreen(screenW, screenH) ? r : null;
    }

    public static synchronized String describe() {
        if (width <= 0) return "";
        return Math.round(width) + "×" + Math.round(height) + " css @" + dpr;
    }
}



