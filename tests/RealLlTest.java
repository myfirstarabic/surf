import com.vidgrab.app.Control;
import com.vidgrab.app.Http;
import com.vidgrab.app.LiveCheck;
import com.vidgrab.app.LiveRecorder;
import com.vidgrab.app.M3u8;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/** Records a playlist that carries only #EXT-X-PART entries, built from real fMP4 segments. */
public class RealLlTest {
    static int pass = 0, fail = 0;
    static final String BASE = "http://127.0.0.1:8811";

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    public static void main(String[] a) throws Exception {
        Map<String, String> h = new HashMap<String, String>();
        LiveCheck.Result r = LiveCheck.inspect(BASE + "/real/index.m3u8", h, 720);
        ok("real parts-only playlist is live", r.status == LiveCheck.LIVE, r.reason);
        ok("parts counted", r.segments > 0, "segments " + r.segments);

        final File out = new File("/tmp/real_ll.mp4");
        if (out.exists()) out.delete();
        final Control c = new Control();
        final LiveRecorder rec = new LiveRecorder(h);
        rec.setNoSegmentTimeoutMs(8000);
        Thread stopper = new Thread(new Runnable() {
            public void run() {
                try { Thread.sleep(8000); } catch (Exception ignored) { }
                c.cancel();
            }
        });
        stopper.start();
        String err = null;
        try {
            rec.record(out, BASE + "/real/index.m3u8", 10, new LiveRecorder.Listener() {
                public void onTick(long ms, int segs, long bytes) { }
                public void onGap(int missed) { }
                public void onDiscontinuity() { }
                public void onNote(String n) { }
            }, c);
        } catch (Exception e) {
            err = e.getMessage();
        }
        ok("recorded", err == null || err.contains("cancelled"), "err " + err);
        ok("output has bytes", out.length() > 50000, "bytes " + out.length());
        ok("pieces written", rec.segments() >= 4, "pieces " + rec.segments());

        Http.Resp st = Http.get(BASE + "/stats", new HashMap<String, String>());
        String json = new String(st.bytes, "UTF-8");
        int dup = 0, fetched = 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"/(?:real/)?(seg[0-9]+\\.m4s|init\\.mp4)\": (\\d+)").matcher(json);
        while (m.find()) {
            fetched++;
            if (Integer.parseInt(m.group(2)) > 1) dup++;
        }
        ok("each real piece fetched once", dup == 0 && fetched > 0, "files " + fetched + " dup " + dup);
        System.out.println("REALLL pass=" + pass + " fail=" + fail + " bytes=" + out.length()
                + " pieces=" + rec.segments());
        if (fail > 0) System.exit(1);
    }
}
