package com.vidgrab.app;

import android.content.Context;
import android.content.SharedPreferences;

/** User-tunable connection counts, remembered between runs. */
public class Settings {
    public static final int DEFAULT_THREADS = 8;
    public static final int MIN_THREADS = 1;
    public static final int MAX_THREADS = 16;

    /** The last rect the user drew or the page reported, saved as l,t,w,h. */
    public static String savedRect(Context c) {
        return prefs(c).getString("saved_rect", "");
    }

    public static void setSavedRect(Context c, String v) {
        prefs(c).edit().putString("saved_rect", v == null ? "" : v).apply();
    }

    /**
     * Proof build: record video only. An expected audio track that never delivers is the leading
     * hypothesis for a muxer that never starts, so the audio track is off until frames are proven.
     */
    /** Per-site "compatible mode": no overlay hiding and no navigation guard on this host. */
    public static boolean compatMode(Context c, String host) {
        String h = host == null ? "" : host.toLowerCase(java.util.Locale.US);
        if (h.length() == 0) return false;
        return prefs(c).getStringSet("compat_hosts", new java.util.HashSet<String>()).contains(h);
    }

    public static void setCompatMode(Context c, String host, boolean on) {
        String h = host == null ? "" : host.toLowerCase(java.util.Locale.US);
        if (h.length() == 0) return;
        java.util.Set<String> set = new java.util.HashSet<>(
                prefs(c).getStringSet("compat_hosts", new java.util.HashSet<String>()));
        if (on) set.add(h); else set.remove(h);
        prefs(c).edit().putStringSet("compat_hosts", set).apply();
    }

    /** Allow DRM playback on the known streaming sites without asking every time. */
    public static boolean drmAuto(Context c) {
        return prefs(c).getBoolean("drm_auto", true);
    }

    public static void setDrmAuto(Context c, boolean v) {
        prefs(c).edit().putBoolean("drm_auto", v).apply();
    }

    /** Whether the in-page download button is injected next to the main video. */
    public static boolean pageButton(Context c) {
        return prefs(c).getBoolean("page_button", true);
    }

    public static void setPageButton(Context c, boolean v) {
        prefs(c).edit().putBoolean("page_button", v).apply();
    }

    /** UI language: "ar" (default) or "en". */
    public static String language(Context c) {
        return "en".equals(prefs(c).getString("lang", "ar")) ? "en" : "ar";
    }

    public static void setLanguage(Context c, String v) {
        prefs(c).edit().putString("lang", "en".equals(v) ? "en" : "ar").apply();
    }

    /** Whether the user wants the floating bubble. Survives updates and reinstalls of the app. */
    public static boolean bubbleEnabled(Context c) {
        return prefs(c).getBoolean("bubble_enabled", false);
    }

    public static void setBubbleEnabled(Context c, boolean v) {
        prefs(c).edit().putBoolean("bubble_enabled", v).apply();
    }

    public static boolean videoOnlyRecording(Context c) {
        return prefs(c).getBoolean("video_only", true);
    }

    public static void setVideoOnlyRecording(Context c, boolean v) {
        prefs(c).edit().putBoolean("video_only", v).apply();
    }

    /** Whether the "appear over other apps" permission is still granted. */
    public static boolean canDrawOverlays(Context c) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                return android.provider.Settings.canDrawOverlays(c);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int bubbleX(Context c) {
        return prefs(c).getInt("bubble_x", 24);
    }

    public static int bubbleY(Context c) {
        return prefs(c).getInt("bubble_y", 220);
    }

    public static void setBubblePos(Context c, int x, int y) {
        prefs(c).edit().putInt("bubble_x", x).putInt("bubble_y", y).apply();
    }

    /** True once a direct manifest fetch was refused, so tee is the suggested route. */
    public static boolean teeSuggested(Context c) {
        return prefs(c).getBoolean("tee_suggested", false);
    }

    public static void setTeeSuggested(Context c, boolean v) {
        prefs(c).edit().putBoolean("tee_suggested", v).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("vidgrab", Context.MODE_PRIVATE);
    }

    public static int threads(Context c) {
        return clamp(prefs(c).getInt("threads", DEFAULT_THREADS));
    }

    public static void setThreads(Context c, int v) {
        prefs(c).edit().putInt("threads", clamp(v)).apply();
    }

    /** HLS segment concurrency: the same setting, scaled down a little. */
    public static int hlsConnections(Context c) {
        int t = threads(c);
        if (t <= 2) return t;
        int v = Math.round(t * 6f / 8f);
        if (v < 2) v = 2;
        if (v > 8) v = 8;
        return v;
    }

    /** Recording resolution choices, in the order they appear in settings. */
    public static final int[] REC_HEIGHTS = {1080, 720, 480, 360};
    public static final int DEFAULT_HEIGHT = 720;

    public static int recHeight(Context c) {
        int v = prefs(c).getInt("rec_height", DEFAULT_HEIGHT);
        for (int h : REC_HEIGHTS) if (h == v) return v;
        return DEFAULT_HEIGHT;
    }

    public static void setRecHeight(Context c, int v) {
        for (int h : REC_HEIGHTS) {
            if (h == v) {
                prefs(c).edit().putInt("rec_height", v).apply();
                return;
            }
        }
        prefs(c).edit().putInt("rec_height", DEFAULT_HEIGHT).apply();
    }

    public static String heightLabel(int h) {
        if (h == 1080) return T.t("١٠٨٠ (أعلى)");
        if (h == 720) return T.t("٧٢٠ (افتراضي)");
        if (h == 480) return T.t("٤٨٠");
        return T.t("٣٦٠");
    }

    public static final int AUDIO_APP = 0;
    public static final int AUDIO_MIC = 1;
    public static final int AUDIO_NONE = 2;

    public static int screenAudio(Context c) {
        int v = prefs(c).getInt("screen_audio", AUDIO_APP);
        return v < 0 || v > 2 ? AUDIO_APP : v;
    }

    public static void setScreenAudio(Context c, int v) {
        prefs(c).edit().putInt("screen_audio", v < 0 || v > 2 ? AUDIO_APP : v).apply();
    }

    public static String screenAudioLabel(int v) {
        if (v == AUDIO_MIC) return T.t("مايك");
        if (v == AUDIO_NONE) return T.t("ساكت");
        return T.t("صوت التطبيق (لو مسموح)");
    }

    /** Recording size cap in megabytes; 0 means no cap. */
    public static int sizeCapMb(Context c) {
        return prefs(c).getInt("size_cap_mb", 0);
    }

    public static void setSizeCapMb(Context c, int v) {
        prefs(c).edit().putInt("size_cap_mb", Math.max(0, v)).apply();
    }

    /**
     * Nothing is blocked by default any more: the user decides. The blocker only runs when they
     * turn it on (globally here, or per site from the page menu).
     */
    /** HTTPS only: plain http is upgraded before it loads. */
    public static boolean httpsOnly(Context c) {
        return prefs(c).getBoolean("https_only", true);
    }

    public static void setHttpsOnly(Context c, boolean v) {
        prefs(c).edit().putBoolean("https_only", v).apply();
    }

    public static boolean blockerOn(Context c) {
        // On unless the user turned it off: a browser that ships with ads is not what was asked for.
        return prefs(c).getBoolean("blocker", true);
    }

    public static void setBlockerOn(Context c, boolean v) {
        prefs(c).edit().putBoolean("blocker", v).apply();
    }

    public static boolean siteOff(Context c, String host) {
        if (host == null || host.length() == 0) return false;
        return prefs(c).getStringSet("blocker_off", new java.util.HashSet<String>()).contains(host);
    }

    public static void setSiteOff(Context c, String host, boolean off) {
        if (host == null || host.length() == 0) return;
        java.util.Set<String> cur = new java.util.HashSet<String>(
                prefs(c).getStringSet("blocker_off", new java.util.HashSet<String>()));
        if (off) cur.add(host);
        else cur.remove(host);
        prefs(c).edit().putStringSet("blocker_off", cur).apply();
    }

    public static boolean desktopMode(Context c) {
        return prefs(c).getBoolean("desktop", false);
    }

    public static void setDesktopMode(Context c, boolean v) {
        prefs(c).edit().putBoolean("desktop", v).apply();
    }

    static int clamp(int v) {
        if (v < MIN_THREADS) return MIN_THREADS;
        if (v > MAX_THREADS) return MAX_THREADS;
        return v;
    }
}



