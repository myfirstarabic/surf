package com.vidgrab.app;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds a playable manifest by reading the page itself, so a camera page works even when the
 * player has not started yet or a signed URL has expired.
 */
public class PageResolver {

    public static class Result {
        public boolean ok;
        public boolean dash;
        public String url = "";
        public String quality = "";
        public String error = "";
        public int tried;
    }

    private static final Pattern ABS = Pattern.compile(
            "https?://[^\"'\\s<>()\\\\]+\\.(?:m3u8|mpd)(?:\\?[^\"'\\s<>()\\\\]*)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern REL = Pattern.compile(
            "[\"'](/[^\"'\\s<>()\\\\]*\\.(?:m3u8|mpd)(?:\\?[^\"'\\s<>()\\\\]*)?)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HOST = Pattern.compile(
            "(https?://[^\"'\\s<>()/\\\\]+)", Pattern.CASE_INSENSITIVE);

    /** Reads the page and returns the first manifest that actually plays. */
    public static Result resolve(String pageUrl, Map<String, String> headers) {
        return resolve(pageUrl, headers, 720);
    }

    public static Result resolve(String pageUrl, Map<String, String> headers, int quality) {
        Result out = new Result();
        if (pageUrl == null || pageUrl.length() == 0) {
            out.error = "مفيش رابط صفحة";
            return out;
        }
        String html;
        try {
            Http.Resp r = Http.get(pageUrl, headers);
            if (r.code >= 400) {
                out.error = "الصفحة نفسها مش بتفتح (HTTP " + r.code + ")";
                return out;
            }
            html = new String(r.bytes, "UTF-8");
        } catch (IOException e) {
            out.error = LiveCheck.explain(e);
            return out;
        }
        if (html.length() > 1500000) html = html.substring(0, 1500000);
        // JSON-escaped slashes ("\/fecnetwork\/...") hide the path from a plain regex.
        html = html.replace("\\/", "/");

        List<String> candidates = candidates(html, pageUrl);
        if (candidates.isEmpty()) {
            out.error = "مفيش أي مانيفست (m3u8/mpd) في كود الصفحة — المشغل بيجيبه من مكان تاني";
            return out;
        }
        String firstError = "";
        for (String candidate : candidates) {
            out.tried++;
            if (out.tried > 10) break;
            String low = candidate.toLowerCase(Locale.US);
            if (low.contains(".mpd")) {
                out.dash = true;
                if (firstError.length() == 0) firstError = "الصفحة بتعرض DASH (mpd)";
                continue;
            }
            LiveCheck.Result check = LiveCheck.inspect(candidate, headers, quality);
            if (check.ok()) {
                out.ok = true;
                out.quality = check.quality == null ? "" : check.quality;
                out.url = check.mediaUrl != null && check.mediaUrl.length() > 0
                        ? check.mediaUrl : candidate;
                return out;
            }
            if (firstError.length() == 0) firstError = check.reason;
        }
        out.error = firstError.length() > 0 ? firstError : "مانيفستات الصفحة مش بتفتح";
        return out;
    }

    /** Absolute URLs first, then relative paths tried against hosts seen in the page. */
    static List<String> candidates(String html, String pageUrl) {
        Set<String> out = new LinkedHashSet<String>();
        Matcher abs = ABS.matcher(html);
        while (abs.find() && out.size() < 10) {
            out.add(abs.group().replace("\\/", "/"));
        }
        List<String> rels = new ArrayList<String>();
        Matcher rel = REL.matcher(html);
        while (rel.find() && rels.size() < 8) {
            String p = rel.group(1).replace("\\/", "/");
            if (!rels.contains(p)) rels.add(p);
        }
        if (!rels.isEmpty()) {
            List<String> origins = new ArrayList<String>();
            Matcher h = HOST.matcher(html);
            while (h.find() && origins.size() < 40) {
                String origin = h.group(1).toLowerCase(Locale.US);
                if (origins.contains(origin)) continue;
                boolean looksMedia = origin.contains("video") || origin.contains("stream")
                        || origin.contains("cdn") || origin.contains("hls") || origin.contains("edge")
                        || origin.contains("media");
                if (looksMedia) origins.add(0, origin);
                else origins.add(origin);
            }
            String pageHost = Naming.hostOf(pageUrl).toLowerCase(Locale.US);
            for (String p : rels) {
                for (String origin : origins) {
                    if (out.size() >= 14) break;
                    String u = origin + p;
                    if (!out.contains(u)) out.add(u);
                    if (origin.contains(pageHost)) break;
                }
            }
        }
        return new ArrayList<String>(out);
    }
}



