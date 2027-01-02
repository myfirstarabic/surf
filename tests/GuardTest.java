import com.vidgrab.app.Control;
import com.vidgrab.app.FileGate;
import com.vidgrab.app.HlsDownloader;
import com.vidgrab.app.LiveRecorder;
import com.vidgrab.app.M3u8;
import com.vidgrab.app.MediaGuard;
import com.vidgrab.app.Naming;
import com.vidgrab.app.SavePlan;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

/** A playlist must never be written as media, and a "video" with no media must never be saved. */
public class GuardTest {
    static int pass = 0, fail = 0;
    static final String BASE = "http://127.0.0.1:8814";
    static File tmp;

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    static byte[] ts(int n) {
        byte[] b = new byte[2065];
        b[0] = 0x47;
        b[188] = 0x47;
        byte[] m = ("SEG" + n + "-").getBytes();
        for (int i = 0; i < m.length; i++) b[4 + i] = m[i];
        return b;
    }

    public static void main(String[] a) throws Exception {
        tmp = new File(System.getProperty("java.io.tmpdir"), "vidgrab-guard");
        tmp.mkdirs();
        Map<String, String> h = new HashMap<String, String>();

        ok("playlist body", FileGate.looksPlaylist("#EXTM3U\n#EXTINF:6,\na.ts\n".getBytes("UTF-8")), "m3u8");
        ok("playlist with BOM", FileGate.looksPlaylist(
                new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '#', 'E', 'X', 'T', 'M', '3', 'U'}), "bom");
        ok("lone EXTINF", FileGate.looksPlaylist("#EXTINF:6.0,\n".getBytes("UTF-8")), "extinf");
        ok("ts is not a playlist", !FileGate.looksPlaylist(ts(0)), "ts");
        ok("html is not a playlist", !FileGate.looksPlaylist(
                "<!DOCTYPE html><html>".getBytes("UTF-8")), "html");
        ok("empty is not a playlist", !FileGate.looksPlaylist(new byte[0]), "empty");

        ok("ts recognised", FileGate.mediaKind(ts(1)).equals("ts"), FileGate.mediaKind(ts(1)));
        byte[] fmp4 = new byte[600];
        fmp4[4] = 's'; fmp4[5] = 't'; fmp4[6] = 'y'; fmp4[7] = 'p';
        ok("fmp4 recognised", FileGate.mediaKind(fmp4).equals("mp4"), FileGate.mediaKind(fmp4));
        ok("html is not media", FileGate.mediaKind("<!DOCTYPE html>".getBytes("UTF-8")).length() == 0, "html");
        ok("playlist is not media", !FileGate.looksMedia("#EXTM3U\n".getBytes("UTF-8")), "m3u8");
        ok("text detected", FileGate.looksLikeText("hello world".getBytes("UTF-8")), "text");

        ok("manifest name stripped", Naming.cleanBase("195101032.m3u8").equals("195101032"),
                Naming.cleanBase("195101032.m3u8"));
        ok("query stripped", Naming.cleanBase("195101032.m3u8?token=abc&x=1").equals("195101032"),
                Naming.cleanBase("195101032.m3u8?token=abc&x=1"));
        ok("bare manifest name empties", Naming.cleanBase(".m3u8").length() == 0,
                Naming.cleanBase(".m3u8"));
        ok("normal name kept", Naming.cleanBase("مباراة اليوم").equals("مباراة اليوم"),
                Naming.cleanBase("مباراة اليوم"));
        ok("recording name from manifest", SavePlan.recordingName("195101032.m3u8", true).equals("195101032.mp4"),
                SavePlan.recordingName("195101032.m3u8", true));
        ok("recording name keeps title", SavePlan.recordingName("كاميرا التحرير", true).equals("كاميرا التحرير.mp4"),
                SavePlan.recordingName("كاميرا التحرير", true));

        M3u8 bad = HlsDownloader.load(BASE + "/guard/bad/index.m3u8", h);
        File badOut = new File(tmp, "bad.ts");
        if (badOut.exists()) badOut.delete();
        String badErr = null;
        try {
            new HlsDownloader(h).download(badOut, bad, new File(tmp, "bad.parts"), 2, null, new Control());
        } catch (Exception e) {
            badErr = e.getMessage();
        }
        ok("playlist segment fails loudly", badErr != null && badErr.contains("بلاي‌ليست"), String.valueOf(badErr));
        ok("no output file from playlist bytes", !badOut.exists(),
                badOut.exists() ? "size " + badOut.length() : "absent");

        M3u8 mixed = HlsDownloader.load(BASE + "/guard/mixed/index.m3u8", h);
        File mixOut = new File(tmp, "mixed.ts");
        if (mixOut.exists()) mixOut.delete();
        String mixErr = null;
        try {
            new HlsDownloader(h).download(mixOut, mixed, new File(tmp, "mixed.parts"), 1, null, new Control());
        } catch (Exception e) {
            mixErr = e.getMessage();
        }
        ok("one bad segment fails the job", mixErr != null, String.valueOf(mixErr));
        ok("no partial file left", !mixOut.exists(), mixOut.exists() ? "size " + mixOut.length() : "absent");

        M3u8 html = HlsDownloader.load(BASE + "/guard/html/index.m3u8", h);
        File htmlOut = new File(tmp, "html.ts");
        if (htmlOut.exists()) htmlOut.delete();
        String htmlErr = null;
        try {
            new HlsDownloader(h).download(htmlOut, html, new File(tmp, "html.parts"), 1, null, new Control());
        } catch (Exception e) {
            htmlErr = e.getMessage();
        }
        ok("html segment rejected", htmlErr != null && htmlErr.contains("مش فيديو"), String.valueOf(htmlErr));
        ok("no html file saved", !htmlOut.exists(), htmlOut.exists() ? "size " + htmlOut.length() : "absent");

        M3u8 good = HlsDownloader.load(BASE + "/guard/good/index.m3u8", h);
        File goodOut = new File(tmp, "good.ts");
        if (goodOut.exists()) goodOut.delete();
        new HlsDownloader(h).download(goodOut, good, new File(tmp, "good.parts"), 2, null, new Control());
        ok("real media still downloads", goodOut.exists() && goodOut.length() == 3L * 2065,
                "size " + goodOut.length());
        ok("saved file starts with a sync byte",
                (Files.readAllBytes(goodOut.toPath())[0] & 0xff) == 0x47, "first byte");

        File liveOut = new File(tmp, "live.ts");
        if (liveOut.exists()) liveOut.delete();
        final LiveRecorder rec = new LiveRecorder(h);
        rec.setNoSegmentTimeoutMs(4000);
        final Control c = new Control();
        String liveErr = null;
        try {
            rec.record(liveOut, BASE + "/guard/live.m3u8", 2, new LiveRecorder.Listener() {
                public void onTick(long ms, int segs, long bytes) { }
                public void onGap(int missed) { }
                public void onDiscontinuity() { }
                public void onNote(String n) { }
            }, c);
        } catch (Exception e) {
            liveErr = e.getMessage();
        }
        ok("live playlist-as-segment fails", liveErr != null, String.valueOf(liveErr));
        ok("live stub deleted", !liveOut.exists() || liveOut.length() == 0,
                liveOut.exists() ? "size " + liveOut.length() : "absent");

        File fake = new File(tmp, "fake.mp4");
        Files.write(fake.toPath(), "#EXTM3U\n#EXTINF:6,\nseg0.ts\n".getBytes("UTF-8"));
        String finErr = null;
        try { MediaGuard.checkFinished(fake); } catch (Exception e) { finErr = e.getMessage(); }
        ok("finished playlist file refused", finErr != null && finErr.contains("بلاي‌ليست"), String.valueOf(finErr));

        System.out.println("GUARD pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
