import com.vidgrab.app.Control;
import com.vidgrab.app.LiveCheck;
import com.vidgrab.app.LiveRecorder;
import com.vidgrab.app.PageResolver;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

public class ContinuityTest {
    static int pass = 0, fail = 0;

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    public static void main(String[] a) throws Exception {
        final String page = "http://127.0.0.1:8808/page";
        final Map<String, String> headers = new HashMap<String, String>();
        final File out = new File("/tmp/continuity.ts");
        if (out.exists()) out.delete();

        PageResolver.Result first = PageResolver.resolve(page, headers);
        ok("manifest resolved from page", first.ok, first.error);
        LiveCheck.Result check = LiveCheck.inspect(first.url, headers);
        ok("resolved manifest is live", check.status == LiveCheck.LIVE, check.reason);

        final LiveRecorder rec = new LiveRecorder(headers);
        rec.setNoSegmentTimeoutMs(15000);
        rec.setRenewWindowMs(20000);
        rec.setUrlProvider(new LiveRecorder.UrlProvider() {
            public String fresh() {
                PageResolver.Result again = PageResolver.resolve(page, headers);
                return again.ok ? again.url : "";
            }
        });
        final Control c = new Control();
        Thread stopper = new Thread(new Runnable() {
            public void run() {
                try { Thread.sleep(40000); } catch (Exception ignored) { }
                c.cancel();
            }
        });
        stopper.start();
        String error = null;
        try {
            rec.record(out, first.url, 10, new LiveRecorder.Listener() {
                public void onTick(long ms, int segs, long bytes) { }
                public void onGap(int missed) { }
                public void onDiscontinuity() { }
                public void onNote(String n) { }
            }, c);
        } catch (Exception e) {
            error = e.getMessage();
        }
        System.out.println("segments=" + rec.segments() + " renewals=" + rec.renewals()
                + " seconds=" + rec.recordedSeconds() + " bytes=" + out.length() + " error=" + error);
        boolean stoppedByUser = error == null || error.contains("cancelled");
        ok("no failure while renewing", stoppedByUser, "error " + error);
        ok("renewed several times", rec.renewals() >= 3, "renewals " + rec.renewals());
        ok("kept capturing", rec.segments() >= 15, "segments " + rec.segments());
        ok("one growing file", out.length() > 0, "bytes " + out.length());
        ok("counted captured seconds", rec.recordedSeconds() > 10, "seconds " + rec.recordedSeconds());

        System.out.println("CONTINUITY pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
