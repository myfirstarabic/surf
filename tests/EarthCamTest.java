import com.vidgrab.app.Control;
import com.vidgrab.app.LiveCheck;
import com.vidgrab.app.LiveRecorder;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.HashMap;
import java.util.Map;

/** Runs LiveCheck and the recorder against real live pages listed in /tmp/ec_urls.tsv. */
public class EarthCamTest {
    public static void main(String[] a) throws Exception {
        BufferedReader r = new BufferedReader(new FileReader("/tmp/ec_urls.tsv"));
        String line;
        int i = 0;
        while ((line = r.readLine()) != null) {
            String[] parts = line.split("\t");
            if (parts.length < 2) continue;
            final String page = parts[0];
            final String url = parts[1];
            i++;
            System.out.println("== " + page);

            Map<String, String> noRef = new HashMap<String, String>();
            LiveCheck.Result bad = LiveCheck.inspect(url, noRef);
            System.out.println("   without referer: status=" + bad.status + " reason=" + bad.reason);

            Map<String, String> headers = com.vidgrab.app.Http.headers("", page);
            headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");
            LiveCheck.Result ok = LiveCheck.inspect(url, headers);
            System.out.println("   with referer: status=" + ok.status + " quality=" + ok.quality
                    + " segments=" + ok.segments + " reason=" + ok.reason);
            if (ok.status != LiveCheck.LIVE) continue;

            final File out = new File("/tmp/ec_" + i + ".ts");
            if (out.exists()) out.delete();
            final Control c = new Control();
            final LiveRecorder rec = new LiveRecorder(headers);
            rec.setNoSegmentTimeoutMs(20000);
            Thread stopper = new Thread(new Runnable() {
                public void run() {
                    try { Thread.sleep(8000); } catch (Exception ignored) { }
                    c.cancel();
                }
            });
            stopper.start();
            String error = null;
            try {
                rec.record(out, ok.mediaUrl, 10, new LiveRecorder.Listener() {
                    public void onTick(long ms, int segs, long bytes) { }
                    public void onGap(int missed) { }
                    public void onDiscontinuity() { }
                    public void onNote(String n) { }
                }, c);
            } catch (Exception e) {
                error = e.getMessage();
            }
            System.out.println("   recorded: segments=" + rec.segments() + " bytes=" + rec.bytes()
                    + " fmp4=" + rec.isFmp4() + " error=" + error
                    + " file=/tmp/ec_" + i + ".ts");
        }
        r.close();
    }
}
