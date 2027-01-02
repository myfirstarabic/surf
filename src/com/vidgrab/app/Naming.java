package com.vidgrab.app;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.Locale;

/** File naming and human-readable size helpers. No Android dependencies. */
public class Naming {

    public static String sanitize(String name) {
        if (name == null) return "video";
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == '\\' || c == '/' || c == ':' || c == '*' || c == '?'
                    || c == '"' || c == '<' || c == '>' || c == '|') {
                sb.append('_');
            } else {
                sb.append(c);
            }
        }
        String s = sb.toString().trim();
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1).trim();
        if (s.length() > 110) {
            int dot = s.lastIndexOf('.');
            if (dot > 0 && s.length() - dot <= 6) {
                s = s.substring(0, 110 - (s.length() - dot)) + s.substring(dot);
            } else {
                s = s.substring(0, 110);
            }
        }
        if (s.length() == 0 || s.equals(".") || s.equals("..")) return "video";
        return s;
    }

    /** Bare host of a URL, without www. Returns "" when it cannot be parsed. */
    public static String hostOf(String url) {
        if (url == null) return "";
        try {
            java.net.URL u = new java.net.URL(url);
            String h = u.getHost();
            if (h == null) return "";
            if (h.startsWith("www.")) h = h.substring(4);
            return h;
        } catch (Exception e) {
            return "";
        }
    }

    /** mm:ss or h:mm:ss for a duration in milliseconds. */
    public static String prettyDuration(long ms) {
        if (ms <= 0) return "";
        long total = ms / 1000;
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    /** Pulls the last path segment out of a URL, decoded and sanitized. */
    public static String fromUrl(String url) {
        if (url == null) return "video";
        String u = url;
        int hash = u.indexOf('#');
        if (hash >= 0) u = u.substring(0, hash);
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        int slash = u.lastIndexOf('/');
        String last = slash >= 0 ? u.substring(slash + 1) : u;
        try {
            last = URLDecoder.decode(last, "UTF-8");
        } catch (UnsupportedEncodingException ignored) { }
        catch (IllegalArgumentException ignored) { }
        if (last.length() == 0) return "video";
        return sanitize(last);
    }

    public static String extForContentType(String ct) {
        if (ct == null) return null;
        String t = ct.toLowerCase(Locale.US);
        int semi = t.indexOf(';');
        if (semi >= 0) t = t.substring(0, semi).trim();
        if (t.equals("video/mp4") || t.equals("application/mp4")) return "mp4";
        if (t.equals("video/webm")) return "webm";
        if (t.equals("video/x-matroska") || t.equals("video/mkv")) return "mkv";
        if (t.equals("video/quicktime")) return "mov";
        if (t.equals("video/x-flv")) return "flv";
        if (t.equals("video/3gpp")) return "3gp";
        if (t.equals("video/mp2t")) return "ts";
        if (t.equals("audio/mpeg")) return "mp3";
        if (t.equals("audio/mp4")) return "m4a";
        if (t.equals("audio/aac")) return "aac";
        if (t.equals("audio/ogg")) return "ogg";
        if (t.equals("application/vnd.apple.mpegurl") || t.equals("application/x-mpegurl")) return "m3u8";
        if (t.equals("application/pdf")) return "pdf";
        if (t.equals("application/zip") || t.equals("application/x-zip-compressed")) return "zip";
        if (t.equals("application/x-rar-compressed") || t.equals("application/vnd.rar")) return "rar";
        if (t.equals("application/x-7z-compressed")) return "7z";
        if (t.equals("application/vnd.android.package-archive")) return "apk";
        if (t.equals("application/msword")) return "doc";
        if (t.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document")) return "docx";
        if (t.equals("application/vnd.ms-excel")) return "xls";
        if (t.equals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) return "xlsx";
        if (t.equals("application/vnd.ms-powerpoint")) return "ppt";
        if (t.equals("application/vnd.openxmlformats-officedocument.presentationml.presentation")) return "pptx";
        if (t.equals("application/epub+zip")) return "epub";
        if (t.equals("application/x-bittorrent")) return "torrent";
        if (t.equals("application/json")) return "json";
        if (t.equals("application/xml") || t.equals("text/xml")) return "xml";
        if (t.equals("text/plain")) return "txt";
        if (t.equals("text/csv")) return "csv";
        if (t.equals("text/vtt")) return "vtt";
        if (t.equals("application/x-subrip")) return "srt";
        if (t.equals("image/jpeg")) return "jpg";
        if (t.equals("image/png")) return "png";
        if (t.equals("image/gif")) return "gif";
        if (t.equals("image/webp")) return "webp";
        if (t.equals("image/svg+xml")) return "svg";
        return null;
    }

    /** File name a server asks for, from Content-Disposition. Empty when there is none. */
    public static String fileNameFromDisposition(String cd) {
        if (cd == null || cd.length() == 0) return "";
        String lower = cd.toLowerCase(Locale.US);
        int star = lower.indexOf("filename*=");
        if (star >= 0) {
            String rest = cd.substring(star + 10).trim();
            int semi = rest.indexOf(';');
            if (semi >= 0) rest = rest.substring(0, semi);
            rest = rest.trim();
            if (rest.startsWith("\"") || rest.startsWith("'")) rest = rest.substring(1);
            if (rest.endsWith("\"") || rest.endsWith("'")) rest = rest.substring(0, rest.length() - 1);
            int q1 = rest.indexOf("''");
            if (q1 >= 0) rest = rest.substring(q1 + 2);
            int q2 = rest.indexOf("'");
            if (q2 >= 0 && q2 < 12) rest = rest.substring(q2 + 1);
            try {
                rest = URLDecoder.decode(rest, "UTF-8");
            } catch (Exception ignored) { }
            String n = sanitize(rest);
            if (n.length() > 0) return n;
        }
        int idx = lower.indexOf("filename=");
        if (idx >= 0) {
            String rest = cd.substring(idx + 9).trim();
            if (rest.startsWith("\"")) {
                int end = rest.indexOf('"', 1);
                rest = end > 0 ? rest.substring(1, end) : rest.substring(1);
            } else {
                int semi = rest.indexOf(';');
                if (semi >= 0) rest = rest.substring(0, semi);
            }
            rest = rest.trim();
            try {
                rest = URLDecoder.decode(rest, "UTF-8");
            } catch (Exception ignored) { }
            return sanitize(rest);
        }
        return "";
    }

    /** Extension taken from the URL path, or "" when there is none worth using. */
    public static String extFromUrl(String url) {
        if (url == null) return "";
        String u = url;
        int hash = u.indexOf('#');
        if (hash >= 0) u = u.substring(0, hash);
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        int slash = u.lastIndexOf('/');
        String last = slash >= 0 ? u.substring(slash + 1) : u;
        int dot = last.lastIndexOf('.');
        if (dot < 0 || dot == last.length() - 1) return "";
        String ext = last.substring(dot + 1).toLowerCase(Locale.US);
        if (ext.length() < 1 || ext.length() > 5) return "";
        for (int i = 0; i < ext.length(); i++) {
            char c = ext.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'))) return "";
        }
        return ext;
    }

    /** True for content types that are video or audio. */
    public static boolean isMediaMime(String mime) {
        if (mime == null) return false;
        String t = mime.toLowerCase(Locale.US);
        int semi = t.indexOf(';');
        if (semi >= 0) t = t.substring(0, semi).trim();
        return t.startsWith("video/") || t.startsWith("audio/")
                || t.equals("application/vnd.apple.mpegurl") || t.equals("application/x-mpegurl")
                || t.equals("application/dash+xml") || t.equals("application/ogg");
    }

    /** Keeps an existing extension, otherwise appends ext (or bin). */
    public static String ensureExt(String name, String ext) {
        String base = sanitize(name);
        if (base.length() == 0) base = "ملف";
        int dot = base.lastIndexOf('.');
        if (dot > 0 && dot < base.length() - 1) {
            String have = base.substring(dot + 1);
            if (have.length() >= 1 && have.length() <= 5) return base;
        }
        if (ext == null || ext.length() == 0) ext = "bin";
        return base + "." + ext;
    }

    /** Short human label for a file type. */
    public static String typeLabel(String mime, String name) {
        String ext = extFromUrl(name);
        if (ext.length() == 0 && name != null) {
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot < name.length() - 1) ext = name.substring(dot + 1).toLowerCase(Locale.US);
        }
        if (mime != null && mime.toLowerCase(Locale.US).startsWith("image/")) return "صورة";
        if (ext.equals("pdf")) return "PDF";
        if (ext.equals("zip") || ext.equals("rar") || ext.equals("7z")) return "ملف مضغوط";
        if (ext.equals("apk")) return "تطبيق أندرويد";
        if (ext.equals("doc") || ext.equals("docx")) return "مستند وورد";
        if (ext.equals("xls") || ext.equals("xlsx")) return "جدول إكسل";
        if (ext.equals("ppt") || ext.equals("pptx")) return "عرض تقديمي";
        if (ext.equals("mp3") || ext.equals("m4a") || ext.equals("aac") || ext.equals("ogg") || ext.equals("wav")) return "صوت";
        if (ext.equals("jpg") || ext.equals("jpeg") || ext.equals("png") || ext.equals("gif")
                || ext.equals("webp") || ext.equals("svg")) return "صورة";
        if (ext.equals("txt") || ext.equals("csv") || ext.equals("json") || ext.equals("xml")) return "ملف نصي";
        if (ext.equals("epub")) return "كتاب إلكتروني";
        return "ملف";
    }

    /** True when the name already carries a media-ish extension. */
    public static boolean hasMediaExt(String name) {
        if (name == null) return false;
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return false;
        String ext = name.substring(dot + 1).toLowerCase(Locale.US);
        String[] ok = {"mp4", "webm", "mkv", "mov", "m4v", "flv", "3gp", "ts", "mp3", "m4a", "aac", "ogg", "wav"};
        for (String e : ok) if (e.equals(ext)) return true;
        return false;
    }

    /** Makes sure a file name ends in a usable media extension. */
    public static String withExtension(String name, String ext) {
        String base = sanitize(name);
        if (hasMediaExt(base)) return base;
        if (ext == null || ext.length() == 0) ext = "mp4";
        return base + "." + ext;
    }

    /** Strips a playlist extension and any query so a manifest name never names a media file. */
    public static String cleanBase(String name) {
        if (name == null) return "";
        String s = name.trim();
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        int h = s.indexOf('#');
        if (h >= 0) s = s.substring(0, h);
        s = s.trim();
        String[] manifests = {".m3u8", ".m3u", ".m3u9", ".mpd"};
        boolean cut = true;
        while (cut) {
            cut = false;
            String low = s.toLowerCase(Locale.US);
            for (String m : manifests) {
                if (low.endsWith(m)) {
                    s = s.substring(0, s.length() - m.length()).trim();
                    cut = true;
                }
            }
        }
        if (s.length() == 0) return "";
        return sanitize(s);
    }

    /** True when a name points at a playlist rather than a media file. */
    public static boolean isPlaylistName(String name) {
        if (name == null) return false;
        String low = name.toLowerCase(Locale.US);
        int q = low.indexOf('?');
        if (q >= 0) low = low.substring(0, q);
        return low.endsWith(".m3u8") || low.endsWith(".m3u") || low.endsWith(".mpd");
    }

    /** Short timestamp for generated names, e.g. 20261217-1830. */
    public static String stamp() {
        java.text.SimpleDateFormat f =
                new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US);
        return f.format(new java.util.Date());
    }

    public static String prettySize(long bytes) {
        if (bytes < 0) return "?";
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    public static String prettySpeed(long bytesPerSec) {
        if (bytesPerSec <= 0) return "";
        return prettySize(bytesPerSec) + "/s";
    }

    /** Strips a known extension so a better one can be appended. */
    public static String stripExt(String name) {
        int dot = name.lastIndexOf('.');
        if (dot > 0 && name.length() - dot <= 6) return name.substring(0, dot);
        return name;
    }
}



