package com.vidgrab.app;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pulls the first usable URL out of shared text ("شوف الفيديو ده https://… حلو"). */
public class UrlExtract {

    /** Zero-width and direction marks apps love to append to shared links. */
    private static final String INVISIBLE = "\u200b\u200c\u200d\u200e\u200f\u202a\u202b\u202c\u202d\u202e\u2060\ufeff\u00a0";

    private static final Pattern HTTP =
            Pattern.compile("https?://[^\\s<>\"'\\u0600-\\u06FF]+", Pattern.CASE_INSENSITIVE);

    private static final Pattern BARE = Pattern.compile(
            "(?<![\\w@./-])(?:www\\.)?(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z][a-z0-9]{1,23}(?::\\d+)?(?:/\\S*)?",
            Pattern.CASE_INSENSITIVE);

    private static final Set<String> FILE_EXT = new HashSet<String>(Arrays.asList(
            "mp4", "m4v", "mp3", "m4a", "webm", "mkv", "mov", "avi", "flv", "3gp", "ts", "m3u8",
            "jpg", "jpeg", "png", "gif", "webp", "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "zip", "rar", "apk", "txt", "csv", "svg", "heic"));

    /** Hosts whose links are short redirects that should be resolved before loading. */
    private static final Set<String> SHORTENERS = new HashSet<String>(Arrays.asList(
            "vm.tiktok.com", "vt.tiktok.com", "bit.ly", "t.co", "tinyurl.com",
            "goo.gl", "ow.ly", "is.gd", "buff.ly", "rebrand.ly", "cutt.ly", "shorturl.at",
            "fb.watch", "youtu.be", "pin.it", "s.id", "lnk.to", "t.ly"));

    public static String firstUrl(String text) {
        if (text == null) return null;
        // Raw first: shared HTML keeps its URL inside an href attribute.
        Matcher raw = HTTP.matcher(text);
        if (raw.find()) return trimTrailing(raw.group());

        String t = clean(text);
        if (t.length() == 0) return null;

        Matcher m = HTTP.matcher(t);
        if (m.find()) return trimTrailing(m.group());

        Matcher b = BARE.matcher(t);
        while (b.find()) {
            String candidate = trimTrailing(b.group());
            if (isUsableHost(candidate)) return "https://" + candidate;
        }
        return null;
    }

    /** Drops HTML tags, invisible marks and stray wrapping quotes. */
    public static String clean(String raw) {
        if (raw == null) return "";
        String s = raw;
        if (s.indexOf('<') >= 0) {
            s = s.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ");
            s = s.replaceAll("(?s)<[^>]*>", " ");
            s = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
                    .replace("&lt;", "<").replace("&gt;", ">");
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (INVISIBLE.indexOf(c) >= 0) {
                if (c == '\u00a0') sb.append(' ');
                continue;
            }
            sb.append(c);
        }
        return sb.toString().trim();
    }

    public static boolean isShortener(String url) {
        String host = Naming.hostOf(url);
        if (host.length() == 0) return false;
        return SHORTENERS.contains(host);
    }

    static boolean isUsableHost(String candidate) {
        if (candidate == null || candidate.length() < 4) return false;
        String host = candidate;
        int slash = host.indexOf('/');
        if (slash >= 0) host = host.substring(0, slash);
        int colon = host.indexOf(':');
        if (colon >= 0) host = host.substring(0, colon);
        int dot = host.lastIndexOf('.');
        if (dot < 0 || dot == host.length() - 1) return false;
        String tld = host.substring(dot + 1).toLowerCase(Locale.US);
        if (tld.length() < 2 || !tld.matches("[a-z]+")) return false;
        if (FILE_EXT.contains(tld)) return false;
        return true;
    }

    static String trimTrailing(String url) {
        if (url == null) return null;
        String s = url.trim();
        String cut = ".,;:!?)]}\"'،؛»«…<>";
        while (s.length() > 0 && cut.indexOf(s.charAt(s.length() - 1)) >= 0) {
            s = s.substring(0, s.length() - 1);
        }
        while (s.length() > 0 && INVISIBLE.indexOf(s.charAt(s.length() - 1)) >= 0) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}



