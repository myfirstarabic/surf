package com.vidgrab.app;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Records a stream from the player's own requests: the WebView asks for a manifest or a segment,
 * we fetch it once, hand those exact bytes back to the player and write the same bytes here.
 * One request, one token, no second fetch.
 */
public class TeeRecorder {

    public interface Note {
        void onNote(String text);
    }

    private final Set<Long> writtenSeqs = new HashSet<Long>();
    private final Map<String, Long> seqOf = new HashMap<String, Long>();
    private final TreeMap<Long, byte[]> pending = new TreeMap<Long, byte[]>();
    private long expect = -1;
    private long bytes;
    private int pieces;
    private String mapUrl = "";
    private boolean mapDone;
    private OutputStream os;
    private File file;
    private Note note;
    private String reason = "";

    public void setNote(Note n) {
        note = n;
    }

    public String reason() {
        return reason;
    }

    public long bytes() {
        return bytes;
    }

    public int pieces() {
        return pieces;
    }

    public long writtenSeqs() {
        return writtenSeqs.size();
    }

    public File file() {
        return file;
    }

    /** True when the body the player received is a playlist rather than media. */
    public static boolean isManifest(byte[] body) {
        return FileGate.looksPlaylist(body);
    }

    public void start(File out) throws IOException {
        file = out;
        os = new FileOutputStream(out, false);
    }

    /** Learns the order of the stream from a playlist the player itself loaded. */
    public synchronized void onManifest(String url, byte[] body) throws IOException {
        if (body == null) return;
        String text = new String(body, "UTF-8");
        if (!text.contains("#EXTM3U") && !text.contains("#EXTINF")) return;
        M3u8 pl = M3u8.parse(text, url);
        if (pl.master) {
            if (!pl.variants.isEmpty()) {
                M3u8.Variant v = pl.variants.get(0);
                if (note != null) note.onNote("جودة البث: " + v.label());
            }
            return;
        }
        if (pl.mapUri != null && pl.mapUri.length() > 0) mapUrl = pl.mapUri;
        if (expect < 0) expect = pl.mediaSequence;
        for (M3u8.Segment s : pl.segments) {
            seqOf.put(s.url, s.seq);
            if (s.parts != null) {
                for (M3u8.Part p : s.parts) seqOf.put(p.url, p.seq);
            }
        }
        for (M3u8.Part p : pl.parts) seqOf.put(p.url, p.seq);
        if (pl.segments.isEmpty() && pl.parts.isEmpty() && note != null) {
            note.onNote("البث لسه بيبدأ — مفيش أجزاء جاهزة لسه");
        }
    }

    /** Feeds one response body the player received. Returns true when it was written. */
    public synchronized boolean onBody(String url, byte[] body) throws IOException {
        if (body == null || body.length == 0 || os == null) return false;
        if (FileGate.looksPlaylist(body)) {
            onManifest(url, body);
            return false;
        }
        if (mapUrl.length() > 0 && !mapDone && url != null && url.equals(mapUrl)) {
            MediaGuard.checkMedia(body, url);
            os.write(body);
            os.flush();
            bytes += body.length;
            mapDone = true;
            return true;
        }
        Long seq = seqOf.get(url);
        if (seq == null) {
            // A media URL we never saw in a playlist: write it as it comes, in arrival order.
            MediaGuard.checkMedia(body, url);
            os.write(body);
            os.flush();
            bytes += body.length;
            pieces++;
            return true;
        }
        if (writtenSeqs.contains(seq)) return false;
        MediaGuard.checkMedia(body, url);
        if (expect < 0) expect = seq;
        if (seq == expect) {
            write(seq, body);
            while (pending.containsKey(expect)) {
                byte[] next = pending.remove(expect);
                write(expect, next);
            }
        } else if (seq > expect) {
            pending.put(seq, body);
            if (pending.size() > 96) {
                // Too far out of order to hold: flush in sequence order so memory stays bounded.
                while (!pending.isEmpty()) {
                    Long k = pending.firstKey();
                    byte[] v = pending.remove(k);
                    expect = k;
                    write(k, v);
                    while (pending.containsKey(expect)) {
                        byte[] n2 = pending.remove(expect);
                        write(expect, n2);
                    }
                }
            }
        }
        return true;
    }

    private void write(long seq, byte[] data) throws IOException {
        os.write(data);
        os.flush();
        writtenSeqs.add(seq);
        bytes += data.length;
        pieces++;
        expect = seq + 1;
    }

    public synchronized void close() {
        try {
            if (os != null) {
                os.flush();
                os.close();
            }
        } catch (IOException ignored) { }
        os = null;
    }

    /** Drops the file when nothing playable was captured. */
    public synchronized void finishOrDrop() throws IOException {
        close();
        if (pieces == 0 || bytes == 0) {
            if (file != null) file.delete();
            throw new IOException("التسجيل مفيش فيه ولا جزء فيديو — اتشال");
        }
        MediaGuard.checkFinished(file);
    }
}



