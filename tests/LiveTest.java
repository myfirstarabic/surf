import com.vidgrab.app.*;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LiveTest {
    static int pass = 0, fail = 0;
    static final String BASE = "http://127.0.0.1:8801";
    static File tmp;

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    static List<Integer> markers(File f) throws Exception {
        String s = new String(Files.readAllBytes(f.toPath()), "ISO-8859-1");
        Matcher m = Pattern.compile("SEG(\\d{3})-").matcher(s);
        List<Integer> out = new ArrayList<Integer>();
        while (m.find()) {
            int v = Integer.parseInt(m.group(1));
            if (out.isEmpty() || out.get(out.size() - 1) != v) out.add(v);
        }
        return out;
    }

    public static void main(String[] a) throws Exception {
        tmp = new File(System.getProperty("java.io.tmpdir"), "vidgrab-live");
        tmp.mkdirs();
        Map<String, String> h = Http.headers(null, null);

        // ---- 1. live rolling window: record ~6s, then stop ----
        File out = new File(tmp, "live.ts");
        if (out.exists()) out.delete();
        final Control c = new Control();
        final long[] ticks = new long[]{0};
        final int[] gaps = new int[]{0};
        final int[] disc = new int[]{0};
        LiveRecorder rec = new LiveRecorder(h);
        final Exception[] err = new Exception[1];
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    rec.record(out, BASE + "/live/index.m3u8", 5, new LiveRecorder.Listener() {
                        public void onTick(long ms, int segs, long bytes) { ticks[0] = ms; }
                        public void onGap(int missed) { gaps[0] += missed; }
                        public void onDiscontinuity() { disc[0]++; }
                        public void onNote(String note) { }
                    }, c);
                } catch (Exception e) {
                    err[0] = e;
                }
            }
        });
        t.start();
        Thread.sleep(6000);
        c.cancel();
        t.join(15000);

        ok("stop is clean", err[0] instanceof StopException && ((StopException) err[0]).cancelled,
                "err=" + err[0]);
        ok("file has data", out.length() > 0, "len=" + out.length());
        List<Integer> seqs = markers(out);
        ok("segments appended", seqs.size() >= 3, "n=" + seqs.size());
        boolean ordered = true, unique = true;
        for (int i = 0; i < seqs.size(); i++) {
            if (i > 0 && seqs.get(i) <= seqs.get(i - 1)) ordered = false;
            for (int j = 0; j < i; j++) if (seqs.get(i).equals(seqs.get(j))) unique = false;
        }
        ok("in order", ordered, seqs.toString());
        ok("no duplicates", unique, seqs.toString());
        ok("tick reported", ticks[0] > 0, "ms=" + ticks[0]);
        ok("size matches segments", out.length() == seqs.size() * 8192L,
                out.length() + " vs " + (seqs.size() * 8192L));
        System.out.println("      recorded seqs=" + seqs + " disc=" + disc[0] + " gaps=" + gaps[0]);

        // ---- 2. flaky playlist: recording survives 500s ----
        File out2 = new File(tmp, "flaky.ts");
        if (out2.exists()) out2.delete();
        final Control c2 = new Control();
        LiveRecorder rec2 = new LiveRecorder(h);
        final Exception[] err2 = new Exception[1];
        Thread t2 = new Thread(new Runnable() {
            public void run() {
                try {
                    rec2.record(out2, BASE + "/live/flaky.m3u8", 8, null, c2);
                } catch (Exception e) {
                    err2[0] = e;
                }
            }
        });
        t2.start();
        Thread.sleep(6000);
        c2.cancel();
        t2.join(15000);
        ok("flaky: still records", out2.length() > 0 && markers(out2).size() >= 2,
                "len=" + out2.length() + " err=" + err2[0]);

        // ---- 3. ENDLIST: recorder stops by itself ----
        File out3 = new File(tmp, "end.ts");
        if (out3.exists()) out3.delete();
        LiveRecorder rec3 = new LiveRecorder(h);
        rec3.record(out3, BASE + "/live/end.m3u8", 3, null, new Control());
        List<Integer> endSeqs = markers(out3);
        ok("endlist stops", endSeqs.size() == 6, "n=" + endSeqs.size());
        ok("endlist complete", endSeqs.toString().equals("[0, 1, 2, 3, 4, 5]"), endSeqs.toString());
        ok("endlist ended flag", rec3.ended(), "not ended");

        System.out.println("\nLIVE pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
