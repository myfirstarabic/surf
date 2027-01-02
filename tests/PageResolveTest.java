import com.vidgrab.app.Control;
import com.vidgrab.app.LiveCheck;
import com.vidgrab.app.LiveRecorder;
import com.vidgrab.app.PageResolver;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.HashMap;
import java.util.Map;

public class PageResolveTest {
    public static void main(String[] a) throws Exception {
        BufferedReader r = new BufferedReader(new FileReader("/tmp/ec_pages.tsv"));
        String page;
        int i = 0;
        while ((page = r.readLine()) != null) {
            if (page.trim().length() == 0) continue;
            i++;
            System.out.println("== " + page.trim());
            Map<String, String> headers = com.vidgrab.app.Http.headers("", "");
            headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");
            PageResolver.Result res = PageResolver.resolve(page.trim(), headers);
            System.out.println("   resolved=" + res.ok + " tried=" + res.tried
                    + " dash=" + res.dash + " host=" + com.vidgrab.app.Naming.hostOf(res.url)
                    + " error=" + res.error);
            if (!res.ok) continue;

            final File out = new File("/tmp/pr_" + i + ".ts");
            if (out.exists()) out.delete();
            final Control c = new Control();
            final LiveRecorder rec = new LiveRecorder(headers);
            rec.setNoSegmentTimeoutMs(20000);
            Thread stopper = new Thread(new Runnable() {
                public void run() {
                    try { Thread.sleep(6000); } catch (Exception ignored) { }
                    c.cancel();
                }
            });
            stopper.start();
            String error = null;
            try {
                rec.record(out, res.url, 10, new LiveRecorder.Listener() {
                    public void onTick(long ms, int segs, long bytes) { }
                    public void onGap(int missed) { }
                    public void onDiscontinuity() { }
                    public void onNote(String n) { }
                }, c);
            } catch (Exception e) {
                error = e.getMessage();
            }
            System.out.println("   recorded segments=" + rec.segments() + " bytes=" + rec.bytes()
                    + " error=" + error + " file=/tmp/pr_" + i + ".ts");
        }
        r.close();
    }
}
