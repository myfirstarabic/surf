package com.vidgrab.app;

import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Tee recording: the WebView asks for a manifest or a segment, we fetch it once with the player's
 * own headers, hand the exact bytes back to the player and write the same bytes to the recorder.
 * One request, one token, no second fetch.
 */
public class TeeSession {

    private static TeeRecorder rec;
    private static File file;
    private static volatile boolean armed;
    private static String host = "";
    private static String pageUrl = "";
    private static String lastNote = "";
    private static String refusalDiag = "";
    private static int handled;
    private static int refusedByServer;
    private static String lastUrl = "";
    private static String refStatus = "";
    private static String refHeaders = "";

    public static boolean armed() {
        return armed;
    }

    public static String note() {
        return lastNote;
    }

    public static int handled() {
        return handled;
    }

    /** True when the player's own request was refused: no recorder can fix that. */
    public static boolean playerRefused() {
        return refusedByServer > 0;
    }

    public static String refusalDiagnostic() {
        return refusalDiag;
    }

    /** Last URL the player asked for (the one the diagnostic is about). */
    public static String lastUrl() {
        return lastUrl;
    }

    public static String pageUrl() {
        return pageUrl;
    }

    public static String refStatus() {
        return refStatus;
    }

    public static String refHeaders() {
        return refHeaders;
    }

    public static File file() {
        return file;
    }

    public static void arm(File out, String forHost, String page) throws IOException {
        disarm();
        file = out;
        host = forHost == null ? "" : forHost.toLowerCase(Locale.US);
        pageUrl = page == null ? "" : page;
        rec = new TeeRecorder();
        rec.start(out);
        armed = true;
        lastNote = "بيستنى البث في المتصفح…";
    }

    public static void disarm() {
        armed = false;
        if (rec != null) rec.close();
        rec = null;
    }

    /**
     * Only media URLs are ever touched. Everything else (pages, XHR/JSON, scripts, CSS, images,
     * WebSockets, service workers) is passed straight through untouched, exactly as without tee.
     */
    public static boolean mayHandle(String url) {
        if (!armed || rec == null || url == null || url.length() == 0) return false;
        try {
            String low = url.toLowerCase(Locale.US);
            if (low.startsWith("data:") || low.startsWith("blob:") || low.startsWith("about:")
                    || low.startsWith("ws:") || low.startsWith("wss:") || low.startsWith("file:")) {
                return false;
            }
            if (!isMediaUrl(low)) return false;
            String h = Naming.hostOf(url);
            if (h.length() == 0) return false;
            if (host.length() == 0) return true;
            return h.equalsIgnoreCase(host);
        } catch (Exception e) {
            return false;
        }
    }

    /** A playlist or a media segment by extension, with the query string ignored. */
    public static boolean isMediaUrl(String low) {
        return FileGate.isMediaUrl(low);
    }

    /** Called from shouldInterceptRequest: one fetch, bytes to the player and to the recorder. */
    public static WebResourceResponse handle(WebResourceRequest request) {
        if (rec == null || request == null || request.getUrl() == null) return null;
        String url = request.getUrl().toString();
        Map<String, String> reqHeaders = new LinkedHashMap<String, String>();
        try {
            if (request.getRequestHeaders() != null) reqHeaders.putAll(request.getRequestHeaders());
        } catch (Exception ignored) { }
        try {
            // Byte-identical replay: the player's headers as given, no additions, no redirects.
            Http.Resp r = Http.getVerbatim(url, reqHeaders);
            lastUrl = url;
            if (r.code >= 400) {
                refusedByServer++;
                refStatus = "HTTP " + r.code;
                refHeaders = headerSummary(r.headers);
                refusalDiag = diagnostic(url, reqHeaders, r);
                lastNote = "المتصفح نفسه اترفض (" + r.code + ") — الموقع رافض الجهاز أو المنطقة";
            } else {
                handled++;
                if (host.length() == 0 && FileGate.looksPlaylist(r.bytes)) {
                    host = Naming.hostOf(url).toLowerCase(Locale.US);
                }
                try {
                    rec.onBody(url, r.bytes);
                    lastNote = "بيسجل من المتصفح · " + Naming.prettySize(rec.bytes());
                } catch (IOException e) {
                    lastNote = e.getMessage() == null ? "مشكلة في الكتابة" : e.getMessage();
                }
            }
            Map<String, String> out = new LinkedHashMap<String, String>();
            if (r.headers != null) out.putAll(r.headers);
            String ct = r.contentType == null ? "application/octet-stream" : r.contentType;
            String mime = ct;
            String charset = null;
            int semi = ct.indexOf(';');
            if (semi > 0) {
                mime = ct.substring(0, semi).trim();
                String rest = ct.substring(semi + 1).trim();
                if (rest.toLowerCase(Locale.US).startsWith("charset=")) {
                    charset = rest.substring(8).trim();
                }
            }
            return new WebResourceResponse(mime, charset, r.code, reason(r.code), out,
                    new ByteArrayInputStream(r.bytes));
        } catch (IOException e) {
            lastNote = "tee فشل: " + (e.getMessage() == null ? "?" : e.getMessage());
            return null;
        }
    }

    /** Publishes what was captured; throws when nothing playable arrived. */
    public static File finish() throws IOException {
        if (rec == null || file == null) throw new IOException("مفيش تسجيل شغال");
        rec.finishOrDrop();
        File done = file;
        armed = false;
        rec = null;
        return done;
    }

    /** The response headers that usually name the reason a CDN refused us. */
    static String headerSummary(Map<String, String> h) {
        if (h == null) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : h.entrySet()) {
            String k = e.getKey() == null ? "" : e.getKey().toLowerCase(Locale.US);
            if (k.equals("www-authenticate") || k.equals("x-cache") || k.startsWith("x-token")
                    || k.startsWith("x-error") || k.equals("cf-ray") || k.equals("via")
                    || k.equals("server") || k.equals("content-type")) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(e.getKey()).append(": ").append(e.getValue());
            }
        }
        return sb.toString();
    }

    static String diagnostic(String url, Map<String, String> sent, Http.Resp r) {
        StringBuilder sb = new StringBuilder();
        sb.append("طلب اللاعب نفسه اترفض: HTTP ").append(r.code).append('\n');
        sb.append("URL: ").append(url).append('\n');
        sb.append("المضيف: ").append(Naming.hostOf(url)).append('\n');
        sb.append("الصفحة: ").append(pageUrl).append('\n');
        sb.append("هيدرز الطلب: ").append(sent.keySet()).append('\n');
        if (r.headers != null) {
            for (Map.Entry<String, String> e : r.headers.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.US);
                if (k.equals("www-authenticate") || k.equals("x-cache") || k.startsWith("x-token")
                        || k.startsWith("x-error") || k.equals("x-amz-request-id")
                        || k.equals("server") || k.equals("via") || k.equals("cf-ray")) {
                    sb.append("رد ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
                }
            }
        }
        return sb.toString();
    }

    static String reason(int code) {
        if (code == 200) return "OK";
        if (code == 206) return "Partial Content";
        if (code == 403) return "Forbidden";
        if (code == 404) return "Not Found";
        return "HTTP " + code;
    }
}



