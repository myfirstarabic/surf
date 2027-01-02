import com.vidgrab.app.SiteRules;

public class SiteTest {

    static int pass = 0, fail = 0;

    static void ok(String name, boolean cond) {
        if (cond) { pass++; } else { fail++; System.out.println("FAIL " + name); }
    }

    static void eq(String name, Object got, Object want) {
        boolean same = got == null ? want == null : got.equals(want);
        if (!same) System.out.println("FAIL " + name + " got=" + got + " want=" + want);
        ok(name, same);
    }

    public static void main(String[] a) {
        // isTikTok / desktop UA
        ok("tiktok www", SiteRules.isTikTok("https://www.tiktok.com/@x/video/7234"));
        ok("tiktok bare", SiteRules.isTikTok("https://tiktok.com/@x"));
        ok("tiktok short", SiteRules.prefersDesktopUa("https://vm.tiktok.com/ZMabc123/"));
        ok("tiktok m.", SiteRules.prefersDesktopUa("https://m.tiktok.com/v/1.html"));
        ok("not tiktok", !SiteRules.isTikTok("https://youtube.com/watch?v=1"));
        ok("lookalike host", !SiteRules.isTikTok("https://nottiktok.com.evil.io/x"));
        ok("desktop only tiktok", !SiteRules.prefersDesktopUa("https://koselarab.com/x"));

        // app links
        ok("snssdk", SiteRules.isAppLink("snssdk1128://aweme/detail/7234567890"));
        ok("tiktok scheme", SiteRules.isAppLink("tiktok://video/1"));
        ok("intent tiktok", SiteRules.isAppLink(
                "intent://www.tiktok.com/@x/video/1#Intent;scheme=https;package=com.zhiliaoapp.musically;end"));
        ok("intent other app", !SiteRules.isAppLink(
                "intent://maps#Intent;scheme=geo;package=com.example.maps;end"));
        ok("plain https", !SiteRules.isAppLink("https://www.tiktok.com/@x/video/1"));

        // https recovery
        eq("intent fallback", SiteRules.httpsFromAppLink(
                "intent://www.tiktok.com/@x/video/1#Intent;scheme=snssdk1128;package=com.zhiliaoapp.musically;"
                        + "S.browser_fallback_url=https%3A%2F%2Fwww.tiktok.com%2F%40x%2Fvideo%2F1;end"),
                "https://www.tiktok.com/@x/video/1");
        eq("intent https scheme", SiteRules.httpsFromAppLink(
                "intent://www.tiktok.com/@y/video/2#Intent;scheme=https;package=com.zhiliaoapp.musically;end"),
                "https://www.tiktok.com/@y/video/2");
        eq("snssdk id", SiteRules.httpsFromAppLink("snssdk1128://aweme/detail/7234567890123"),
                "https://www.tiktok.com/@i/video/7234567890123");
        ok("snssdk no id", SiteRules.httpsFromAppLink("snssdk1128://aweme/open") == null);
        ok("not app link -> null", SiteRules.httpsFromAppLink("https://www.tiktok.com/@x/video/1") == null);

        // hosts
        eq("host plain", SiteRules.hostOf("https://www.tiktok.com/x"), "www.tiktok.com");
        eq("host port", SiteRules.hostOf("https://example.com:8443/a"), "example.com");
        eq("host userinfo", SiteRules.hostOf("https://user@host.example/a"), "host.example");
        eq("host null", SiteRules.hostOf(null), "");

        System.out.println("SITE pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
