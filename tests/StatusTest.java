import com.vidgrab.app.*;

public class StatusTest {
    static int pass = 0, fail = 0;
    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }
    public static void main(String[] a) {
        DownloadRecord r = new DownloadRecord();
        r.kind = M3u8.KIND_FILE;
        r.total = 1000000;
        r.done = 250000;
        r.state = DownloadRecord.RUNNING;
        ok("file percent", r.percent() == 25, "p=" + r.percent());
        ok("file status has sizes", r.statusLine().contains("244.1 KB") && r.statusLine().contains("976.6 KB"),
                r.statusLine());

        r.state = DownloadRecord.DONE;
        ok("done percent", r.percent() == 100, "p=" + r.percent());
        ok("done status", r.statusLine().startsWith("تم الحفظ"), r.statusLine());

        DownloadRecord h = new DownloadRecord();
        h.kind = M3u8.KIND_HLS;
        h.segDone = 30;
        h.segTotal = 120;
        h.state = DownloadRecord.RUNNING;
        h.note = "4.2 MB";
        ok("hls percent", h.percent() == 25, "p=" + h.percent());
        ok("hls status", h.statusLine().contains("مقطع 30 من 120"), h.statusLine());

        h.state = DownloadRecord.PAUSED;
        ok("paused status", h.statusLine().startsWith("متوقف"), h.statusLine());

        h.state = DownloadRecord.ERROR;
        h.error = "الموقع رفض التحميل (403)";
        ok("error status", h.statusLine().contains("403"), h.statusLine());

        h.state = DownloadRecord.CANCELLED;
        ok("cancelled status", h.statusLine().equals("اتلغى"), h.statusLine());

        DownloadRecord unknown = new DownloadRecord();
        unknown.state = DownloadRecord.RUNNING;
        unknown.total = -1;
        ok("unknown size percent", unknown.percent() == 0, "p=" + unknown.percent());

        // round-trip persistence
        DownloadRecord p = new DownloadRecord();
        p.id = 5; p.url = "https://x/y.mp4"; p.fileName = "y.mp4";
        p.state = DownloadRecord.RUNNING; p.segDone = 7; p.segTotal = 9; p.done = 1234;
        DownloadRecord back = DownloadRecord.fromJson(p.toJson());
        ok("json roundtrip", back.id == 5 && back.url.equals("https://x/y.mp4")
                && back.segDone == 7 && back.done == 1234, back.url);
        ok("running becomes paused after restart", back.state == DownloadRecord.PAUSED, "state=" + back.state);

        System.out.println("\nSTATUS pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
