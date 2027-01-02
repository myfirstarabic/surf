package com.vidgrab.app;

import android.content.Context;

/**
 * Two-language UI text. The Arabic string is the key; the English table lives in Strings.MAP.
 * A string that is not in the table falls back to Arabic, so nothing ever renders blank.
 */
public class T {
    private static boolean en = false;

    public static void load(Context c) {
        en = "en".equals(Settings.language(c));
    }

    public static void setLang(Context c, String lang) {
        Settings.setLanguage(c, lang);
        en = "en".equals(lang);
    }

    public static boolean isEn() {
        return en;
    }

    /** Arabic source text in, the current language out. */
    public static String t(String ar) {
        if (!en || ar == null) return ar;
        String v = Strings.MAP.get(ar);
        return v == null ? ar : v;
    }

    /** For strings that are built on the spot and have no Arabic key worth keeping. */
    public static String t(String ar, String english) {
        return en ? english : ar;
    }
}



