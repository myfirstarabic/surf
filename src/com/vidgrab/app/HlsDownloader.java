package com.vidgrab.app;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Downloads an HLS media playlist into one file. Segments are fetched in parallel,
 * each written to its own part file, then concatenated in playlist order.
 */
public class HlsDownloader {

    public static final int DEFAULT_CONNECTIONS = 6;

    private final Map<String, String> headers;
    private final Map<String, byte[]> keyCache = new HashMap<String, byte[]>();

    /** Where the playlist came from, so an expired segment URL can be refreshed mid-job. */
    private String playlistUrl;
    private volatile M3u8 live;
    private volatile List<M3u8.Segment> segs;
    private final java.util.concurrent.atomic.AtomicInteger refreshes =
            new java.util.concurrent.atomic.AtomicInteger(0);

    public HlsDownloader(Map<String, String> headers) {
        this.headers = headers;
    }

    /** Enables playlist refresh: expired CDN segments (403/404) are re-resolved and retried. */
    public HlsDownloader refreshFrom(String playlistUrl) {
        this.playlistUrl = playlistUrl;
        return this;
    }

    public static boolean expired(IOException e) {
        String m = e == null || e.getMessage() == null ? "" : e.getMessage();
        return m.contains("HTTP 403") || m.contains("HTTP 404") || m.contains("HTTP 410")
                || m.contains("HTTP 401");
    }

    /** Fetches and parses a playlist URL. */
    /** Same as load(), for a playlist body that came from somewhere else (the page's own fetch). */
    public static M3u8 loadText(String text, String baseUrl) throws IOException {
        if (text == null || (!text.contains("#EXTM3U") && !text.contains("#EXTINF"))) {
            throw new IOException("not a playlist");
        }
        return M3u8.parse(text, baseUrl);
    }

    public static M3u8 load(String url, Map<String, String> headers) throws IOException {
        Http.Resp r = Http.get(url, headers);
        if (r.code >= 400) throw new IOException("HTTP " + r.code);
        String text = new String(r.bytes, "UTF-8");
        String base = r.finalUrl != null ? r.finalUrl : url;
        if (!text.contains("#EXTM3U") && !text.contains("#EXTINF")) {
            throw new IOException("not a playlist");
        }
        return M3u8.parse(text, base);
    }

    static File partFile(File dir, int i) {
        return new File(dir, String.format(Locale.US, "seg%05d.done", i));
    }

    static File tmpPart(File dir, int i) {
        return new File(dir, String.format(Locale.US, "seg%05d.tmp", i));
    }

    public static int countDone(File dir, int total) {
        int n = 0;
        for (int i = 0; i < total; i++) if (partFile(dir, i).exists()) n++;
        return n;
    }

    public static long bytesDone(File dir, int total) {
        long sum = 0;
        for (int i = 0; i < total; i++) {
            File f = partFile(dir, i);
            if (f.exists()) sum += f.length();
        }
        return sum;
    }

    /**
     * Downloads every segment into partDir, then writes the finished file to out.
     * Segments already present in partDir are skipped, so a paused job resumes.
     */
    /**
     * Reloads the playlist so the remaining segment URLs are fresh. Returns true when the caller
     * should retry the same index (the list was replaced with one that still covers it).
     */
    private synchronized boolean refreshPlaylist(int need) {
        if (playlistUrl == null || playlistUrl.length() == 0) return false;
        if (refreshes.incrementAndGet() > 3) return false;
        try {
            M3u8 fresh = load(playlistUrl, headers);
            if (fresh.segments.size() < need) return false;
            live = fresh;
            segs = fresh.segments;   // workers read this field, so the swap is safe
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public long download(File out, M3u8 pl, File partDir, int connections,
                         Progress p, Control c) throws IOException, StopException {
        if (connections < 1) connections = 1;
        if (connections > 16) connections = 16;
        final File dir = partDir == null ? new File(out.getPath() + ".parts") : partDir;
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("مش قادر أعمل مجلد مؤقت");

        live = pl;
        segs = pl.segments;
        final int total = segs.size();
        if (total == 0) throw new IOException("مفيش مقاطع في القائمة");

        if (pl.mapUri != null) {
            File init = new File(dir, "init.done");
            if (!init.exists()) {
                byte[] data = fetch(pl.mapUri, pl.mapRangeStart, pl.mapRangeLen, c);
                writeFile(init, data);
            }
        }

        final AtomicInteger cursor = new AtomicInteger(0);
        final AtomicInteger finished = new AtomicInteger(countDone(dir, total));
        final AtomicLong bytes = new AtomicLong(bytesDone(dir, total) + initSize(dir));
        final List<IOException> failures = Collections.synchronizedList(new ArrayList<IOException>());
        final List<StopException> stops = Collections.synchronizedList(new ArrayList<StopException>());
        final Speed speed = new Speed();

        if (p != null) {
            p.onSegments(finished.get(), total);
            p.onProgress(bytes.get(), -1, Naming.prettySize(bytes.get()));
        }

        List<Thread> workers = new ArrayList<Thread>();
        for (int w = 0; w < Math.min(connections, total); w++) {
            Thread t = new Thread(new Runnable() {
                public void run() {
                    while (true) {
                        if (!failures.isEmpty() || !stops.isEmpty()) return;
                        int i = cursor.getAndIncrement();
                        if (i >= total) return;
                        File doneFile = partFile(dir, i);
                        if (doneFile.exists()) continue;
                        M3u8.Segment s = segs.get(i);
                        try {
                            byte[] data = s.parts != null && !s.parts.isEmpty()
                                    ? fetchParts(s, c) : fetchSegment(s, c);
                            if (s.key != null && s.key.isAes128()) {
                                data = decrypt(data, key(s.key, c), ivFor(s));
                            }
                            MediaGuard.checkMedia(data, s.url);
                            writeFile(tmpPart(dir, i), data);
                            if (!tmpPart(dir, i).renameTo(doneFile)) {
                                throw new IOException("مش قادر أحفظ المقطع");
                            }
                            int nDone = finished.incrementAndGet();
                            long totalBytes = bytes.addAndGet(data.length);
                            if (p != null) {
                                p.onSegments(nDone, total);
                                p.onProgress(totalBytes, -1, Naming.prettySize(totalBytes));
                                long sp = speed.tick(totalBytes);
                                if (sp >= 0) p.onSpeed(sp);
                            }
                        } catch (StopException se) {
                            stops.add(se);
                            return;
                        } catch (IOException e) {
                            if (expired(e) && refreshPlaylist(total)) {
                                cursor.decrementAndGet();
                                continue;
                            }
                            failures.add(e);
                            return;
                        }
                    }
                }
            }, "hls-" + w);
            t.setDaemon(true);
            workers.add(t);
        }
        for (Thread t : workers) t.start();
        for (Thread t : workers) {
            try { t.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }

        if (!stops.isEmpty()) throw stops.get(0);
        if (!failures.isEmpty()) throw failures.get(0);

        concat(out, dir, total, p, c);
        try {
            MediaGuard.checkFinished(out);
        } catch (IOException e) {
            out.delete();
            throw e;
        }
        return out.length();
    }

    static long initSize(File dir) {
        File init = new File(dir, "init.done");
        return init.exists() ? init.length() : 0;
    }

    /** Writes init + every segment part into out, in order, then removes the parts. */
    static void concat(File out, File partDir, int total, Progress p, Control c)
            throws IOException, StopException {
        FileOutputStream os = new FileOutputStream(out, false);
        try {
            File init = new File(partDir, "init.done");
            if (init.exists()) copyInto(init, os);
            for (int i = 0; i < total; i++) {
                c.check();
                File f = partFile(partDir, i);
                if (!f.exists()) throw new IOException("مقطع ناقص: " + (i + 1));
                copyInto(f, os);
                f.delete();
            }
            os.flush();
        } finally {
            try { os.close(); } catch (IOException ignored) { }
        }
        File init = new File(partDir, "init.done");
        if (init.exists()) init.delete();
        partDir.delete();
        if (p != null) p.onProgress(out.length(), out.length(), "");
    }

    static void copyInto(File f, FileOutputStream os) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[524288];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        } finally {
            try { in.close(); } catch (IOException ignored) { }
        }
    }

    static void writeFile(File f, byte[] data) throws IOException {
        FileOutputStream os = new FileOutputStream(f);
        try {
            os.write(data);
            os.flush();
        } finally {
            try { os.close(); } catch (IOException ignored) { }
        }
    }

    /** Fetches one segment with up to three attempts. */
    /** Concatenates an LL-HLS segment's parts in order. */
    private byte[] fetchParts(M3u8.Segment s, Control c) throws IOException, StopException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (M3u8.Part part : s.parts) {
            out.write(fetch(part.url, -1, -1, c));
        }
        return out.toByteArray();
    }

    private byte[] fetchSegment(M3u8.Segment s, Control c) throws IOException, StopException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            c.check();
            try {
                return fetch(s.url, s.rangeStart, s.rangeLen, c);
            } catch (StopException se) {
                throw se;
            } catch (IOException e) {
                last = e;
                c.sleep(400 * (attempt + 1));
            }
        }
        throw last != null ? last : new IOException("فشل مقطع " + shortUrl(s.url));
    }

    private byte[] fetch(String url, long start, long len, Control c) throws IOException, StopException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            c.check();
            try {
                Map<String, String> h = new LinkedHashMap<String, String>(headers);
                if (len > 0) h.put("Range", "bytes=" + Math.max(0, start) + "-" + (start + len - 1));
                Http.Resp r = Http.get(url, h);
                if (r.code >= 400) throw new IOException("HTTP " + r.code + " for " + shortUrl(url));
                MediaGuard.checkSegment(r.bytes, url);
                return r.bytes;
            } catch (IOException e) {
                last = e;
                c.sleep(500 * (attempt + 1));
            }
        }
        throw last != null ? last : new IOException("failed " + shortUrl(url));
    }

    private static String shortUrl(String u) {
        if (u == null) return "?";
        return u.length() > 60 ? u.substring(0, 60) + "…" : u;
    }

    private byte[] key(M3u8.Key k, Control c) throws IOException, StopException {
        synchronized (keyCache) {
            byte[] cached = keyCache.get(k.uri);
            if (cached != null) return cached;
        }
        byte[] b = fetch(k.uri, -1, -1, c);
        if (b.length != 16) throw new IOException("bad AES key length " + b.length);
        synchronized (keyCache) {
            keyCache.put(k.uri, b);
        }
        return b;
    }

    static byte[] ivFor(M3u8.Segment s) {
        if (s.key != null && s.key.iv != null && s.key.iv.length == 16) return s.key.iv;
        byte[] iv = new byte[16];
        long seq = s.seq;
        for (int i = 0; i < 8; i++) iv[15 - i] = (byte) ((seq >>> (8 * i)) & 0xff);
        return iv;
    }

    static byte[] decrypt(byte[] data, byte[] key, byte[] iv) throws IOException {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException e) {
            try {
                Cipher c2 = Cipher.getInstance("AES/CBC/NoPadding");
                c2.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
                int len = data.length - (data.length % 16);
                return c2.doFinal(data, 0, len);
            } catch (Exception e2) {
                throw new IOException("decrypt failed: " + e.getMessage());
            }
        }
    }
}



