package com.vidgrab.app;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Records a live HLS stream: polls the playlist, appends each new segment once
 * (de-duplicated by media sequence number) to a growing .ts file.
 */
public class LiveRecorder {

    /** Supplies a fresh URL when a signed playlist expires mid-recording. */
    public interface UrlProvider {
        String fresh();
    }

    /** Last resort for segment bytes: fetch them through the page's own session. */
    public interface ByteFetcher {
        byte[] fetch(String url);
    }

    public interface Listener {
        void onTick(long elapsedMs, int segments, long bytes);
        void onGap(int missedSegments);
        void onDiscontinuity();
        void onNote(String note);
    }

    private Map<String, String> headers;
    private final Set<Long> written = new HashSet<Long>();
    private final Set<String> writtenParts = new HashSet<String>();
    private final Set<Long> partSegs = new HashSet<Long>();
    private int reloads;
    private long lastSeq = -1;
    private int segments;
    private long bytes;
    private boolean sawEndList;
    private String reason = "";
    private boolean fmp4;
    private String mapWritten = "";
    private UrlProvider urlProvider;
    private ByteFetcher byteFetcher;

    public void setByteFetcher(ByteFetcher f) {
        byteFetcher = f;
    }
    private int refreshes;
    private double recordedSeconds;
    private long renewWindowMs = 90000;
    private long failingSince;
    private String playlistUrl;

    public double recordedSeconds() {
        return recordedSeconds;
    }

    public int renewals() {
        return refreshes;
    }

    public void setRenewWindowMs(long ms) {
        renewWindowMs = ms;
    }

    private boolean tryRenew(Listener l, String why) {
        if (urlProvider == null) return false;
        String fresh = urlProvider.fresh();
        if (fresh == null || fresh.length() == 0 || fresh.equals(playlistUrl)) return false;
        playlistUrl = fresh;
        refreshes++;
        failingSince = 0;
        if (l != null) l.onNote("بيجدد اللينك (" + why + ")");
        return true;
    }

    /** Cookies can be re-issued by the page mid-recording. */
    public void setHeaders(Map<String, String> fresh) {
        if (fresh != null) this.headers = fresh;
    }

    public void setUrlProvider(UrlProvider p) {
        urlProvider = p;
    }

    /** True when the stream is fragmented MP4 (EXT-X-MAP), so the file is already .mp4. */
    public boolean isFmp4() {
        return fmp4;
    }
    private long noSegmentTimeoutMs = 25000;

    public String reason() {
        return reason;
    }

    public void setNoSegmentTimeoutMs(long ms) {
        noSegmentTimeoutMs = ms;
    }

    public LiveRecorder(Map<String, String> headers) {
        this.headers = headers == null ? new LinkedHashMap<String, String>() : headers;
    }

    public int segments() {
        return segments;
    }

    public long bytes() {
        return bytes;
    }

    public boolean ended() {
        return sawEndList;
    }

    /**
     * Records until the control is cancelled/paused, the stream ends, or the
     * playlist fails too many times in a row.
     */
    public void record(File out, String playlistUrl, int maxConsecutiveFailures,
                       Listener l, Control c) throws IOException, StopException {
        this.playlistUrl = playlistUrl;
        FileOutputStream os = new FileOutputStream(out, true);
        // NOTE: the loop must read this.playlistUrl (the field), never the parameter, so a
        // renewed URL actually takes effect.
        long startedAt = System.currentTimeMillis();
        int failures = 0;
        long lastTick = 0;
        try {
            while (true) {
                c.check();
                M3u8 pl = null;
                try {
                    pl = loadPlaylist(this.playlistUrl);
                    if (pl != null && pl.master && !pl.variants.isEmpty()) {
                        this.playlistUrl = pl.variants.get(0).url;
                        pl = loadPlaylist(this.playlistUrl);
                    }
                    failures = 0;
                } catch (IOException e) {
                    failures++;
                    if (failingSince == 0) failingSince = System.currentTimeMillis();
                    if (l != null) l.onNote("فشل تحديث القائمة (" + failures + ")");
                    boolean expired = e.getMessage() != null
                            && (e.getMessage().contains("403") || e.getMessage().contains("410"));
                    if (tryRenew(l, expired ? "اللينك انتهت" : "القائمة وقفت")) {
                        failures = 0;
                        continue;
                    }
                    long failingFor = System.currentTimeMillis() - failingSince;
                    if (failures >= Math.max(1, maxConsecutiveFailures) && failingFor > renewWindowMs) {
                        reason = LiveCheck.explain(e);
                        throw new IOException("القائمة وقفت تستجيب: " + reason);
                    }
                    c.sleep(Math.min(8000, 1000L * failures));
                    continue;
                }
                reloads++;
                if (pl == null || (pl.segments.isEmpty() && pl.parts.isEmpty())) {
                    // A fresh LL-HLS stream can carry only a preload hint for a while: not a failure.
                    if (bytes == 0 && System.currentTimeMillis() - startedAt > noSegmentTimeoutMs) {
                        throw new IOException("البث مش بيبعت بيانات (استنى "
                                + (noSegmentTimeoutMs / 1000) + " ثانية ومفيش بايت نزل)");
                    }
                    c.sleep(800);
                    continue;
                }
                if (reloads % 30 == 0) tryRenew(l, "تجديد دوري");
                if (pl.endList) sawEndList = true;

                // fMP4 live streams need the init segment before any fragment, once.
                if (pl.mapUri != null && !pl.mapUri.equals(mapWritten)) {
                    try {
                        byte[] init = Http.get(pl.mapUri, headers).bytes;
                        if (init != null && init.length > 0) {
                            os.write(init);
                            os.flush();
                            bytes += init.length;
                            fmp4 = true;
                            mapWritten = pl.mapUri;
                        }
                    } catch (IOException e) {
                        throw new IOException("مقطع البداية (init) مش نازل: " + LiveCheck.explain(e));
                    }
                }

                // Skip anything we already wrote; note gaps when the window moved past us.
                long firstSeq = !pl.segments.isEmpty() ? pl.segments.get(0).seq
                        : (!pl.parts.isEmpty() ? pl.parts.get(0).seq : -1);
                if (firstSeq >= 0 && lastSeq >= 0 && firstSeq > lastSeq + 1 && l != null) {
                    l.onGap((int) (firstSeq - lastSeq - 1));
                }
                for (M3u8.Part part : pl.parts) {
                    c.check();
                    String key = part.seq + ":" + part.index;
                    if (writtenParts.contains(key)) continue;
                    byte[] pdata;
                    try {
                        pdata = fetchUrl(part.url, -1, -1, c);
                    } catch (IOException e) {
                        if (!tryRenew(l, "توكن الجزء")) {
                            reason = "جزء مش نازل: " + LiveCheck.explain(e);
                            throw new IOException(reason);
                        }
                        continue;
                    }
                    os.write(pdata);
                    os.flush();
                    writtenParts.add(key);
                    partSegs.add(part.seq);
                    if (part.seq > lastSeq) lastSeq = part.seq;
                    segments++;
                    bytes += pdata.length;
                    recordedSeconds += part.duration > 0 ? part.duration : 0.5;
                }

                for (M3u8.Segment seg : pl.segments) {
                    c.check();
                    if (written.contains(seg.seq)) continue;
                    // Already assembled this segment from its parts: writing it again would duplicate.
                    if (partSegs.contains(seg.seq)) {
                        written.add(seg.seq);
                        continue;
                    }
                    if (seg.discontinuity && l != null) l.onDiscontinuity();
                    byte[] data;
                    try {
                        data = fetchSegment(seg, c);
                    } catch (IOException e) {
                        boolean expired = e.getMessage() != null
                                && (e.getMessage().contains("403") || e.getMessage().contains("410"));
                        byte[] retried = null;
                        if (expired && tryRenew(l, "توكن المقطع")) {
                            M3u8 freshPl;
                            try {
                                freshPl = HlsDownloader.load(this.playlistUrl, headers);
                            } catch (IOException e2) {
                                freshPl = null;
                            }
                            if (freshPl != null) {
                                for (M3u8.Segment s2 : freshPl.segments) {
                                    if (s2.seq != seg.seq) continue;
                                    try {
                                        retried = fetchSegment(s2, c);
                                    } catch (IOException ignored) { }
                                    break;
                                }
                            }
                        }
                        if (retried == null && byteFetcher != null) {
                            try {
                                byte[] fromPage = byteFetcher.fetch(seg.url);
                                if (fromPage != null && fromPage.length > 0) retried = fromPage;
                            } catch (Exception ignored) { }
                        }
                        if (retried == null) {
                            reason = "مقطع مش نازل: " + LiveCheck.explain(e);
                            throw new IOException(reason);
                        }
                        data = retried;
                    }
                    if (seg.key != null && seg.key.isAes128()) {
                        data = HlsDownloader.decrypt(data, key(seg.key, c), HlsDownloader.ivFor(seg));
                    }
                    os.write(data);
                    os.flush();
                    written.add(seg.seq);
                    if (seg.seq > lastSeq) lastSeq = seg.seq;
                    segments++;
                    recordedSeconds += seg.duration > 0 ? seg.duration : 2.0;
                    bytes += data.length;
                    long now = System.currentTimeMillis();
                    if (l != null && now - lastTick > 900) {
                        lastTick = now;
                        l.onTick(now - startedAt, segments, bytes);
                    }
                }
                if (sawEndList) break;
                long wait = 1000;
                if (pl.targetDuration > 0) wait = (long) Math.max(700, pl.targetDuration * 500);
                c.sleep(wait);
            }
        } catch (IOException e) {
            // Never leave a stub that cannot open: no media means no file.
            if (segments == 0) out.delete();
            throw e;
        } finally {
            try {
                os.flush();
                os.getFD().sync();
            } catch (IOException ignored) { }
            try { os.close(); } catch (IOException ignored) { }
            if (l != null) {
                l.onTick(System.currentTimeMillis() - startedAt, segments, bytes);
            }
        }
    }

    /** Native first, then the page's own session (some CDNs only answer the player). */
    private M3u8 loadPlaylist(String url) throws IOException {
        try {
            return HlsDownloader.load(url, headers);
        } catch (IOException e) {
            if (byteFetcher == null) throw e;
            byte[] raw = null;
            try {
                raw = byteFetcher.fetch(url);
            } catch (Exception ignored) { }
            if (raw == null || raw.length == 0) throw e;
            return HlsDownloader.loadText(new String(raw, "UTF-8"), url);
        }
    }

    private final Map<String, byte[]> keyCache = new LinkedHashMap<String, byte[]>();

    private byte[] key(M3u8.Key k, Control c) throws IOException, StopException {
        byte[] cached = keyCache.get(k.uri);
        if (cached != null) return cached;
        Http.Resp r = Http.get(k.uri, headers);
        if (r.code >= 400 || r.bytes.length != 16) throw new IOException("bad key");
        keyCache.put(k.uri, r.bytes);
        return r.bytes;
    }

    private byte[] fetchSegment(M3u8.Segment seg, Control c) throws IOException, StopException {
        return fetchUrl(seg.url, seg.rangeStart, seg.rangeLen, c);
    }

    private byte[] fetchUrl(String url, long rangeStart, long rangeLen, Control c)
            throws IOException, StopException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            c.check();
            try {
                Map<String, String> h = new LinkedHashMap<String, String>(headers);
                if (rangeLen > 0) {
                    h.put("Range", "bytes=" + Math.max(0, rangeStart) + "-"
                            + (rangeStart + rangeLen - 1));
                }
                Http.Resp r = Http.get(url, h);
                if (r.code >= 400) throw new IOException("HTTP " + r.code);
                MediaGuard.checkMedia(r.bytes, url);
                return r.bytes;
            } catch (IOException e) {
                last = e;
                c.sleep(400L * (attempt + 1));
            }
        }
        throw last != null ? last : new IOException("segment failed");
    }
}



