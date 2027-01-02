import com.vidgrab.app.LiveCheck;

import java.util.HashMap;

public class LiveFailTest {
    static int pass = 0, fail = 0;
    static final String B = "http://127.0.0.1:8804";

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    public static void main(String[] a) {
        HashMap<String, String> h = new HashMap<String, String>();

        LiveCheck.Result mpd = LiveCheck.inspect(B + "/man.mpd", h);
        ok("dash rejected", mpd.status == LiveCheck.FAILED, "status " + mpd.status);
        ok("dash reason names DASH", mpd.reason.contains("DASH"), mpd.reason);

        LiveCheck.Result denied = LiveCheck.inspect(B + "/403.m3u8", h);
        ok("403 rejected", denied.status == LiveCheck.FAILED, "status " + denied.status);
        ok("403 reason is actionable", denied.reason.contains("403"), denied.reason);

        LiveCheck.Result html = LiveCheck.inspect(B + "/html.m3u8", h);
        ok("html rejected", html.status == LiveCheck.FAILED, "status " + html.status);
        ok("html reason explains", html.reason.contains("HLS"), html.reason);

        LiveCheck.Result empty = LiveCheck.inspect(B + "/empty.m3u8", h);
        ok("empty playlist rejected", empty.status == LiveCheck.FAILED, "status " + empty.status);
        ok("empty reason explains", empty.reason.contains("مقاطع"), empty.reason);

        LiveCheck.Result masterEmpty = LiveCheck.inspect(B + "/masterempty.m3u8", h);
        ok("variantless master rejected", masterEmpty.status == LiveCheck.FAILED, "status " + masterEmpty.status);

        LiveCheck.Result vod = LiveCheck.inspect(B + "/vod.m3u8", h);
        ok("vod detected as not live", vod.status == LiveCheck.VOD, "status " + vod.status);
        ok("vod reason says not live", vod.reason.contains("مش بث حي"), vod.reason);
        ok("vod has segments", vod.segments == 2, "segments " + vod.segments);

        LiveCheck.Result missing = LiveCheck.inspect(B + "/nothing.m3u8", h);
        ok("404 rejected", missing.status == LiveCheck.FAILED, "status " + missing.status);
        ok("404 reason names code", missing.reason.contains("404"), missing.reason);

        System.out.println("LIVEFAIL pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
