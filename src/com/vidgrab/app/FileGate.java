package com.vidgrab.app;

import java.util.Locale;

/** Decides whether a response is a real file or just a web page, and what to call it. */
public class FileGate {

    /** A page saved as a file is never a download: no explicit file name and an HTML body. */
    public static boolean isHtmlPage(String dispName, String contentType, byte[] head, String knownName) {
        if (dispName != null && dispName.length() > 0) return false;
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.US);
        int semi = ct.indexOf(';');
        if (semi >= 0) ct = ct.substring(0, semi).trim();
        boolean htmlType = ct.startsWith("text/html") || ct.startsWith("application/xhtml");
        boolean htmlBody = Http.looksLikeHtml(head);
        if (htmlType) return true;
        if (!htmlBody) return false;
        return !Naming.hasMediaExt(knownName == null ? "" : knownName);
    }

    /** A playlist or media segment by extension (query and fragment ignored). */
    public static boolean isMediaUrl(String url) {
        if (url == null || url.length() == 0) return false;
        String path = url.toLowerCase(Locale.US);
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        int h = path.indexOf('#');
        if (h >= 0) path = path.substring(0, h);
        String[] media = {".m3u8", ".m3u", ".mpd", ".ts", ".m4s", ".mp4", ".m4v", ".aac", ".m4a",
                ".webm", ".mkv", ".fmp4", ".cmfv", ".cmfa"};
        for (String e : media) {
            if (path.endsWith(e)) return true;
        }
        return false;
    }

    /** True when a body is an HLS playlist: text, never media. */
    public static boolean looksPlaylist(byte[] head) {
        if (head == null || head.length < 7) return false;
        int i = 0;
        if ((head[0] & 0xff) == 0xEF && (head[1] & 0xff) == 0xBB && (head[2] & 0xff) == 0xBF) i = 3;
        while (i < head.length && (head[i] == ' ' || head[i] == '\n' || head[i] == '\r' || head[i] == '\t')) i++;
        return startsWith(head, i, "#EXTM3U") || startsWith(head, i, "#EXTINF");
    }

    /** Container of a media body ("ts", "mp4", "webm", "flv", "audio", "ogg"), or "" when it is not media. */
    public static String mediaKind(byte[] h) {
        if (h == null || h.length < 4) return "";
        // MPEG-TS: a 0x47 sync byte, and the next packet boundary if we have that far.
        if ((h[0] & 0xff) == 0x47 && (h.length < 189 || (h[188] & 0xff) == 0x47)) return "ts";
        if (h.length >= 8) {
            String box = "" + (char) (h[4] & 0xff) + (char) (h[5] & 0xff)
                    + (char) (h[6] & 0xff) + (char) (h[7] & 0xff);
            if (box.equals("ftyp") || box.equals("styp") || box.equals("moof") || box.equals("moov")
                    || box.equals("sidx") || box.equals("mdat") || box.equals("emsg")
                    || box.equals("prft") || box.equals("free") || box.equals("skip")) return "mp4";
        }
        if ((h[0] & 0xff) == 0x1a && (h[1] & 0xff) == 0x45
                && (h[2] & 0xff) == 0xdf && (h[3] & 0xff) == 0xa3) return "webm";
        if (h[0] == 'F' && h[1] == 'L' && h[2] == 'V') return "flv";
        if (h[0] == 'O' && h[1] == 'g' && h[2] == 'g' && h[3] == 'S') return "ogg";
        if (h[0] == 'I' && h[1] == 'D' && h[2] == '3') return "audio";
        if ((h[0] & 0xff) == 0xff && (h[1] & 0xf6) == 0xf0) return "audio"; // ADTS AAC
        if ((h[0] & 0xff) == 0xff && (h[1] & 0xe0) == 0xe0) return "audio"; // MP3 frame
        return "";
    }

    public static boolean looksMedia(byte[] head) {
        return mediaKind(head).length() > 0;
    }

    /** Printable text (an error page, JSON, a playlist) rather than binary media. */
    public static boolean looksLikeText(byte[] head) {
        if (head == null || head.length == 0) return false;
        int n = Math.min(head.length, 256);
        int text = 0;
        for (int i = 0; i < n; i++) {
            int c = head[i] & 0xff;
            if (c == 9 || c == 10 || c == 13 || (c >= 0x20 && c < 0x7f)) text++;
        }
        return text * 100 / n > 90;
    }

    static boolean startsWith(byte[] b, int at, String s) {
        if (b == null || at < 0 || at + s.length() > b.length) return false;
        for (int i = 0; i < s.length(); i++) {
            if ((b[at + i] & 0xff) != s.charAt(i)) return false;
        }
        return true;
    }

    /** Best file name for a finished download: server name, then title, then the URL. */
    public static String nameFor(String dispName, String title, String url, String ext) {
        String base = dispName != null && dispName.length() > 0 ? dispName
                : (title != null && title.length() > 0 ? title : Naming.fromUrl(url));
        base = Naming.sanitize(base);
        if (base.length() > 70) base = base.substring(0, 70);
        return Naming.ensureExt(base, ext);
    }

    /** Extension to save with: content type, then the server name, then the URL. */
    public static String extFor(String contentType, String dispName, String url, String finalUrl) {
        String ext = Naming.extForContentType(contentType);
        if (ext != null && ext.length() > 0) return ext;
        ext = Naming.extFromUrl(dispName);
        if (ext.length() > 0) return ext;
        ext = Naming.extFromUrl(url);
        if (ext.length() > 0) return ext;
        ext = Naming.extFromUrl(finalUrl);
        if (ext.length() > 0) return ext;
        return "bin";
    }
}



