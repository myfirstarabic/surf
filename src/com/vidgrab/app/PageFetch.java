package com.vidgrab.app;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Fetches a URL through the page itself (window.fetch with credentials), so a manifest that only
 * answers inside the player's session can still be read.
 */
public class PageFetch {

    public interface Host {
        boolean start(String id, String url);
    }

    public static class Result {
        public boolean ok;
        public int status;
        public String body = "";
        public String error = "";
    }

    private static Host host;
    private static final Map<String, Result> DONE = new HashMap<String, Result>();
    private static final Map<String, CountDownLatch> WAITING = new HashMap<String, CountDownLatch>();
    private static long counter;

    public static void setHost(Host h) {
        host = h;
    }

    public static boolean available() {
        return host != null;
    }

    public static Result fetch(String url, long timeoutMs) {
        return doFetch("pf", url, timeoutMs);
    }

    /** Text fetch (the page's fetch returns the body as text). */
    private static Result doFetch(String prefix, String url, long timeoutMs) {
        Result out = new Result();
        Host h = host;
        if (h == null) {
            out.error = "مفيش متصفح مفتوح";
            return out;
        }
        String id;
        CountDownLatch latch;
        synchronized (PageFetch.class) {
            id = prefix + (++counter);
            latch = new CountDownLatch(1);
            WAITING.put(id, latch);
        }
        boolean started;
        try {
            started = h.start(id, url);
        } catch (Exception e) {
            started = false;
        }
        if (!started) {
            synchronized (PageFetch.class) {
                WAITING.remove(id);
            }
            out.error = "مش قادر أطلب من الصفحة";
            return out;
        }
        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) { }
        synchronized (PageFetch.class) {
            WAITING.remove(id);
            Result r = DONE.remove(id);
            if (r == null) {
                out.error = "الصفحة مردّتش في الوقت";
                return out;
            }
            return r;
        }
    }

    /** Fetches binary data through the page (base64 over the bridge), for segments. */
    /** Called from the JS bridge when the page's fetch finishes. */
    public static void complete(String id, int status, String body, String error) {
        Result r = new Result();
        r.status = status;
        r.body = body == null ? "" : body;
        r.error = error == null ? "" : error;
        r.ok = status >= 200 && status < 300 && r.body.length() > 0;
        CountDownLatch latch;
        synchronized (PageFetch.class) {
            DONE.put(id, r);
            latch = WAITING.get(id);
        }
        if (latch != null) latch.countDown();
    }

    public static Result fetchBinary(String url, long timeoutMs) {
        return doFetch("pb", url, timeoutMs);
    }

    /** base64 decoder that does not depend on the platform level. */
    public static byte[] decodeBase64(String s) {
        if (s == null) return new byte[0];
        int n = s.length();
        int pad = 0;
        if (n > 0 && s.charAt(n - 1) == '=') pad++;
        if (n > 1 && s.charAt(n - 2) == '=') pad++;
        byte[] out = new byte[Math.max(0, (n / 4) * 3 - pad)];
        int[] map = new int[256];
        for (int i = 0; i < map.length; i++) map[i] = -1;
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        for (int i = 0; i < alphabet.length(); i++) map[alphabet.charAt(i)] = i;
        int buf = 0, bits = 0, idx = 0;
        for (int i = 0; i < n; i++) {
            int v = map[s.charAt(i) & 0xFF];
            if (v < 0) continue;
            buf = (buf << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                if (idx < out.length) out[idx++] = (byte) ((buf >> bits) & 0xFF);
            }
        }
        return out;
    }

    /** Runs a binary fetch in the page and reports base64 back. */
    /** Minimal JS string literal, so this class stays free of the Android JSON stack. */
    static String jsString(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') sb.append("\\\"");
            else if (c == '\\') sb.append("\\\\");
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    public static String scriptBase64(String id, String url) {
        return "(function(){var id=" + jsString(id) + ",u=" + jsString(url) + ";"
                + "function b64(buf){var b=new Uint8Array(buf),s='',i,CH=0x8000;"
                + "for(i=0;i<b.length;i+=CH){s+=String.fromCharCode.apply(null,b.subarray(i,i+CH));}"
                + "return btoa(s);}"
                + "try{fetch(u,{credentials:'include',cache:'no-store'})"
                + ".then(function(r){return r.arrayBuffer().then(function(b){"
                + "Android.pageFetch(id,r.status,b64(b),'');});})"
                + ".catch(function(e){Android.pageFetch(id,0,'',String(e));});"
                + "}catch(e){Android.pageFetch(id,0,'',String(e));}})();";
    }

    public static String script(String id, String url) {
        return "(function(){var id=" + jsString(id)
                + ",u=" + jsString(url) + ";"
                + "try{fetch(u,{credentials:'include',cache:'no-store'})"
                + ".then(function(r){return r.text().then(function(t){"
                + "Android.pageFetch(id,r.status,t,'');});})"
                + ".catch(function(e){Android.pageFetch(id,0,'',String(e));});"
                + "}catch(e){Android.pageFetch(id,0,'',String(e));}})();";
    }
}



