package com.vidgrab.app;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Plain HttpURLConnection client: redirects, ranges, resume. No Android imports. */
public class Http {

    public static final String UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0.0.0 Mobile Safari/537.36";

    public static Map<String, String> headers(String cookie, String referer) {
        return headers(cookie, referer, "");
    }

    public static Map<String, String> headers(String cookie, String referer, String origin) {
        Map<String, String> h = new LinkedHashMap<String, String>();
        h.put("User-Agent", UA);
        h.put("Accept", "*/*");
        h.put("Accept-Language", "ar,en-US;q=0.8,en;q=0.6");
        if (referer != null && referer.length() > 0) h.put("Referer", referer);
        if (cookie != null && cookie.length() > 0) h.put("Cookie", cookie);
        if (origin != null && origin.length() > 0) {
            h.put("Origin", origin);
            h.put("Sec-Fetch-Site", "same-site");
            h.put("Sec-Fetch-Mode", "cors");
            h.put("Sec-Fetch-Dest", "empty");
        }
        return h;
    }

    public static class Resp {
        public int code;
        public byte[] bytes = new byte[0];
        public String finalUrl;
        public String contentType;
        /** Response headers as the server sent them (tee replay + 403 diagnostics). */
        public Map<String, String> headers = new LinkedHashMap<String, String>();
    }

    static HttpURLConnection connect(String url, Map<String, String> headers) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(20000);
        c.setReadTimeout(45000);
        c.setRequestProperty("Accept-Encoding", "identity");
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) c.setRequestProperty(e.getKey(), e.getValue());
            }
        }
        return c;
    }

    /**
     * One request with exactly the headers given: nothing added, nothing rewritten, redirects not
     * followed. Session-bound tokens are refused when any header differs, so the player's own
     * request has to be replayed as it was sent.
     */
    public static Resp getVerbatim(String url, Map<String, String> headers) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(20000);
        c.setReadTimeout(45000);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                c.setRequestProperty(e.getKey(), e.getValue());
            }
        }
        Resp r = new Resp();
        try {
            r.code = c.getResponseCode();
            r.finalUrl = url;
            r.contentType = c.getContentType();
            try {
                for (Map.Entry<String, java.util.List<String>> e : c.getHeaderFields().entrySet()) {
                    String k = e.getKey();
                    if (k == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                    r.headers.put(k, e.getValue().get(0));
                }
            } catch (Exception ignored) { }
            InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                int hint = c.getContentLength();
                ByteArrayOutputStream bos = new ByteArrayOutputStream(hint > 0 ? hint : 65536);
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                in.close();
                r.bytes = bos.toByteArray();
            }
        } finally {
            c.disconnect();
        }
        return r;
    }

    public static Resp get(String url, Map<String, String> headers) throws IOException {
        String cur = url;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = connect(cur, headers);
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("redirect without location");
                cur = M3u8.resolve(cur, loc);
                continue;
            }
            Resp r = new Resp();
            r.code = code;
            r.finalUrl = cur;
            r.contentType = c.getContentType();
            try {
                for (Map.Entry<String, java.util.List<String>> e : c.getHeaderFields().entrySet()) {
                    String k = e.getKey();
                    if (k == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                    r.headers.put(k, e.getValue().get(0));
                }
            } catch (Exception ignored) { }
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                // A segment is a megabyte or two: size the buffer up front so it is not grown and
                // copied a dozen times, and read it in 64 KB bites.
                int hint = c.getContentLength();
                ByteArrayOutputStream bos = new ByteArrayOutputStream(hint > 0 ? hint : 65536);
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                in.close();
                r.bytes = bos.toByteArray();
            }
            c.disconnect();
            return r;
        }
        throw new IOException("too many redirects");
    }

    public static String text(String url, Map<String, String> headers) throws IOException {
        Resp r = get(url, headers);
        if (r.code >= 400) throw new IOException("HTTP " + r.code);
        return new String(r.bytes, "UTF-8");
    }

    public static class Head {
        public int code;
        public long length = -1;
        public String contentType;
        public String finalUrl;
        public boolean acceptRanges;
        public boolean ok() { return code >= 200 && code < 400; }
    }

    /** Content-Length probe. Falls back to a one-byte ranged GET when HEAD is refused. */
    public static Head head(String url, Map<String, String> headers) {
        Head out = new Head();
        String cur = url;
        try {
            for (int hop = 0; hop < 6; hop++) {
                HttpURLConnection c = connect(cur, headers);
                c.setRequestMethod("HEAD");
                int code = c.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (loc == null) break;
                    cur = M3u8.resolve(cur, loc);
                    continue;
                }
                out.code = code;
                out.finalUrl = cur;
                out.contentType = c.getContentType();
                String ar = c.getHeaderField("Accept-Ranges");
                out.acceptRanges = ar != null && ar.toLowerCase(Locale.US).contains("bytes");
                long len = -1;
                try { len = c.getContentLengthLong(); } catch (Throwable t) { len = c.getContentLength(); }
                c.disconnect();
                if (code < 400 && len > 0) {
                    out.length = len;
                    return out;
                }
                break;
            }
        } catch (Exception ignored) { }
        if (out.length <= 0) {
            try {
                Map<String, String> h = new LinkedHashMap<String, String>(headers);
                h.put("Range", "bytes=0-0");
                HttpURLConnection c = connect(cur, h);
                int code = c.getResponseCode();
                out.code = code;
                out.finalUrl = cur;
                if (c.getContentType() != null) out.contentType = c.getContentType();
                if (code == 206) {
                    out.length = totalFromContentRange(c.getHeaderField("Content-Range"));
                    out.acceptRanges = true;
                } else if (code == 200) {
                    long len = -1;
                    try { len = c.getContentLengthLong(); } catch (Throwable t) { len = c.getContentLength(); }
                    out.length = len;
                }
                c.disconnect();
            } catch (Exception ignored) { }
        }
        return out;
    }

    /** True when the first bytes of a response look like an HTML page, not a file. */
    public static boolean looksLikeHtml(byte[] head) {
        if (head == null || head.length == 0) return false;
        int n = Math.min(head.length, 512);
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            int c = head[i] & 0xFF;
            if (c == 0) break;
            sb.append((char) c);
        }
        String t = sb.toString().trim().toLowerCase(java.util.Locale.US);
        while (t.startsWith("﻿")) t = t.substring(1).trim();
        if (t.length() == 0) return false;
        return t.startsWith("<!doctype html") || t.startsWith("<html")
                || t.startsWith("<?xml") && t.contains("<html")
                || t.startsWith("<head") || t.startsWith("<body")
                || t.contains("<html") && t.indexOf("<html") < 200;
    }

    public static class FileResult {
        public long bytes;
        public String finalUrl;
        public String contentType;
    }

    static long totalFromContentRange(String cr) {
        if (cr == null) return -1;
        int slash = cr.lastIndexOf('/');
        if (slash < 0) return -1;
        try { return Long.parseLong(cr.substring(slash + 1).trim()); } catch (NumberFormatException e) { return -1; }
    }

    /**
     * Downloads url into out, resuming from the current file length with a Range request.
     * Reports progress roughly every 300ms. Throws StopException on pause/cancel.
     */
    public static FileResult download(String url, Map<String, String> headers, File out,
                                      Progress p, Control c) throws IOException, StopException {
        long existing = out.exists() ? out.length() : 0;
        String cur = url;
        HttpURLConnection conn = null;
        int code = 0;
        for (int hop = 0; hop < 6; hop++) {
            Map<String, String> h = new LinkedHashMap<String, String>(headers);
            if (existing > 0) h.put("Range", "bytes=" + existing + "-");
            conn = connect(cur, h);
            code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                conn = null;
                if (loc == null) throw new IOException("redirect without location");
                cur = M3u8.resolve(cur, loc);
                continue;
            }
            break;
        }
        if (conn == null) throw new IOException("no connection");

        FileResult res = new FileResult();
        res.finalUrl = cur;
        res.contentType = conn.getContentType();

        if (code == 416) {
            conn.disconnect();
            res.bytes = existing;
            return res;
        }
        if (code >= 400) {
            conn.disconnect();
            throw new IOException("HTTP " + code);
        }

        long total;
        if (code == 206) {
            total = totalFromContentRange(conn.getHeaderField("Content-Range"));
            if (total <= 0) total = existing + conn.getContentLength();
        } else {
            existing = 0;
            total = conn.getContentLength();
        }

        RandomAccessFile raf = new RandomAccessFile(out, "rw");
        if (existing == 0) raf.setLength(0);
        raf.seek(existing);
        InputStream in = conn.getInputStream();
        byte[] buf = new byte[262144];
        long done = existing;
        long lastReport = 0;
        long lastBytes = done;
        long lastTime = System.currentTimeMillis();
        try {
            while (true) {
                c.check();
                int n = in.read(buf);
                if (n < 0) break;
                raf.write(buf, 0, n);
                done += n;
                long now = System.currentTimeMillis();
                if (now - lastReport > 300) {
                    long dt = now - lastTime;
                    if (dt <= 0) dt = 1;
                    long speed = (done - lastBytes) * 1000 / dt;
                    if (p != null) {
                        p.onProgress(done, total, Naming.prettySpeed(speed));
                        p.onSpeed(speed);
                    }
                    lastReport = now;
                    lastBytes = done;
                    lastTime = now;
                }
            }
            raf.getFD().sync();
        } finally {
            try { raf.close(); } catch (IOException ignored) { }
            try { in.close(); } catch (IOException ignored) { }
            conn.disconnect();
        }
        res.bytes = done;
        if (p != null) p.onProgress(done, total > 0 ? total : done, "");
        return res;
    }
}



