package com.vidgrab.app;

import java.util.Locale;

/**
 * Builds browser user-agent and Accept-Language strings.
 * WebView's default UA carries a "; wv" token and an app token, which some bot
 * protections (Fastly, Cloudflare, Akamai) use to loop "verifying your browser".
 */
public class UserAgent {

    public static final String CHROME_VERSION = "131.0.0.0";

    /** Current Chrome-on-Android UA without the wv/app tokens. */
    public static String mobile(String androidVersion, String model, String chrome) {
        String av = blank(androidVersion) ? "14" : androidVersion;
        String m = blank(model) ? "Pixel 6" : model.replace(";", "").trim();
        String cv = blank(chrome) ? CHROME_VERSION : chrome;
        return "Mozilla/5.0 (Linux; Android " + av + "; " + m + ") AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/" + cv + " Mobile Safari/537.36";
    }

    /** Desktop Chrome UA for sites that only behave on desktop. */
    public static String desktop(String osToken, String chrome) {
        String os = blank(osToken) ? "Windows NT 10.0; Win64; x64" : osToken;
        String cv = blank(chrome) ? CHROME_VERSION : chrome;
        return "Mozilla/5.0 (" + os + ") AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/" + cv + " Safari/537.36";
    }

    /** "ar-EG,ar;q=0.9,en-US;q=0.8,en;q=0.7" from the device locale. */
    public static String acceptLanguage(Locale locale) {
        if (locale == null) return "en-US,en;q=0.9";
        String lang = locale.getLanguage();
        String country = locale.getCountry();
        if (blank(lang)) return "en-US,en;q=0.9";
        String primary = blank(country) ? lang : lang + "-" + country;
        StringBuilder sb = new StringBuilder(primary);
        if (!primary.equalsIgnoreCase(lang)) sb.append(",").append(lang).append(";q=0.9");
        if (!lang.equalsIgnoreCase("en")) {
            sb.append(",en-US;q=0.8,en;q=0.7");
        } else {
            sb.append(",en;q=0.9");
        }
        return sb.toString();
    }

    /** True when a UA string still exposes the WebView/app markers. */
    public static boolean hasWebViewMarkers(String ua) {
        if (ua == null) return true;
        String low = ua.toLowerCase(Locale.US);
        return low.contains("; wv") || low.contains("wv)") || low.contains("version/4.0")
                || low.contains("; app") || low.contains("app_");
    }

    static boolean blank(String s) {
        return s == null || s.trim().length() == 0;
    }
}



