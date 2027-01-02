package com.vidgrab.app;

/** Plain-text diagnostic block a user can copy and send, so one failed attempt explains itself. */
public class Diagnostics {

    public static String build(String pageUrl, String manifestUrl, String status,
                               String headers, String source, String appVersion,
                               String androidVersion, String note) {
        StringBuilder sb = new StringBuilder();
        sb.append("Surf diagnostic\n");
        sb.append("app: ").append(nz(appVersion)).append("\n");
        sb.append("android: ").append(nz(androidVersion)).append("\n");
        sb.append("page: ").append(nz(pageUrl)).append("\n");
        sb.append("manifest: ").append(nz(manifestUrl)).append("\n");
        sb.append("host: ").append(Naming.hostOf(manifestUrl)).append("\n");
        sb.append("status: ").append(nz(status)).append("\n");
        sb.append("headers: ").append(nz(headers)).append("\n");
        sb.append("source: ").append(nz(source)).append("\n");
        if (note != null && note.length() > 0) sb.append("note: ").append(note).append("\n");
        return sb.toString();
    }

    public static String headerSummary(boolean cookie, boolean referer, boolean origin, boolean ua) {
        return "كوكيز: " + (cookie ? "موجودة" : "مفيش")
                + " · Referer: " + (referer ? "موجود" : "مفيش")
                + " · Origin: " + (origin ? "موجود" : "مفيش")
                + " · UA: " + (ua ? "موجود" : "مفيش");
    }

    public static String source(String raw) {
        if ("page".equals(raw)) return "page (page HTML/JS)";
        if ("network".equals(raw)) return "network (player request)";
        if ("element".equals(raw)) return "element (video src)";
        return raw == null ? "unknown" : raw;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}



