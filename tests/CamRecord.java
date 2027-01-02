import com.vidgrab.app.Control;
import com.vidgrab.app.LiveCheck;
import com.vidgrab.app.LiveRecorder;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/** Records a live URL for N seconds the way RecordService does, and reports the outcome. */
public class CamRecord {
    public static void main(String[] a) throws Exception {
        final String url = a[0];
        final int seconds = Integer.parseInt(a[1]);
        final File out = new File(a[2]);
        if (out.exists()) out.delete();

        final Map<String, String> headers = new HashMap<String, String>();
        LiveCheck.Result check = LiveCheck.inspect(url, headers);
        System.out.println("check.status=" + check.status + " reason=" + check.reason
                + " quality=" + check.quality + " segments=" + check.segments);

        final Control c = new Control();
        final LiveRecorder rec = new LiveRecorder(headers);
        rec.setNoSegmentTimeoutMs(20000);
        Thread stopper = new Thread(new Runnable() {
            public void run() {
                try { Thread.sleep(seconds * 1000L); } catch (Exception ignored) { }
                c.cancel();
            }
        });
        stopper.start();
        String error = null;
        try {
            rec.record(out, check.mediaUrl, 10, new LiveRecorder.Listener() {
                public void onTick(long ms, int segs, long bytes) { }
                public void onGap(int missed) { }
                public void onDiscontinuity() { }
                public void onNote(String n) { }
            }, c);
        } catch (Exception e) {
            error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        System.out.println("record error=" + error + " segments=" + rec.segments()
                + " bytes=" + rec.bytes() + " fileBytes=" + out.length()
                + " fmp4=" + rec.isFmp4() + " reason=" + rec.reason());
    }
}
