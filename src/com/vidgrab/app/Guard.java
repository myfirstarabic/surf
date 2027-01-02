package com.vidgrab.app;

import android.content.Context;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The sites the user marked as not burnable. Flush leaves a protected site's tab open and its
 * cookies and storage alone; everything else is cleared the way it always was.
 *
 * Entries are bare hosts ("example.com"). An entry also covers its subdomains, so protecting
 * "example.com" protects "mail.example.com" too.
 */
public final class Guard {

    private static final String KEY = "protected_hosts";

    /** "https://www.Example.com/x?y", "example.com:443" and "example.com" all become "example.com". */
    public static String normalize(String urlOrHost) {
        String s = urlOrHost == null ? "" : urlOrHost.trim().toLowerCase(Locale.US);
        if (s.length() == 0) return "";
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        int at = s.indexOf('@');
        if (at >= 0) s = s.substring(at + 1);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        int hash = s.indexOf('#');
        if (hash >= 0) s = s.substring(0, hash);
        int colon = s.indexOf(':');
        if (colon >= 0) s = s.substring(0, colon);
        if (s.startsWith("www.")) s = s.substring(4);
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        if (s.indexOf(' ') >= 0) return "";
        if (s.indexOf('.') < 0 && !"localhost".equals(s)) return "";   // not a host
        return s;
    }

    public static Set<String> all(Context c) {
        Set<String> out = new HashSet<String>();
        try {
            for (String h : prefs(c).getStringSet(KEY, new HashSet<String>())) {
                String n = normalize(h);
                if (n.length() > 0) out.add(n);
            }
        } catch (Throwable ignored) { }
        return out;
    }

    public static int count(Context c) {
        return all(c).size();
    }

    /** True when this url or host is protected, by itself or through a parent entry. */
    public static boolean isProtected(Context c, String urlOrHost) {
        return covered(all(c), urlOrHost);
    }

    /** The same test against an already-loaded set. */
    public static boolean covered(Set<String> protect, String urlOrHost) {
        if (protect == null || protect.isEmpty()) return false;
        String h = normalize(urlOrHost);
        if (h.length() == 0) return false;
        for (String p : protect) {
            if (h.equals(p) || h.endsWith("." + p)) return true;
        }
        return false;
    }

    /** The entry that covers this host, or "" when it is not protected. */
    public static String covering(Context c, String urlOrHost) {
        String h = normalize(urlOrHost);
        if (h.length() == 0) return "";
        String best = "";
        for (String p : all(c)) {
            if ((h.equals(p) || h.endsWith("." + p)) && p.length() > best.length()) best = p;
        }
        return best;
    }

    public static boolean protect(Context c, String urlOrHost) {
        String h = normalize(urlOrHost);
        if (h.length() == 0) return false;
        Set<String> set = all(c);
        if (!set.add(h)) return false;
        save(c, set);
        return true;
    }

    public static boolean unprotect(Context c, String urlOrHost) {
        String h = normalize(urlOrHost);
        if (h.length() == 0) return false;
        Set<String> set = all(c);
        if (!set.remove(h)) return false;
        save(c, set);
        return true;
    }

    private static void save(Context c, Set<String> set) {
        prefs(c).edit().putStringSet(KEY, new HashSet<String>(set)).apply();
    }

    private static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("vidgrab", Context.MODE_PRIVATE);
    }

    private Guard() { }
}
