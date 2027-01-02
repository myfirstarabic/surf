package com.vidgrab.app;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Multi-connection downloader: splits the file into chunks, downloads them in parallel
 * with Range requests, and keeps per-chunk progress in a .parts sidecar so a paused
 * download resumes where it stopped.
 */
public class ParallelDownloader {

    public static final int DEFAULT_CONNECTIONS = 4;
    private static final long MIN_SIZE_FOR_PARALLEL = 2L * 1024 * 1024;

    public static class Probe {
        public long total = -1;
        public boolean ranges;
        public String finalUrl;
        public String contentType;
    }

    public static Probe probe(String url, Map<String, String> headers) throws IOException {
        Probe pr = new Probe();
        String cur = url;
        for (int hop = 0; hop < 6; hop++) {
            Map<String, String> h = new LinkedHashMap<String, String>(headers);
            h.put("Range", "bytes=0-0");
            java.net.HttpURLConnection c = Http.connect(cur, h);
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("redirect without location");
                cur = M3u8.resolve(cur, loc);
                continue;
            }
            pr.finalUrl = cur;
            pr.contentType = c.getContentType();
            if (code == 206) {
                pr.ranges = true;
                pr.total = Http.totalFromContentRange(c.getHeaderField("Content-Range"));
            } else if (code == 200) {
                pr.ranges = false;
                pr.total = c.getContentLength();
            }
            c.disconnect();
            return pr;
        }
        throw new IOException("too many redirects");
    }

    static class Chunk {
        long start;
        long end;   // inclusive
        long done;
        long length() { return end - start + 1; }
        long remaining() { return length() - done; }
    }

    public static Http.FileResult download(String url, Map<String, String> headers, File out,
                                           int connections, Progress p, Control c)
            throws IOException, StopException {
        Http.FileResult res = new Http.FileResult();
        Probe pr = probe(url, headers);
        res.finalUrl = pr.finalUrl;
        res.contentType = pr.contentType;
        if (!pr.ranges || pr.total <= 0 || pr.total < MIN_SIZE_FOR_PARALLEL || connections < 2) {
            return Http.download(url, headers, out, p, c);
        }
        if (connections > 16) connections = 16;   // Settings allows up to 16; do not cap lower here

        File side = new File(out.getPath() + ".parts");
        List<Chunk> chunks = loadChunks(side, pr.total, connections);
        if (chunks == null) {
            chunks = new ArrayList<Chunk>();
            long per = pr.total / connections;
            for (int i = 0; i < connections; i++) {
                Chunk ch = new Chunk();
                ch.start = i * per;
                ch.end = (i == connections - 1) ? pr.total - 1 : (ch.start + per - 1);
                chunks.add(ch);
            }
            RandomAccessFile raf = new RandomAccessFile(out, "rw");
            raf.setLength(pr.total);
            raf.close();
        } else if (!out.exists() || out.length() != pr.total) {
            RandomAccessFile raf = new RandomAccessFile(out, "rw");
            raf.setLength(pr.total);
            raf.close();
        }

        final List<Chunk> chunkList = chunks;
        RandomAccessFile raf = new RandomAccessFile(out, "rw");
        final FileChannel channel = raf.getChannel();
        final AtomicLong doneTotal = new AtomicLong(0);
        for (Chunk ch : chunks) doneTotal.addAndGet(ch.done);

        final String base = pr.finalUrl != null ? pr.finalUrl : url;
        final long total = pr.total;
        List<Thread> threads = new ArrayList<Thread>();
        final List<IOException> failures = new ArrayList<IOException>();
        final List<StopException> stops = new ArrayList<StopException>();
        final long[] lastSave = new long[]{0};
        final long[] lastReport = new long[]{0};
        final long[] lastBytes = new long[]{doneTotal.get()};
        final long[] lastTime = new long[]{System.currentTimeMillis()};

        for (int i = 0; i < chunks.size(); i++) {
            final Chunk ch = chunks.get(i);
            final int index = i;
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        while (ch.done < ch.length()) {
                            c.check();
                            long from = ch.start + ch.done;
                            Map<String, String> h = new LinkedHashMap<String, String>(headers);
                            h.put("Range", "bytes=" + from + "-" + ch.end);
                            java.net.HttpURLConnection conn = Http.connect(base, h);
                            int code = conn.getResponseCode();
                            if (code != 206) {
                                conn.disconnect();
                                if (code == 200) {
                                    throw new IOException("server ignored range request");
                                }
                                throw new IOException("HTTP " + code);
                            }
                            InputStream in = conn.getInputStream();
                            byte[] buf = new byte[131072];
                            try {
                                while (true) {
                                    c.check();
                                    int n = in.read(buf);
                                    if (n < 0) break;
                                    channel.write(ByteBuffer.wrap(buf, 0, n), from);
                                    from += n;
                                    ch.done += n;
                                    long now = System.currentTimeMillis();
                                    long tot = doneTotal.addAndGet(n);
                                    if (p != null && now - lastReport[0] > 300) {
                                        synchronized (lastReport) {
                                            if (now - lastReport[0] > 300) {
                                                long dt = now - lastTime[0];
                                                if (dt <= 0) dt = 1;
                                                long speed = (tot - lastBytes[0]) * 1000 / dt;
                                                p.onProgress(tot, total, Naming.prettySpeed(speed));
                                                p.onSpeed(speed);
                                                lastReport[0] = now;
                                                lastBytes[0] = tot;
                                                lastTime[0] = now;
                                            }
                                        }
                                    }
                                    if (now - lastSave[0] > 1500) {
                                        synchronized (lastSave) {
                                            if (now - lastSave[0] > 1500) {
                                                lastSave[0] = now;
                                                saveChunks(side, total, chunkList, false);
                                            }
                                        }
                                    }
                                }
                            } finally {
                                try { in.close(); } catch (IOException ignored) { }
                                conn.disconnect();
                            }
                        }
                    } catch (StopException se) {
                        synchronized (stops) { stops.add(se); }
                    } catch (IOException e) {
                        synchronized (failures) { failures.add(e); }
                    }
                }
            }, "dl-chunk-" + index);
            t.setDaemon(true);
            threads.add(t);
        }
        for (Thread t : threads) t.start();
        for (Thread t : threads) {
            try { t.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        try { channel.close(); } catch (IOException ignored) { }
        try { raf.close(); } catch (IOException ignored) { }

        if (!stops.isEmpty()) {
            saveChunks(side, total, chunks, false);
            throw stops.get(0);
        }
        if (!failures.isEmpty()) {
            saveChunks(side, total, chunks, false);
            throw failures.get(0);
        }
        saveChunks(side, total, chunks, true);
        side.delete();
        res.bytes = total;
        if (p != null) p.onProgress(total, total, "");
        return res;
    }

    static List<Chunk> loadChunks(File side, long total, int connections) {
        if (!side.exists()) return null;
        Properties props = new Properties();
        try {
            FileInputStream in = new FileInputStream(side);
            try { props.load(in); } finally { in.close(); }
        } catch (IOException e) {
            return null;
        }
        try {
            if (Long.parseLong(props.getProperty("total", "0")) != total) return null;
            int n = Integer.parseInt(props.getProperty("count", "0"));
            if (n <= 0) return null;
            List<Chunk> out = new ArrayList<Chunk>();
            for (int i = 0; i < n; i++) {
                Chunk ch = new Chunk();
                ch.start = Long.parseLong(props.getProperty("s" + i, "0"));
                ch.end = Long.parseLong(props.getProperty("e" + i, "0"));
                ch.done = Long.parseLong(props.getProperty("d" + i, "0"));
                if (ch.done > ch.length()) ch.done = ch.length();
                out.add(ch);
            }
            return out;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static void saveChunks(File side, long total, List<Chunk> chunks, boolean complete) {
        Properties props = new Properties();
        props.setProperty("total", String.valueOf(total));
        props.setProperty("count", String.valueOf(chunks.size()));
        for (int i = 0; i < chunks.size(); i++) {
            Chunk ch = chunks.get(i);
            props.setProperty("s" + i, String.valueOf(ch.start));
            props.setProperty("e" + i, String.valueOf(ch.end));
            props.setProperty("d" + i, String.valueOf(ch.done));
        }
        if (complete) props.setProperty("complete", "1");
        try {
            FileOutputStream os = new FileOutputStream(side);
            try { props.store(os, null); } finally { os.close(); }
        } catch (IOException ignored) { }
    }
}



