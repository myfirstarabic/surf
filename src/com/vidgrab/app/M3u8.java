package com.vidgrab.app;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Minimal but practical HLS playlist parser (master + media playlists). */
public class M3u8 {

    public static final int KIND_FILE = 0;
    public static final int KIND_HLS = 1;
    public static final int KIND_DASH = 2;
    public static final int KIND_OTHER = 3;

    public static class Key {
        public String method = "NONE";
        public String uri;
        public byte[] iv;
        public boolean isAes128() { return "AES-128".equalsIgnoreCase(method) && uri != null; }
    }

    /** An LL-HLS partial segment (#EXT-X-PART). */
    public static class Part {
        public String url;
        public double duration;
        public boolean independent;
        public long seq;
        public int index;
    }

    public static class Segment {
        public String url;
        public long rangeStart = -1;
        public long rangeLen = -1;
        public Key key;
        public long seq;
        public double duration;
        public boolean discontinuity;
        /** Set when this segment was assembled from LL-HLS parts. */
        public java.util.List<Part> parts;
    }

    public static class Variant {
        public String url;
        public long bandwidth;
        public int width;
        public int height;

        public String label() {
            String q;
            if (height > 0) {
                q = height + "p";
            } else if (bandwidth > 0) {
                q = (bandwidth / 1000) + " kbps";
            } else {
                q = "auto";
            }
            if (bandwidth > 0) {
                double mbps = bandwidth / 1000000.0;
                q = q + " · " + String.format(Locale.US, "%.1f", mbps) + " Mbps";
            }
            return q;
        }
    }

    public boolean master;
    public List<Part> parts = new ArrayList<Part>();
    /** #EXT-X-PRELOAD-HINT: announced, has no media yet, must never be fetched as a segment. */
    public String preloadHintUri;
    public List<Variant> variants = new ArrayList<Variant>();
    public List<Segment> segments = new ArrayList<Segment>();
    public String mapUri;
    public long mapRangeStart = -1;
    public long mapRangeLen = -1;
    public long mediaSequence;
    public double targetDuration;
    public double totalDuration;
    public boolean endList;
    public boolean hasDiscontinuity;

    /** True when the playlist has no ENDLIST yet: a live / rolling stream. */
    public boolean isLive() {
        return !endList;
    }

    public long lastSeq() {
        if (segments.isEmpty()) return -1;
        return segments.get(segments.size() - 1).seq;
    }
    public String baseUrl;

    public static boolean looksLikePlaylist(String url) {
        return kindOf(url) == KIND_HLS;
    }

    public static int kindOf(String url) {
        if (url == null) return KIND_OTHER;
        String u = url.toLowerCase(Locale.US);
        int hash = u.indexOf('#');
        if (hash >= 0) u = u.substring(0, hash);
        int q = u.indexOf('?');
        String path = q >= 0 ? u.substring(0, q) : u;
        if (path.endsWith(".m3u8") || path.endsWith(".m3u")) return KIND_HLS;
        if (path.endsWith(".mpd")) return KIND_DASH;
        String[] exts = {".mp4", ".m4v", ".webm", ".mkv", ".mov", ".flv", ".3gp", ".ogv", ".avi", ".ts", ".m4s",
                ".mp3", ".m4a", ".aac", ".ogg", ".wav"};
        for (String e : exts) if (path.endsWith(e)) return KIND_FILE;
        return KIND_OTHER;
    }

    /** When a playlist only carries LL-HLS parts, group them into full segments. */
    public void synthesizeSegmentsFromParts() {
        if (!segments.isEmpty() || parts.isEmpty()) return;
        java.util.LinkedHashMap<Long, Segment> bySeq = new java.util.LinkedHashMap<Long, Segment>();
        for (Part part : parts) {
            Segment s = bySeq.get(part.seq);
            if (s == null) {
                s = new Segment();
                s.seq = part.seq;
                s.url = part.url;
                s.parts = new ArrayList<Part>();
                bySeq.put(part.seq, s);
            }
            s.parts.add(part);
            s.duration += part.duration;
        }
        segments.addAll(bySeq.values());
    }

    public static M3u8 parse(String text, String url) {
        M3u8 p = new M3u8();
        p.baseUrl = url;
        if (text == null) return p;
        String[] raw = text.split("\n");
        boolean isMaster = text.contains("#EXT-X-STREAM-INF");
        p.master = isMaster;

        if (isMaster) {
            Map<String, String> pending = null;
            for (String lineRaw : raw) {
                String line = lineRaw.trim();
                if (line.length() == 0) continue;
                if (line.startsWith("#EXT-X-STREAM-INF:")) {
                    pending = attrs(line.substring("#EXT-X-STREAM-INF:".length()));
                    continue;
                }
                if (line.startsWith("#")) continue;
                if (pending != null) {
                    Variant v = new Variant();
                    v.url = resolve(url, line);
                    v.bandwidth = parseLong(pending.get("BANDWIDTH"), 0);
                    String res = pending.get("RESOLUTION");
                    if (res != null) {
                        int x = res.indexOf('x');
                        if (x > 0) {
                            v.width = (int) parseLong(res.substring(0, x), 0);
                            v.height = (int) parseLong(res.substring(x + 1), 0);
                        }
                    }
                    if (v.url != null) p.variants.add(v);
                    pending = null;
                }
            }
            // Highest quality first
            for (int i = 0; i < p.variants.size(); i++) {
                for (int j = i + 1; j < p.variants.size(); j++) {
                    Variant a = p.variants.get(i), b = p.variants.get(j);
                    if (b.bandwidth > a.bandwidth) { p.variants.set(i, b); p.variants.set(j, a); }
                }
            }
            return p;
        }

        Key currentKey = null;
        int partIndex = 0;
        boolean pendingDisc = false;
        double pendingDuration = 0;
        long pendingLen = -1;
        long pendingStart = -1;
        long nextOffset = 0;
        int index = 0;
        for (String lineRaw : raw) {
            String line = lineRaw.trim();
            if (line.length() == 0) continue;
            if (line.startsWith("#")) {
                if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                    p.mediaSequence = parseLong(line.substring(22).trim(), 0);
                } else if (line.startsWith("#EXT-X-TARGETDURATION:")) {
                    p.targetDuration = parseDouble(line.substring(22).trim(), 0);
                } else if (line.startsWith("#EXT-X-DISCONTINUITY")) {
                    pendingDisc = true;
                } else if (line.startsWith("#EXT-X-PART:")) {
                    Map<String, String> a = attrs(line.substring("#EXT-X-PART:".length()));
                    String u = a.get("URI");
                    if (u != null) {
                        Part part = new Part();
                        part.url = resolve(url, u);
                        part.duration = parseDouble(a.get("DURATION"), 0);
                        part.independent = "YES".equalsIgnoreCase(a.get("INDEPENDENT"));
                        part.seq = p.mediaSequence + index;
                        part.index = partIndex++;
                        p.parts.add(part);
                    }
                } else if (line.startsWith("#EXT-X-PRELOAD-HINT:")) {
                    Map<String, String> a = attrs(line.substring("#EXT-X-PRELOAD-HINT:".length()));
                    if ("PART".equalsIgnoreCase(a.get("TYPE"))) {
                        String u = a.get("URI");
                        if (u != null) p.preloadHintUri = resolve(url, u);
                    }
                } else if (line.startsWith("#EXT-X-ENDLIST")) {
                    p.endList = true;
                } else if (line.startsWith("#EXT-X-KEY:")) {
                    Map<String, String> a = attrs(line.substring("#EXT-X-KEY:".length()));
                    String method = a.get("METHOD");
                    if (method == null || method.equalsIgnoreCase("NONE")) {
                        currentKey = null;
                    } else {
                        Key k = new Key();
                        k.method = method;
                        String u = a.get("URI");
                        k.uri = u != null ? resolve(url, u) : null;
                        String iv = a.get("IV");
                        if (iv != null) k.iv = hexToBytes(iv);
                        currentKey = k;
                    }
                } else if (line.startsWith("#EXT-X-MAP:")) {
                    Map<String, String> a = attrs(line.substring("#EXT-X-MAP:".length()));
                    String u = a.get("URI");
                    if (u != null) p.mapUri = resolve(url, u);
                    String br = a.get("BYTERANGE");
                    if (br != null) {
                        long[] r = parseRange(br, 0);
                        p.mapRangeLen = r[0];
                        p.mapRangeStart = r[1];
                    }
                } else if (line.startsWith("#EXTINF:")) {
                    String v = line.substring("#EXTINF:".length());
                    int comma = v.indexOf(',');
                    if (comma >= 0) v = v.substring(0, comma);
                    pendingDuration = parseDouble(v.trim(), 0);
                } else if (line.startsWith("#EXT-X-BYTERANGE:")) {
                    long[] r = parseRange(line.substring("#EXT-X-BYTERANGE:".length()).trim(), nextOffset);
                    pendingLen = r[0];
                    pendingStart = r[1];
                    nextOffset = pendingStart + pendingLen;
                }
                continue;
            }
            // URI line: a complete segment resets the part numbering for the next one.
            partIndex = 0;
            Segment s = new Segment();
            s.url = resolve(url, line);
            s.key = currentKey;
            s.seq = p.mediaSequence + index;
            s.duration = pendingDuration;
            s.discontinuity = pendingDisc;
            pendingDisc = false;
            p.totalDuration += pendingDuration;
            pendingDuration = 0;
            if (pendingLen > 0) {
                s.rangeLen = pendingLen;
                s.rangeStart = pendingStart;
            }
            pendingLen = -1;
            pendingStart = -1;
            if (s.url != null) {
                p.segments.add(s);
                index++;
            }
        }
        return p;
    }

    public static String resolve(String base, String ref) {
        if (ref == null) return null;
        String r = ref.trim();
        if (r.length() == 0) return null;
        String low = r.toLowerCase(Locale.US);
        if (low.startsWith("http://") || low.startsWith("https://")) return r;
        if (low.startsWith("data:") || low.startsWith("blob:")) return null;
        try {
            URI b = new URI(base);
            URI out = b.resolve(r);
            if (out != null) return out.toString();
        } catch (Exception ignored) { }
        int slash = base.lastIndexOf('/');
        return slash >= 0 ? base.substring(0, slash + 1) + r : r;
    }

    static Map<String, String> attrs(String s) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        List<String> parts = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            if (c == ',' && !inQuotes) {
                parts.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        parts.add(cur.toString());
        for (String p : parts) {
            int eq = p.indexOf('=');
            if (eq > 0) {
                String k = p.substring(0, eq).trim().toUpperCase(Locale.US);
                String v = p.substring(eq + 1).trim();
                if (v.length() >= 2 && v.charAt(0) == '"' && v.charAt(v.length() - 1) == '"') {
                    v = v.substring(1, v.length() - 1);
                }
                m.put(k, v);
            }
        }
        return m;
    }

    static long[] parseRange(String s, long defaultStart) {
        long len = 0, start = defaultStart;
        int at = s.indexOf('@');
        try {
            if (at >= 0) {
                len = Long.parseLong(s.substring(0, at).trim());
                start = Long.parseLong(s.substring(at + 1).trim());
            } else {
                len = Long.parseLong(s.trim());
            }
        } catch (NumberFormatException ignored) { }
        return new long[]{len, start};
    }

    public static byte[] hexToBytes(String s) {
        String h = s.trim();
        if (h.toLowerCase(Locale.US).startsWith("0x")) h = h.substring(2);
        if (h.length() % 2 != 0) h = "0" + h;
        int n = h.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            out[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    static long parseLong(String s, long def) {
        if (s == null) return def;
        try { return Long.parseLong(s.trim()); } catch (NumberFormatException e) { return def; }
    }

    static double parseDouble(String s, double def) {
        if (s == null) return def;
        try { return Double.parseDouble(s.trim()); } catch (NumberFormatException e) { return def; }
    }
}



