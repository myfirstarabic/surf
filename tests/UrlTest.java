import com.vidgrab.app.UrlExtract;

public class UrlTest {
    static int pass = 0, fail = 0;
    static void ok(String n, String got, String want) {
        if (want == null ? got == null : want.equals(got)) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: got=" + got + " want=" + want); }
    }
    public static void main(String[] a) {
        ok("url inside arabic text", UrlExtract.firstUrl("شوف ده https://www.facebook.com/share/r/1Pz4eWQNaT/ حلو"),
                "https://www.facebook.com/share/r/1Pz4eWQNaT/");
        ok("trailing dot", UrlExtract.firstUrl("link: https://x.com/a?b=1."), "https://x.com/a?b=1");
        ok("arabic comma", UrlExtract.firstUrl("https://youtu.be/abc، وبعدين"), "https://youtu.be/abc");
        ok("bare domain", UrlExtract.firstUrl("facebook.com/share/r/1Pz4eWQNaT/"),
                "https://facebook.com/share/r/1Pz4eWQNaT/");
        ok("no url", UrlExtract.firstUrl("مفيش لينك هنا"), null);
        ok("file name is not host", UrlExtract.firstUrl("video.mp4"), null);
        ok("null safe", UrlExtract.firstUrl(null), null);
        ok("empty", UrlExtract.firstUrl("   "), null);
        ok("parenthesis", UrlExtract.firstUrl("(https://a.com/v/1)"), "https://a.com/v/1");
        ok("multiple picks first", UrlExtract.firstUrl("https://a.com/1 and https://b.com/2"), "https://a.com/1");

        // ---- TikTok share shapes ----
        ok("tiktok with arabic", UrlExtract.firstUrl("شوف الفيديو ده على TikTok: https://vm.tiktok.com/ZMk3x9abc/ 🎵"),
                "https://vm.tiktok.com/ZMk3x9abc/");
        ok("tiktok zero width", UrlExtract.firstUrl("https://vm.tiktok.com/ZMk3x9abc/\u200b"), "https://vm.tiktok.com/ZMk3x9abc/");
        ok("tiktok bare host", UrlExtract.firstUrl("vm.tiktok.com/ZMk3x9abc/"), "https://vm.tiktok.com/ZMk3x9abc/");
        ok("tiktok vt host", UrlExtract.firstUrl("vt.tiktok.com/ZS8xyz/"), "https://vt.tiktok.com/ZS8xyz/");
        ok("tiktok full video", UrlExtract.firstUrl("https://www.tiktok.com/@user/video/7300000000000000000"),
                "https://www.tiktok.com/@user/video/7300000000000000000");
        ok("tiktok html share", UrlExtract.firstUrl("<a href=\"https://vm.tiktok.com/ZMk3x9abc/\">TikTok</a>"),
                "https://vm.tiktok.com/ZMk3x9abc/");
        ok("guillemets", UrlExtract.firstUrl("«https://vm.tiktok.com/ZMk3x9abc/»"), "https://vm.tiktok.com/ZMk3x9abc/");
        ok("quoted", UrlExtract.firstUrl("\"https://vm.tiktok.com/ZMk3x9abc/\""), "https://vm.tiktok.com/ZMk3x9abc/");
        ok("tiktok rtl marks", UrlExtract.firstUrl("\u200fhttps://vm.tiktok.com/ZMk3x9abc/\u200e"), "https://vm.tiktok.com/ZMk3x9abc/");
        ok("tiktok newline", UrlExtract.firstUrl("TikTok\nhttps://vm.tiktok.com/ZMk3x9abc/\n"), "https://vm.tiktok.com/ZMk3x9abc/");
        ok("shortener detected", String.valueOf(UrlExtract.isShortener("https://vm.tiktok.com/ZMk3x9abc/")), "true");
        ok("not a shortener", String.valueOf(UrlExtract.isShortener("https://www.tiktok.com/@u/video/1")), "false");
        ok("nbsp stripped", UrlExtract.firstUrl("https://vm.tiktok.com/ZMk3x9abc/\u00a0"), "https://vm.tiktok.com/ZMk3x9abc/");
        System.out.println("\nURL pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
