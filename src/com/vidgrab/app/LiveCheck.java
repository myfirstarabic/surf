package com.vidgrab.app;

import java.io.IOException;
import java.util.Map;

/** Checks a stream before recording starts, so a doomed recording fails with a real reason. */
public class LiveCheck {

    public static final int LIVE = 0;
    public static final int VOD = 1;
    public static final int FAILED = 2;

    public static class Result {
        public int status = FAILED;
        public String mediaUrl = "";
        public String reason = "";
        public String quality = "";
        public int segments;
        public boolean live;
        public boolean viaPage;
        public String diagnostic = "";
        public int httpStatus;
        public boolean cookieSent;
        public boolean refererSent;
        public boolean originSent;
        public boolean uaSent;
        public String source = "";

        public boolean ok() {
            return status == LIVE || status == VOD;
        }
    }

    public static Result inspect(String url, Map<String, String> headers) {
        return inspect(url, headers, 720);
    }

    /** targetHeight: the resolution the user asked for (1080/720/480/360). */
    public static Result inspect(String url, Map<String, String> headers, int targetHeight) {
        Result out = new Result();
        if (url == null || url.length() == 0) {
            out.reason = "مفيش لينك للبث";
            return out;
        }
        String low = url.toLowerCase(java.util.Locale.US);
        String path = low;
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        if (path.endsWith(".mpd")) {
            out.reason = "الموقع ده بيبث DASH (ملف mpd) والتسجيل منه مش مدعوم — جرّب تنزيل عادي";
            return out;
        }
        M3u8 pl = null;
        IOException firstError = null;
        try {
            pl = HlsDownloader.load(url, headers);
        } catch (IOException e) {
            firstError = e;
            M3u8 viaPage = loadThroughPage(url);
            if (viaPage != null) {
                pl = viaPage;
                out.viaPage = true;
            }
        }
        if (pl == null) {
            out.reason = explainWith(firstError, headers, url, "");
            if (firstError != null && firstError.getMessage() != null
                    && firstError.getMessage().contains("not a playlist")) {
                // Say what was actually handed to us: a segment, a page, or something else.
                out.reason = "الرابط اللي اتلقّط كان " + describeBody(sniffBody(url, headers))
                        + " مش قائمة تشغيل HLS — افتح صفحة البث نفسها وسجّل من هناك";
            }
            out.diagnostic = diagnostic(firstError, headers, url, "");
            fillHeaderFacts(out, firstError, headers);
            return out;
        }
        out.mediaUrl = url;
        if (pl.master) {
            if (pl.variants.isEmpty()) {
                out.reason = "قائمة الجودات فاضية — الموقع مش بيوفر نسخة قابلة للتسجيل";
                return out;
            }
            M3u8.Variant best = pickVariant(pl, targetHeight);
            out.quality = best.label();
            try {
                pl = HlsDownloader.load(best.url, headers);
                out.mediaUrl = best.url;
            } catch (IOException e) {
                M3u8 viaPage = loadThroughPage(best.url);
                if (viaPage != null) {
                    pl = viaPage;
                    out.mediaUrl = best.url;
                    out.viaPage = true;
                } else {
                    out.reason = "أفضل جودة (" + best.label() + ") مش بتفتح: "
                            + explainWith(e, headers, best.url, "");
                    out.diagnostic = diagnostic(e, headers, best.url, "");
                    fillHeaderFacts(out, e, headers);
                    return out;
                }
            }
        }
        if (pl.segments.isEmpty() && pl.parts.isEmpty()) {
            if (pl.preloadHintUri != null) {
                // LL-HLS servers announce the next part before publishing it: the stream is
                // starting, not broken. Say so instead of refusing to record.
                out.status = LIVE;
                out.live = true;
                out.segments = 0;
                out.reason = "البث لسه بيبدأ — السيرفر معلن الجزء الجاي بس مفيش أجزاء جاهزة لسه";
                return out;
            }
            out.reason = "قائمة البث فاضية — مفيش مقاطع ولا أجزاء لسه";
            return out;
        }
        out.segments = pl.segments.size() + pl.parts.size();
        out.live = !pl.endList;
        if (pl.endList) {
            out.status = VOD;
            out.reason = "ده مش بث حي — البث منتهي، ينفع ينزل كملف كامل";
            return out;
        }
        out.status = LIVE;
        out.reason = "";
        return out;
    }

    /**
     * Variants arrive sorted by bandwidth, highest first. Exact resolution wins, then the nearest
     * one below the target, and only if nothing is below it the smallest one available.
     */
    static M3u8.Variant pickVariant(M3u8 pl, int targetHeight) {
        if (pl.variants.size() == 1) return pl.variants.get(0);
        M3u8.Variant exact = null;
        M3u8.Variant below = null;
        M3u8.Variant smallest = pl.variants.get(pl.variants.size() - 1);
        boolean anyHeight = false;
        for (M3u8.Variant v : pl.variants) {
            if (v.height <= 0) continue;
            anyHeight = true;
            if (v.height == targetHeight && exact == null) exact = v;
            if (v.height < targetHeight && (below == null || v.height > below.height)) below = v;
            if (smallest.height <= 0 || v.height < smallest.height) smallest = v;
        }
        if (exact != null) return exact;
        if (below != null) return below;
        if (!anyHeight) {
            int n = pl.variants.size();
            if (targetHeight >= 1080) return pl.variants.get(0);
            if (targetHeight >= 720) return pl.variants.get(Math.max(0, n / 3));
            if (targetHeight >= 480) return pl.variants.get(Math.min(n - 1, (2 * n) / 3));
            return pl.variants.get(n - 1);
        }
        return smallest;
    }

    /** Reads the playlist through the page's own fetch (its cookies and origin). */
    static M3u8 loadThroughPage(String url) {
        if (!PageFetch.available()) return null;
        PageFetch.Result r = PageFetch.fetch(url, 9000);
        if (!r.ok) return null;
        try {
            return HlsDownloader.loadText(r.body, url);
        } catch (IOException e) {
            return null;
        }
    }

    /** Which headers actually went out, so one failure explains itself. */
    public static String diagnostic(IOException e, Map<String, String> headers, String url, String extra) {
        String host = Naming.hostOf(url);
        boolean cookie = headers != null && headers.containsKey("Cookie");
        boolean referer = headers != null && headers.containsKey("Referer");
        boolean origin = headers != null && headers.containsKey("Origin");
        StringBuilder sb = new StringBuilder();
        String code = httpCode(e);
        sb.append(code.length() > 0 ? code : "فشل الطلب");
        sb.append(" · ").append(host);
        sb.append(" · كوكيز: ").append(cookie ? "موجودة" : "مفيش");
        sb.append(" · Referer: ").append(referer ? "موجود" : "مفيش");
        sb.append(" · Origin: ").append(origin ? "موجود" : "مفيش");
        if (extra != null && extra.length() > 0) sb.append(" · ").append(extra);
        return sb.toString();
    }

    private static void fillHeaderFacts(Result out, IOException e, Map<String, String> headers) {
        String code = httpCode(e);
        try {
            out.httpStatus = code.length() > 0
                    ? Integer.parseInt(code.replace("HTTP", "").trim()) : 0;
        } catch (Exception ignored) {
            out.httpStatus = 0;
        }
        out.cookieSent = headers != null && headers.containsKey("Cookie");
        out.refererSent = headers != null && headers.containsKey("Referer");
        out.originSent = headers != null && headers.containsKey("Origin");
        out.uaSent = headers != null && headers.containsKey("User-Agent");
    }

    static String httpCode(IOException e) {
        String m = e == null || e.getMessage() == null ? "" : e.getMessage();
        if (m.contains("HTTP ")) {
            int i = m.indexOf("HTTP ");
            return m.substring(i, Math.min(m.length(), i + 9)).trim();
        }
        return "";
    }

    /** A 403 is never "try again": say what was refused and what was missing. */
    public static String explainWith(IOException e, Map<String, String> headers, String url, String extra) {
        String base = explain(e);
        if (base.contains("403")) {
            boolean cookie = headers != null && headers.containsKey("Cookie");
            boolean referer = headers != null && headers.containsKey("Referer");
            StringBuilder sb = new StringBuilder("السيرفر رفض المانيفست (403) — الطلب خرج ");
            if (!cookie) sb.append("من غير كوكيز الجلسة ");
            if (!referer) sb.append("ومن غير Referer ");
            if (cookie && referer) sb.append("بالكوكيز والـReferer بس السيرفر رفضه (توكن/جلسة/منطقة) ");
            sb.append("· ").append(diagnostic(e, headers, url, extra));
            return sb.toString();
        }
        if (extra != null && extra.length() > 0) return base + " · " + extra;
        return base;
    }

    /** Turns a network/parse failure into something the user can act on. */
    /** Names the body by its first bytes, so the message tells us what we actually got. */
    public static String describeBody(byte[] body) {
        if (body == null || body.length == 0) return "رد فاضي";
        String kind = FileGate.mediaKind(body);
        if (kind.equals("ts")) return "مقطع فيديو (TS)";
        if (kind.equals("mp4")) return "ملف MP4";
        if (kind.equals("webm")) return "ملف WebM";
        if (kind.equals("audio")) return "ملف صوت";
        if (FileGate.looksPlaylist(body)) return "قائمة تشغيل";
        if (Http.looksLikeHtml(body)) return "صفحة ويب";
        return "بيانات مش فيديو";
    }

    static byte[] sniffBody(String url, Map<String, String> headers) {
        try {
            Http.Resp r = Http.get(url, headers);
            return r.bytes;
        } catch (IOException e) {
            return new byte[0];
        }
    }

    public static String explain(IOException e) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        if (m.contains("HTTP 403")) {
            return "السيرفر رفض الطلب (403)";
        }
        if (m.contains("HTTP 404")) return "اللينك مش موجود (404) — البث اتغير مكانه";
        if (m.contains("HTTP 401")) return "البث محتاج تسجيل دخول (401)";
        if (m.contains("HTTP 429")) return "الموقع حدّد الطلبات (429) — جرّب بعد شوية";
        if (m.contains("not a playlist")) return "الرابط ده مش قائمة تشغيل HLS — مش بث قابل للتسجيل";
        if (e instanceof java.net.UnknownHostException) return "مفيش اتصال نت";
        if (e instanceof java.net.SocketTimeoutException) return "السيرفر مش بيرد (timeout)";
        if (m.contains("القائمة وقفت تستجيب")) return m;
        if (m.length() > 100) m = m.substring(0, 100);
        return m.length() == 0 ? "فشل غير معروف في قراءة البث" : m;
    }
}



