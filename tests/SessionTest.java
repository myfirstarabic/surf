import com.vidgrab.app.Http;
import com.vidgrab.app.LiveCheck;
import com.vidgrab.app.PageFetch;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public class SessionTest {
    static int pass = 0, fail = 0;
    static final String BASE = "http://127.0.0.1:8809";

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    public static void main(String[] a) throws Exception {
        Map<String, String> bare = new HashMap<String, String>();
        LiveCheck.Result denied = LiveCheck.inspect(BASE + "/live.m3u8", bare, 720);
        ok("session-less request fails", denied.status == LiveCheck.FAILED, "status " + denied.status);
        ok("message names the refusal", denied.reason.contains("403"), denied.reason);
        ok("message says cookies were missing", denied.reason.contains("كوكيز"), denied.reason);
        ok("message does not say try again", !denied.reason.contains("شغّل الفيديو"), denied.reason);
        ok("diagnostic carries the host", denied.diagnostic.contains("127.0.0.1"), denied.diagnostic);
        ok("diagnostic lists headers",
                denied.diagnostic.contains("Referer") && denied.diagnostic.contains("Origin"),
                denied.diagnostic);

        PageFetch.setHost(new PageFetch.Host() {
            public boolean start(final String id, final String url) {
                new Thread(new Runnable() {
                    public void run() {
                        try {
                            Map<String, String> h = Http.headers("session=ok", BASE + "/page");
                            Http.Resp r = Http.get(url, h);
                            // The real bridge base64-encodes the body for binary fetches (ids "pb..").
                            String body = id.startsWith("pb")
                                    ? java.util.Base64.getEncoder().encodeToString(r.bytes)
                                    : new String(r.bytes, "UTF-8");
                            PageFetch.complete(id, r.code, body, "");
                        } catch (IOException e) {
                            PageFetch.complete(id, 0, "", e.toString());
                        }
                    }
                }).start();
                return true;
            }
        });

        LiveCheck.Result viaPage = LiveCheck.inspect(BASE + "/live.m3u8", bare, 720);
        ok("page-context fetch rescues it", viaPage.status == LiveCheck.LIVE, "status " + viaPage.status);
        ok("knows it came through the page", viaPage.viaPage, "viaPage false");
        ok("segments parsed from page body", viaPage.segments >= 3, "segments " + viaPage.segments);

        String script = PageFetch.script("id1", "http://x/?a=\");alert(1);//");
        ok("script escapes quotes", !script.contains("alert(1));//"), script);
        ok("script mentions credentials", script.contains("credentials:'include'"), script);

        final com.vidgrab.app.LiveRecorder rec = new com.vidgrab.app.LiveRecorder(bare);
        rec.setNoSegmentTimeoutMs(8000);
        rec.setByteFetcher(new com.vidgrab.app.LiveRecorder.ByteFetcher() {
            public byte[] fetch(String url) {
                PageFetch.Result r = PageFetch.fetchBinary(url, 8000);
                if (!r.ok) return null;
                return PageFetch.decodeBase64(r.body);
            }
        });
        final com.vidgrab.app.Control ctl = new com.vidgrab.app.Control();
        Thread stopper = new Thread(new Runnable() {
            public void run() {
                try { Thread.sleep(5000); } catch (Exception ignored) { }
                ctl.cancel();
            }
        });
        stopper.start();
        java.io.File out = new java.io.File("/tmp/session_rec.ts");
        if (out.exists()) out.delete();
        try {
            rec.record(out, viaPage.mediaUrl, 3, new com.vidgrab.app.LiveRecorder.Listener() {
                public void onTick(long ms, int segs, long bytes) { }
                public void onGap(int missed) { }
                public void onDiscontinuity() { }
                public void onNote(String n) { }
            }, ctl);
        } catch (Exception ignored) { }
        ok("segments rescued through the page", rec.segments() > 0 && out.length() > 0,
                "segments " + rec.segments() + " bytes " + out.length());

        System.out.println("SESSION pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
