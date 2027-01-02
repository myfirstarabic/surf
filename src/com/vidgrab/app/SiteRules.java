package com.vidgrab.app;

import java.net.URLDecoder;
import java.util.Locale;

/**
 * Per-site behaviour that the generic browser path gets wrong.
 *
 * TikTok: the mobile web page pushes you into the app, and the app links (snssdk1128://, intent://)
 * either bounce out of the in-app browser or land on a blank page when the app is missing. The
 * desktop page plays in a plain WebView, so TikTok hosts get the desktop UA, and app links are kept
 * inside the app instead of being handed to another app.
 */
public final class SiteRules {

    public static boolean isTikTok(String url) {
        String host = hostOf(url);
        return host.equals("tiktok.com") || host.endsWith(".tiktok.com");
    }

    /** Desktop layout is what actually plays in a WebView. */
    public static boolean prefersDesktopUa(String url) {
        return isTikTok(url);
    }

    /** A link that a page or a share sheet uses to open the native TikTok app. */
    public static boolean isAppLink(String url) {
        if (url == null) return false;
        String low = url.toLowerCase(Locale.US);
        if (low.startsWith("snssdk1128://") || low.startsWith("snssdk1233://")
                || low.startsWith("tiktok://") || low.startsWith("aweme://")) {
            return true;
        }
        if (low.startsWith("intent:")) {
            return low.contains("tiktok") || low.contains("snssdk") || low.contains("musically")
                    || low.contains("zhiliao");
        }
        return false;
    }

    /**
     * The https page an app link stands for, or null when it carries none.
     * Order: S.browser_fallback_url, then scheme=https with the intent's own URL.
     */
    public static String httpsFromAppLink(String url) {
        if (!isAppLink(url)) return null;
        String low = url.toLowerCase(Locale.US);
        if (low.startsWith("intent:")) return httpsFromIntent(url);
        // snssdk1128://aweme/detail/<id> -> a web page we can at least try.
        String id = lastPathNumber(url);
        if (id != null) return "https://www.tiktok.com/@i/video/" + id;
        return null;
    }

    /**
     * The web page any intent:// link stands for, whatever app it belongs to. Netflix and friends
     * send intent://www.site.com/…;scheme=https, and that page is what belongs in the history.
     * Null when the link carries no web page at all.
     */
    public static String httpsFromIntent(String url) {
        if (url == null) return null;
        String low = url.toLowerCase(Locale.US);
        if (!low.startsWith("intent:")) return null;
        String fb = param(url, "S.browser_fallback_url");
        if (fb != null && fb.startsWith("http")) return fb;
        String scheme = param(url, "scheme");
        int hash = url.indexOf('#');
        String body = hash > 0 ? url.substring(0, hash) : url;
        if (body.startsWith("intent://")) body = body.substring("intent://".length());
        else if (body.startsWith("intent:")) body = body.substring("intent:".length());
        if (body.startsWith("//")) body = body.substring(2);
        if (body.length() == 0 || !body.contains(".")) return null;
        if (scheme == null || scheme.length() == 0) scheme = "https";
        if (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https")) return null;
        return scheme.toLowerCase(Locale.US) + "://" + body;
    }

    /** A bare TikTok share text like "… https://vm.tiktok.com/ZMabc/ …" already goes through UrlExtract. */
    public static String hostOf(String url) {
        if (url == null) return "";
        try {
            String u = url;
            int scheme = u.indexOf("://");
            if (scheme >= 0) u = u.substring(scheme + 3);
            int slash = u.indexOf('/');
            if (slash >= 0) u = u.substring(0, slash);
            int at = u.indexOf('@');
            if (at >= 0) u = u.substring(at + 1);
            int colon = u.indexOf(':');
            if (colon >= 0) u = u.substring(0, colon);
            return u.toLowerCase(Locale.US);
        } catch (Exception e) {
            return "";
        }
    }

    static String param(String url, String key) {
        int i = url.indexOf(key + "=");
        if (i < 0) return null;
        int start = i + key.length() + 1;
        int end = url.indexOf(';', start);
        String raw = end > start ? url.substring(start, end) : url.substring(start);
        try {
            return URLDecoder.decode(raw, "UTF-8");
        } catch (Exception e) {
            return raw;
        }
    }

    static String lastPathNumber(String url) {
        if (url == null) return null;
        StringBuilder digits = new StringBuilder();
        for (int i = url.length() - 1; i >= 0; i--) {
            char c = url.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.insert(0, c);
            } else {
                if (digits.length() >= 6) return digits.toString();
                digits.setLength(0);
                if (c == '/' || c == '?') {
                    // keep scanning: ids can sit earlier in the path
                }
            }
        }
        return digits.length() >= 6 ? digits.toString() : null;
    }

    private SiteRules() { }
}



