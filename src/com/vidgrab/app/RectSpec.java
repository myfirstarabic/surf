package com.vidgrab.app;

/**
 * The screen area a recording is cropped to. Pure math so it can be checked without a device:
 * it never returns a rect outside the screen, never one smaller than the minimum, and always
 * with even width and height (encoders reject odd dimensions).
 */
public class RectSpec {

    public int left;
    public int top;
    public int width;
    public int height;

    public static final int MIN = 64;

    public RectSpec(int left, int top, int width, int height) {
        this.left = left;
        this.top = top;
        this.width = width;
        this.height = height;
    }

    /** Clamps a drawn rect to the screen, keeps it above the minimum, and makes both sides even. */
    public static RectSpec normalize(int left, int top, int width, int height,
                                     int screenW, int screenH) {
        int l = Math.max(0, Math.min(left, screenW - 2));
        int t = Math.max(0, Math.min(top, screenH - 2));
        int w = Math.max(2, Math.min(width, screenW - l));
        int h = Math.max(2, Math.min(height, screenH - t));
        w -= w % 2;
        h -= h % 2;
        l -= l % 2;
        t -= t % 2;
        if (w < 2) w = 2;
        if (h < 2) h = 2;
        return new RectSpec(l, t, w, h);
    }

    /** True when this rect is usable for a crop (big enough and even). */
    public boolean usable() {
        return width >= MIN && height >= MIN && width % 2 == 0 && height % 2 == 0;
    }

    public boolean inside(int screenW, int screenH) {
        return left >= 0 && top >= 0 && width > 0 && height > 0
                && left + width <= screenW && top + height <= screenH;
    }

    /** True when the rect covers essentially the whole screen (not a real crop). */
    public boolean fullScreen(int screenW, int screenH) {
        return left <= 2 && top <= 2 && width >= screenW - 4 && height >= screenH - 4;
    }

    /** "720×1280" as it will be shown before recording. */
    public String describe() {
        return width + "×" + height;
    }

    public String save() {
        return left + "," + top + "," + width + "," + height;
    }

    /** Returns null for a missing or unusable saved value. */
    public static RectSpec parse(String s, int screenW, int screenH) {
        if (s == null || s.length() == 0) return null;
        String[] p = s.split(",");
        if (p.length != 4) return null;
        try {
            RectSpec r = new RectSpec(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()),
                    Integer.parseInt(p[2].trim()), Integer.parseInt(p[3].trim()));
            if (!r.usable() || !r.inside(screenW, screenH)) return null;
            return r;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Scales a rect measured in CSS pixels (a WebView video element) to screen pixels. */
    public static RectSpec fromCss(double left, double top, double width, double height,
                                   double devicePixelRatio, int screenW, int screenH) {
        double d = devicePixelRatio <= 0 ? 1 : devicePixelRatio;
        return normalize((int) Math.round(left * d), (int) Math.round(top * d),
                (int) Math.round(width * d), (int) Math.round(height * d), screenW, screenH);
    }
}



