package com.vidgrab.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Collects media URLs seen by the browser, de-duplicated and capped. */
public class Sniffer {

    public static final int MAX_ITEMS = 80;

    /** The tab the browser is showing; the list filters on it. */
    public static String activeTab = "";

    public static class Found {
        public String url;
        public String tabId = "";
        public int kind;
        public String pageUrl;
        public long seenAt;
        public String tag = "";
        public String referer = "";
        public String ua = "";

        public String label() {
            String n = Naming.fromUrl(url);
            if (kind == M3u8.KIND_HLS) return n + "  ·  HLS";
            if (kind == M3u8.KIND_DASH) return n + "  ·  DASH";
            return n;
        }
    }

    private static final java.util.regex.Pattern PART_NUMBER =
            java.util.regex.Pattern.compile("(?i)(^|[_-])(part|seg|segment|chunk|frag)[-_]?[0-9]{1,4}[.]");

    private static Sniffer shared;

    /** One detection list shared by the browser and the Downloads screen. */
    public static synchronized Sniffer shared() {
        if (shared == null) shared = new Sniffer();
        return shared;
    }

    private final LinkedHashMap<String, Found> items = new LinkedHashMap<String, Found>();

    /** Playlist fragments: never worth a row of their own. */
    public static boolean looksLikeSegment(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.US);
        int q = u.indexOf('?');
        String path = q >= 0 ? u.substring(0, q) : u;
        if (path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".cmfv")
                || path.endsWith(".cmfa") || path.endsWith(".m4f")) return true;
        if (path.endsWith("/init.mp4") || path.contains("init.mp4") || path.contains("init.m4s")) return true;
        if (path.contains("/seg-") || path.contains("/segment") || path.contains("/frag")
                || path.contains("/chunk")) return true;
        // Numbered parts of one recording: "221229290_492_564_part3.mp4", "part12.ts", "seg7.m4s".
        // These are short-lived CDN parts, not files the user can come back to.
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (PART_NUMBER.matcher(name).find()) return true;
        return false;
    }

    public static boolean interesting(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.US);
        if (u.startsWith("data:") || u.startsWith("blob:") || u.startsWith("javascript:")
                || u.startsWith("about:") || u.startsWith("file:")) return false;
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false;
        if (looksLikeSegment(u)) return false;
        return M3u8.kindOf(u) != M3u8.KIND_OTHER;
    }

    /** Same stream, different signed token: dedupe on host + path. */
    static String keyOf(String url) {
        try {
            java.net.URL u = new java.net.URL(url);
            String path = u.getPath() == null ? "" : u.getPath();
            return u.getHost().toLowerCase(Locale.US) + path;
        } catch (Exception e) {
            int q = url.indexOf('?');
            return q >= 0 ? url.substring(0, q) : url;
        }
    }

    /** A request that asked for video but has no media extension in its URL. */
    public static boolean mediaByAccept(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.US);
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false;
        if (u.contains(".css") || u.contains(".js?") || u.endsWith(".js")) return false;
        if (u.contains(".png") || u.contains(".jpg") || u.contains(".gif") || u.contains(".webp")) return false;
        return true;
    }

    /** Returns the stored item, or null when the URL was not interesting. */
    public synchronized Found add(String url, String pageUrl) {
        return add(url, pageUrl, "");
    }

    public synchronized Found add(String url, String pageUrl, String tag) {
        return add(url, pageUrl, tag, "", "");
    }

    public synchronized Found add(String url, String pageUrl, String tag, String referer, String ua) {
        return add(url, pageUrl, tag, referer, ua, "");
    }

    public synchronized Found add(String url, String pageUrl, String tag, String referer, String ua,
                                  String tabId) {
        if (!interesting(url)) return null;
        String key = keyOf(url);
        Found existing = items.get(key);
        if (existing != null) {
            if (tag != null && tag.length() > 0) existing.tag = tag;
            if (referer != null && referer.length() > 0) existing.referer = referer;
            if (ua != null && ua.length() > 0) existing.ua = ua;
            if (tabId != null && tabId.length() > 0) existing.tabId = tabId;
            // A fresher signed URL replaces the old token for the same stream.
            if (url.length() > 0) {
                existing.url = url;
                existing.seenAt = System.currentTimeMillis();
            }
            return existing;
        }
        Found f = new Found();
        f.url = url;
        f.kind = M3u8.kindOf(url);
        f.pageUrl = pageUrl;
        f.tag = tag == null ? "" : tag;
        f.referer = referer == null ? "" : referer;
        f.ua = ua == null ? "" : ua;
        f.tabId = tabId == null ? "" : tabId;
        f.seenAt = System.currentTimeMillis();
        items.put(key, f);
        while (items.size() > MAX_ITEMS) {
            String first = items.keySet().iterator().next();
            items.remove(first);
        }
        return f;
    }

    /**
     * The playlist a segment belongs to, when we saw one: same host and same directory, HLS kind.
     * Used so picking a part downloads the whole stream instead of one expired chunk.
     */
    public synchronized Found playlistFor(String segmentUrl) {
        if (segmentUrl == null) return null;
        String host, dir;
        try {
            java.net.URL u = new java.net.URL(segmentUrl);
            host = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.US);
            String path = u.getPath() == null ? "" : u.getPath();
            int slash = path.lastIndexOf('/');
            dir = slash > 0 ? path.substring(0, slash) : "";
        } catch (Exception e) {
            return null;
        }
        Found best = null;
        for (Found f : items.values()) {
            if (f.kind != M3u8.KIND_HLS) continue;
            try {
                java.net.URL u = new java.net.URL(f.url);
                String h = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.US);
                String path = u.getPath() == null ? "" : u.getPath();
                int slash = path.lastIndexOf('/');
                String d = slash > 0 ? path.substring(0, slash) : "";
                if (h.equals(host) && d.equals(dir)) best = f;
            } catch (Exception ignored) { }
        }
        return best;
    }

    public synchronized List<Found> list() {
        return new ArrayList<Found>(items.values());
    }

    /** Newest first, which is what the sheet shows. */
    public synchronized List<Found> listNewestFirst() {
        List<Found> all = new ArrayList<Found>(items.values());
        java.util.Collections.reverse(all);
        return all;
    }

    public synchronized int size() {
        return items.size();
    }

    public synchronized void clear() {
        items.clear();
    }

    public synchronized void remove(String url) {
        items.remove(url);
        items.remove(keyOf(url));
    }

    /** Newest first, only the streams this tab produced. */
    public synchronized List<Found> forTab(String tabId) {
        List<Found> out = new ArrayList<Found>();
        if (tabId == null || tabId.length() == 0) return out;
        for (Found f : items.values()) {
            if (tabId.equals(f.tabId)) out.add(f);
        }
        java.util.Collections.reverse(out);
        return out;
    }

    public synchronized Map<String, Found> snapshot() {
        return new LinkedHashMap<String, Found>(items);
    }
}



