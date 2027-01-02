import com.vidgrab.app.Control;
import com.vidgrab.app.LiveCheck;
import com.vidgrab.app.LiveRecorder;
import com.vidgrab.app.PageResolver;

import java.io.File;
import java.util.Map;

public class QualityTest {
    public static void main(String[] a) throws Exception {
        String page = a[0];
        Map<String, String> headers = com.vidgrab.app.Http.headers("", "");
        headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");

        int[] heights = {1080, 720, 480, 360};
        for (int target : heights) {
            PageResolver.Result res = PageResolver.resolve(page, headers, target);
            if (!res.ok) {
                System.out.println("target=" + target + " resolve failed: " + res.error);
                continue;
            }
            LiveCheck.Result check = LiveCheck.inspect(res.url, headers, target);
            if (check.status != LiveCheck.LIVE) {
                System.out.println("target=" + target + " not live: " + check.reason);
                continue;
            }
            final File out = new File("/tmp/q_" + target + ".ts");
            if (out.exists()) out.delete();
            final Control c = new Control();
            final LiveRecorder rec = new LiveRecorder(headers);
            rec.setNoSegmentTimeoutMs(20000);
            Thread stopper = new Thread(new Runnable() {
                public void run() {
                    try { Thread.sleep(10000); } catch (Exception ignored) { }
                    c.cancel();
                }
            });
            stopper.start();
            long t0 = System.currentTimeMillis();
            try {
                rec.record(out, check.mediaUrl, 10, new LiveRecorder.Listener() {
                    public void onTick(long ms, int segs, long bytes) { }
                    public void onGap(int missed) { }
                    public void onDiscontinuity() { }
                    public void onNote(String n) { }
                }, c);
            } catch (Exception ignored) { }
            long ms = System.currentTimeMillis() - t0;
            double mbps = out.length() > 0 ? (out.length() * 8.0 / 1000000.0) / (ms / 1000.0) : 0;
            System.out.println(String.format(java.util.Locale.US,
                    "target=%d used=%s segments=%d seconds=%.1f bytes=%d mbps=%.2f perMinuteMB=%.0f",
                    target, check.quality, rec.segments(), rec.recordedSeconds(), out.length(),
                    mbps, mbps * 60 / 8));
        }
    }
}
