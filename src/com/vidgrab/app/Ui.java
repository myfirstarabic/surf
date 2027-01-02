package com.vidgrab.app;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.widget.TextView;

/** Small styling helpers so the UI stays consistent without any library. */
public class Ui {
    // Surf palette: pale sea-glass surfaces, deep navy ink, teal accent.
    private static final int L_BG = 0xFFF4F8F9;
    private static final int L_BAR = 0xFFFAFBFD;
    private static final int L_CARD = 0xFFFFFFFF;
    private static final int L_CARD2 = 0xFFEDF1F3;
    private static final int L_LINE = 0xFFE4E9EC;
    private static final int L_TEXT = 0xFF142F44;
    private static final int L_MUTED = 0xFF6E7C84;
    private static final int L_ACCENT = 0xFF1D768D;

    // Private mode: the whole surface turns violet, not just the top bar.
    private static final int P_BG = 0xFFF7F2FF;
    private static final int P_BAR = 0xFFEFE6FF;
    private static final int P_CARD = 0xFFFCFAFF;
    private static final int P_CARD2 = 0xFFECE2FF;
    private static final int P_LINE = 0xFFDCCDFF;
    private static final int P_TEXT = 0xFF241A45;
    private static final int P_MUTED = 0xFF7A6C97;
    private static final int P_ACCENT = 0xFF6D4AFF;

    // Mutable on purpose: one switch flips every surface built after it.
    public static int BG = L_BG;
    public static int BAR = L_BAR;
    public static int CARD = L_CARD;
    public static int CARD2 = L_CARD2;
    public static int LINE = L_LINE;
    public static int TEXT = L_TEXT;
    public static int MUTED = L_MUTED;
    public static int ACCENT = L_ACCENT;
    public static final int OK = 0xFF1FA37A;
    public static final int ERR = 0xFFB4483C;
    public static final int WARN = 0xFFB8860B;
    /** The violet the private tab chip, line and shield use. */
    public static final int PRIVATE = 0xFF6D4AFF;

    private static boolean privateOn;

    public static boolean isPrivate() {
        return privateOn;
    }

    /** Flip the whole palette; views already built keep their colour until they are rebuilt. */
    public static void setPrivate(boolean on) {
        if (on == privateOn) return;
        privateOn = on;
        BG = on ? P_BG : L_BG;
        BAR = on ? P_BAR : L_BAR;
        CARD = on ? P_CARD : L_CARD;
        CARD2 = on ? P_CARD2 : L_CARD2;
        LINE = on ? P_LINE : L_LINE;
        TEXT = on ? P_TEXT : L_TEXT;
        MUTED = on ? P_MUTED : L_MUTED;
        ACCENT = on ? P_ACCENT : L_ACCENT;
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable round(int fill, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundStroke(int fill, int stroke, float radiusDp, Context c) {
        GradientDrawable d = round(fill, radiusDp, c);
        d.setStroke(Math.max(1, dp(c, 1)), stroke);
        return d;
    }

    /** A toast that follows the app's light theme instead of the phone's dark mode. */
    public static void toast(Context c, CharSequence msg) {
        if (msg == null || c == null) return;
        try {
            android.widget.Toast t = new android.widget.Toast(c);
            TextView v = label(c, msg.toString(), 14, TEXT, false);
            v.setPadding(dp(c, 16), dp(c, 11), dp(c, 16), dp(c, 11));
            v.setBackground(roundStroke(CARD, LINE, 14, c));
            v.setElevation(dp(c, 4));
            t.setView(v);
            t.setDuration(android.widget.Toast.LENGTH_SHORT);
            t.show();
        } catch (Throwable e) {
            try {
                android.widget.Toast.makeText(c, msg, android.widget.Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) { }
        }
    }

    public static TextView label(Context c, String text, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
}



