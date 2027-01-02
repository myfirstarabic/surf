package com.vidgrab.app;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * Byte-level guard: a playlist is text and can never be media, so its bytes must never reach a
 * saved file. Everything that fetches a "segment" or finishes a download passes through here.
 */
public class MediaGuard {

    /** Bytes read to recognise a body. */
    public static final int HEAD = 512;

    public static byte[] head(File f) {
        byte[] buf = new byte[HEAD];
        int n = 0;
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                n = in.read(buf);
            } finally {
                try { in.close(); } catch (IOException ignored) { }
            }
        } catch (IOException e) {
            return new byte[0];
        }
        if (n <= 0) return new byte[0];
        byte[] out = new byte[n];
        System.arraycopy(buf, 0, out, 0, n);
        return out;
    }

    /** A segment body that turns out to be a playlist means the link or the token is wrong. */
    public static void checkSegment(byte[] data, String url) throws IOException {
        if (FileGate.looksPlaylist(data)) {
            throw new IOException("السيرفر رجّع قائمة بلاي‌ليست بدل مقطع (" + shortUrl(url)
                    + ") — اللينك غالبًا محتاج تجديد");
        }
    }

    /** A segment body that is not media at all is refused before it is written. */
    public static void checkMedia(byte[] data, String url) throws IOException {
        checkSegment(data, url);
        if (data == null || data.length == 0) {
            throw new IOException("السيرفر رجّع مقطع فاضي من " + shortUrl(url));
        }
        if (!FileGate.looksMedia(data)) {
            throw new IOException("المقطع مش فيديو (" + describe(data) + ") من " + shortUrl(url));
        }
    }

    /** A finished file with no media in it is deleted instead of being saved. */
    public static void checkFinished(File f) throws IOException {
        byte[] head = head(f);
        if (FileGate.looksPlaylist(head)) {
            throw new IOException("اللي اتحمّل قائمة بلاي‌ليست مش فيديو، فاتحذف");
        }
        if (f.length() <= 0) throw new IOException("الملف فاضي");
        if (!FileGate.looksMedia(head)) {
            throw new IOException("الملف اللي نزل مش فيديو (" + describe(head) + ")");
        }
    }

    public static String describe(byte[] head) {
        String kind = FileGate.mediaKind(head);
        if (kind.length() > 0) return kind;
        if (FileGate.looksLikeText(head)) return "نص";
        return "نوع مش معروف";
    }

    static String shortUrl(String u) {
        if (u == null) return "?";
        int q = u.indexOf('?');
        String s = q > 0 ? u.substring(0, q) : u;
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }
}



