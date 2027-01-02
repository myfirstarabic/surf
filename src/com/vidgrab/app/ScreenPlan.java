package com.vidgrab.app;

import java.util.Locale;

/** Output geometry and bitrate for screen recording, kept pure so it can be tested. */
public class ScreenPlan {

    public static final int AUDIO_SILENT = 0;
    public static final int AUDIO_APP = 1;
    public static final int AUDIO_MIC = 2;
    public static final int AUDIO_SILENT_BLOCKED = 3;
    public static final int AUDIO_SILENT_FAILED = 4;

    /** Keeps the requested height but never upscales past the screen. */
    public static int[] size(int screenW, int screenH, int targetHeight) {
        if (screenW <= 0 || screenH <= 0) return new int[]{1280, 720};
        int w = screenW;
        int h = screenH;
        if (h > targetHeight) {
            w = Math.round(screenW * (targetHeight / (float) screenH));
            h = targetHeight;
        }
        if (w % 2 != 0) w--;
        if (h % 2 != 0) h--;
        if (w < 2) w = 2;
        if (h < 2) h = 2;
        return new int[]{w, h};
    }

    public static int bitrateFor(int height) {
        if (height >= 1080) return 6000000;
        if (height >= 720) return 3500000;
        if (height >= 480) return 1500000;
        return 900000;
    }

    public static int fps() {
        return 30;
    }

    public static long expectedBytes(int bitrate, long seconds) {
        return (long) (bitrate / 8.0 * seconds);
    }

    public static String audioLabel(int state) {
        if (state == AUDIO_APP) return "صوت التطبيق";
        if (state == AUDIO_MIC) return "مايك";
        if (state == AUDIO_SILENT_BLOCKED) return "ساكت — الموقع مانع التسجيل";
        if (state == AUDIO_SILENT_FAILED) return "ساكت — الصوت مشتغلش";
        return "ساكت";
    }

    public static String describe(int w, int h, int bitrate) {
        return String.format(Locale.US, "%dx%d · %.1f Mbps", w, h, bitrate / 1000000.0);
    }
}



