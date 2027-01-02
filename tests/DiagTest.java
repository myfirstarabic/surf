import com.vidgrab.app.Diagnostics;
import com.vidgrab.app.ScreenPlan;

public class DiagTest {
    static int pass = 0, fail = 0;

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    public static void main(String[] a) {
        String block = Diagnostics.build("https://site.example/watch?cam=1",
                "https://cdn.example.net/live/index.m3u8?t=abc", "403",
                Diagnostics.headerSummary(true, true, false, true), Diagnostics.source("network"),
                "0.14.0", "14 (API 34)", "السيرفر رفض المانيفست (403)");
        ok("block names the app", block.contains("app: 0.14.0"), block);
        ok("block names android", block.contains("android: 14 (API 34)"), block);
        ok("block carries the page", block.contains("page: https://site.example/watch?cam=1"), block);
        ok("block carries the manifest", block.contains("manifest: https://cdn.example.net"), block);
        ok("block carries the host", block.contains("host: cdn.example.net"), block);
        ok("block carries the status", block.contains("status: 403"), block);
        ok("block carries header presence",
                block.contains("كوكيز: موجودة") && block.contains("Origin: مفيش"), block);
        ok("block carries the source", block.contains("network (player request)"), block);
        ok("block has no device identifiers", !block.toLowerCase().contains("imei")
                && !block.toLowerCase().contains("android_id"), block);

        ok("header summary all present",
                Diagnostics.headerSummary(true, true, true, true).contains("UA: موجود"), "summary");
        ok("header summary none",
                Diagnostics.headerSummary(false, false, false, false).contains("كوكيز: مفيش"), "summary");

        int[] s = ScreenPlan.size(1080, 2400, 720);
        ok("screen size keeps 720 height", s[1] == 720, s[0] + "x" + s[1]);
        ok("screen size keeps aspect", Math.abs((s[0] / (double) s[1]) - (1080 / 2400.0)) < 0.02,
                s[0] + "x" + s[1]);
        ok("screen size is even", s[0] % 2 == 0 && s[1] % 2 == 0, s[0] + "x" + s[1]);
        int[] small = ScreenPlan.size(720, 1000, 1080);
        ok("never upscales", small[1] == 1000, small[0] + "x" + small[1]);
        int[] tall = ScreenPlan.size(720, 1280, 1080);
        ok("portrait downscale keeps height target", tall[1] == 1080, tall[0] + "x" + tall[1]);
        ok("bitrate ladder 1080", ScreenPlan.bitrateFor(1080) == 6000000, "1080");
        ok("bitrate ladder 360", ScreenPlan.bitrateFor(360) == 900000, "360");
        ok("expected size math", ScreenPlan.expectedBytes(3500000, 60) == 26250000L,
                String.valueOf(ScreenPlan.expectedBytes(3500000, 60)));
        ok("audio label app", ScreenPlan.audioLabel(ScreenPlan.AUDIO_APP).contains("صوت"), "app");
        ok("audio label blocked",
                ScreenPlan.audioLabel(ScreenPlan.AUDIO_SILENT_BLOCKED).contains("مانع"), "blocked");
        ok("quality line", ScreenPlan.describe(1280, 720, 3500000).contains("1280x720"), "describe");

        byte[] ts = new byte[400];
        ts[0] = 0x47;
        ts[188] = 0x47;
        ok("segment body named", com.vidgrab.app.LiveCheck.describeBody(ts).contains("TS"),
                com.vidgrab.app.LiveCheck.describeBody(ts));
        ok("page body named", com.vidgrab.app.LiveCheck.describeBody(
                "<!DOCTYPE html><html><body>x</body></html>".getBytes()).contains("صفحة"),
                com.vidgrab.app.LiveCheck.describeBody("<!DOCTYPE html><html><body>x</body></html>".getBytes()));
        ok("playlist body named", com.vidgrab.app.LiveCheck.describeBody(
                new byte[]{35, 69, 88, 84, 77, 51, 85}).contains("قائمة"),
                com.vidgrab.app.LiveCheck.describeBody(new byte[]{35, 69, 88, 84, 77, 51, 85}));
        ok("empty body named", com.vidgrab.app.LiveCheck.describeBody(new byte[0]).contains("فاضي"),
                com.vidgrab.app.LiveCheck.describeBody(new byte[0]));

        System.out.println("DIAG pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
