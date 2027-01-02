import com.vidgrab.app.Control;
import com.vidgrab.app.Http;
import com.vidgrab.app.LiveCheck;
import com.vidgrab.app.LiveRecorder;
import com.vidgrab.app.M3u8;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

public class LlHlsTest {
    static int pass = 0, fail = 0;
    static final String BASE = "http://127.0.0.1:8810";

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    public static void main(String[] a) throws Exception {
        String only = "#EXTM3U\n#EXT-X-VERSION:9\n#EXT-X-TARGETDURATION:1\n"
                + "#EXT-X-PART-INF:PART-TARGET=0.5\n#EXT-X-MEDIA-SEQUENCE:7\n"
                + "#EXT-X-PART:DURATION=0.5,URI=\"p7.0.mp4\",INDEPENDENT=YES\n"
                + "#EXT-X-PART:DURATION=0.5,URI=\"p7.1.mp4\"\n"
                + "#EXT-X-PRELOAD-HINT:TYPE=PART,URI=\"p7.2.mp4\"\n";
        M3u8 pl = M3u8.parse(only, "https://cdn.x/ll/index.m3u8");
        ok("parts parsed", pl.parts.size() == 2, "parts " + pl.parts.size());
        ok("no segments yet", pl.segments.isEmpty(), "segments " + pl.segments.size());
        ok("preload hint kept aside", pl.preloadHintUri != null
                && pl.preloadHintUri.endsWith("p7.2.mp4"), String.valueOf(pl.preloadHintUri));
        ok("preload hint is not a part", !pl.parts.get(1).url.endsWith("p7.2.mp4"),
                pl.parts.get(1).url);
        ok("part seq from media sequence", pl.parts.get(0).seq == 7, "seq " + pl.parts.get(0).seq);
        ok("part indexes ordered", pl.parts.get(0).index == 0 && pl.parts.get(1).index == 1,
                pl.parts.get(0).index + "," + pl.parts.get(1).index);

        Map<String, String> h = new HashMap<String, String>();
        LiveCheck.Result early = LiveCheck.inspect(BASE + "/ll/index.m3u8", h, 720);
        ok("parts-only playlist is live", early.status == LiveCheck.LIVE, early.reason);
        ok("counts parts as media", early.segments > 0, "segments " + early.segments);

        final File out = new File("/tmp/ll.ts");
        if (out.exists()) out.delete();
        final Control c = new Control();
        final LiveRecorder rec = new LiveRecorder(h);
        rec.setNoSegmentTimeoutMs(10000);
        Thread stopper = new Thread(new Runnable() {
            public void run() {
                try { Thread.sleep(9000); } catch (Exception ignored) { }
                c.cancel();
            }
        });
        stopper.start();
        String error = null;
        try {
            rec.record(out, BASE + "/ll/index.m3u8", 10, new LiveRecorder.Listener() {
                public void onTick(long ms, int segs, long bytes) { }
                public void onGap(int missed) { }
                public void onDiscontinuity() { }
                public void onNote(String n) { }
            }, c);
        } catch (Exception e) {
            error = e.getMessage();
        }
        ok("recorded without failing", error == null || error.contains("cancelled"), "error " + error);
        ok("bytes written", out.length() > 0, "bytes " + out.length());
        ok("many pieces written", rec.segments() > 6, "segments " + rec.segments());

        Http.Resp stats = Http.get(BASE + "/stats", new HashMap<String, String>());
        String json = new String(stats.bytes, "UTF-8");
        ok("preload hint never fetched", json.contains("\"preload\": 0"), json);

        // The playlist repeats every part on each reload: each one may be fetched once only.
        int parts = 0, segs = 0, repeats = 0;
        long expected = 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"(/ll/(?:part|seg)[0-9]+\\.(?:mp4|ts))\": (\\d+)").matcher(json);
        while (m.find()) {
            int n = Integer.parseInt(m.group(2));
            if (n > 1) repeats++;
            if (m.group(1).contains("part")) { parts++; expected += 1024L; }
            else { segs++; expected += 1024L; }
        }
        ok("each piece fetched exactly once", repeats == 0 && parts > 0,
                "parts " + parts + " segs " + segs + " repeats " + repeats);
        ok("file holds each piece once, in order", out.length() == expected,
                "bytes " + out.length() + " expected " + expected
                        + " (parts " + parts + " segs " + segs + ")");
        // Order: the marker at each 1000/1200-byte piece boundary must increase.
        byte[] data = java.nio.file.Files.readAllBytes(out.toPath());
        int at = 0, lastP = -1, lastS = -1, pieces = 0;
        boolean ordered = true;
        while (at + 5 <= data.length) {
            int len = 1024;
            if (at + len > data.length) break;
            int n = Integer.parseInt(new String(data, at + 2, 4, "UTF-8"));
            if (data[at + 1] == 'P') {
                if (n <= lastP) ordered = false;
                lastP = n;
            } else {
                if (n <= lastS) ordered = false;
                lastS = n;
            }
            pieces++;
            at += len;
        }
        ok("pieces appended in order", ordered && pieces == parts + segs,
                "pieces " + pieces + " ordered " + ordered
                        + " lastPart " + lastP + " lastSeg " + lastS);

        M3u8 vod = M3u8.parse(only, "https://cdn.x/ll/index.m3u8");
        vod.synthesizeSegmentsFromParts();
        ok("parts grouped into a segment", vod.segments.size() == 1, "segments " + vod.segments.size());
        ok("grouped segment keeps its parts", vod.segments.get(0).parts != null
                && vod.segments.get(0).parts.size() == 2, "parts in segment");

        // A playlist with only a preload hint is a starting stream, not a dead one.
        LiveCheck.Result hint = LiveCheck.inspect(BASE + "/ll/empty.m3u8", h, 720);
        ok("preload-only playlist is not a failure", hint.status == LiveCheck.LIVE, hint.reason);

        // With no bytes at all the recorder must still give up after the window, with a real reason.
        final File out2 = new File("/tmp/ll_empty.ts");
        if (out2.exists()) out2.delete();
        final Control c2 = new Control();
        final LiveRecorder rec2 = new LiveRecorder(h);
        rec2.setNoSegmentTimeoutMs(3000);
        long t0 = System.currentTimeMillis();
        String err2 = null;
        try {
            rec2.record(out2, BASE + "/ll/empty.m3u8", 10, new LiveRecorder.Listener() {
                public void onTick(long ms, int segs, long bytes) { }
                public void onGap(int missed) { }
                public void onDiscontinuity() { }
                public void onNote(String n) { }
            }, c2);
        } catch (Exception e) {
            err2 = e.getMessage();
        }
        long waited = System.currentTimeMillis() - t0;
        ok("silent stream fails after the window, not before",
                err2 != null && waited >= 2900 && waited < 15000, "waited " + waited + " err " + err2);
        ok("silent stream error names the cause",
                err2 != null && err2.contains("مفيش بايت"), String.valueOf(err2));

        System.out.println("LLHLS pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
