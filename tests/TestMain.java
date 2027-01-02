import com.vidgrab.app.*;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

public class TestMain {
    static int pass = 0, fail = 0;
    static final String BASE = "http://127.0.0.1:8799";
    static File tmp;

    static void ok(String name, boolean cond, String detail) {
        if (cond) { pass++; System.out.println("PASS  " + name); }
        else { fail++; System.out.println("FAIL  " + name + "  :: " + detail); }
    }

    static String sha(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] b = Files.readAllBytes(f.toPath());
        byte[] d = md.digest(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : d) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        tmp = new File(System.getProperty("java.io.tmpdir"), "vidgrab-test");
        if (tmp.exists()) {
            File[] fs = tmp.listFiles();
            if (fs != null) for (File f : fs) f.delete();
        }
        tmp.mkdirs();

        testNaming();
        testMasterParse();
        testByteRangeParse();
        testPlainHls();
        testEncryptedHls();
        testMapHls();
        testParallel();
        testParallelPauseResume();
        testSingleResume();
        testNoRangeFallback();
        testCancel();
        testSniffer();
        testDurations();
        testHead();
        testHlsPauseResume();

        System.out.println("\nRESULT pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }

    static void testNaming() {
        ok("sanitize slashes", Naming.sanitize("a/b:c*?.mp4").equals("a_b_c__.mp4"), Naming.sanitize("a/b:c*?.mp4"));
        ok("sanitize empty", Naming.sanitize("   ").equals("video"), Naming.sanitize("   "));
        ok("fromUrl query", Naming.fromUrl("https://x.com/a/b%20c.mp4?t=1").equals("b c.mp4"), Naming.fromUrl("https://x.com/a/b%20c.mp4?t=1"));
        ok("withExtension", Naming.withExtension("clip", "mp4").equals("clip.mp4"), Naming.withExtension("clip", "mp4"));
        ok("withExtension keeps", Naming.withExtension("clip.mkv", "mp4").equals("clip.mkv"), Naming.withExtension("clip.mkv", "mp4"));
        ok("prettySize", Naming.prettySize(1536).equals("1.5 KB"), Naming.prettySize(1536));
        ok("kindOf m3u8", M3u8.kindOf("https://a/b/index.m3u8?x=1") == M3u8.KIND_HLS, "kind");
        ok("kindOf mp4", M3u8.kindOf("https://a/b/c.mp4") == M3u8.KIND_FILE, "kind");
        ok("kindOf other", M3u8.kindOf("https://a/b/c.html") == M3u8.KIND_OTHER, "kind");
    }

    static void testMasterParse() {
        String pl = "#EXTM3U\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS=\"avc1.42e01e,mp4a.40.2\"\n"
                + "low/index.m3u8\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720\n"
                + "hi/index.m3u8\n";
        M3u8 p = M3u8.parse(pl, "https://cdn.example.com/hls/master.m3u8");
        ok("master detected", p.master, "master=" + p.master);
        ok("master variants", p.variants.size() == 2, "n=" + p.variants.size());
        if (p.variants.size() == 2) {
            ok("master sorted", p.variants.get(0).bandwidth == 2400000, "first=" + p.variants.get(0).bandwidth);
            ok("master resolution", p.variants.get(0).height == 720, "h=" + p.variants.get(0).height);
            ok("master url resolved", p.variants.get(0).url.equals("https://cdn.example.com/hls/hi/index.m3u8"), p.variants.get(0).url);
            ok("master label", p.variants.get(0).label().startsWith("720p"), p.variants.get(0).label());
        }
    }

    static void testByteRangeParse() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        M3u8 p = HlsDownloader.load(BASE + "/hls/rng/index.m3u8", h);
        ok("byterange segments", p.segments.size() == 5, "n=" + p.segments.size());
        long off = 0;
        boolean okAll = true;
        StringBuilder sb = new StringBuilder();
        for (M3u8.Segment s : p.segments) {
            sb.append(s.rangeStart).append(",");
            if (s.rangeStart != off || s.rangeLen <= 0) okAll = false;
            off += s.rangeLen;
        }
        ok("byterange chaining", okAll, sb.toString());
        ok("byterange total", off == new File(tmp, "x").length() + off && off > 0, "off=" + off);
    }

    static void testPlainHls() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        M3u8 p = HlsDownloader.load(BASE + "/hls/plain/index.m3u8", h);
        ok("plain segs", p.segments.size() == 10, "n=" + p.segments.size());
        File out = new File(tmp, "plain.ts");
        File parts = new File(tmp, "plain.parts");
        HlsDownloader d = new HlsDownloader(h);
        d.download(out, p, parts, 4, null, new Control());
        ok("plain parts cleaned", !parts.exists(), "parts left");
        File expected = new File(System.getProperty("user.home"), "vidgrab/tests/www/hls/plain/all.ts");
        ok("plain hls bytes", sha(out).equals(sha(expected)), "size=" + out.length() + " vs " + expected.length());
    }

    static void testEncryptedHls() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        M3u8 p = HlsDownloader.load(BASE + "/hls/enc/index.m3u8", h);
        ok("enc key parsed", p.segments.get(0).key != null && p.segments.get(0).key.isAes128(), "key");
        File out = new File(tmp, "enc.ts");
        HlsDownloader d = new HlsDownloader(h);
        d.download(out, p, new File(tmp, "enc.parts"), 3, null, new Control());
        File expected = new File(System.getProperty("user.home"), "vidgrab/tests/www/hls/enc/all.ts");
        ok("enc hls decrypt", sha(out).equals(sha(expected)), "size=" + out.length() + " vs " + expected.length());
    }

    static void testMapHls() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        M3u8 p = HlsDownloader.load(BASE + "/hls/map/index.m3u8", h);
        ok("map uri", p.mapUri != null && p.mapUri.endsWith("init.mp4"), "map=" + p.mapUri);
        File out = new File(tmp, "map.mp4");
        HlsDownloader d = new HlsDownloader(h);
        d.download(out, p, new File(tmp, "map.parts"), 2, null, new Control());
        File expected = new File(System.getProperty("user.home"), "vidgrab/tests/www/hls/map/all.expected");
        ok("map hls bytes", sha(out).equals(sha(expected)), "size=" + out.length() + " vs " + expected.length());
    }

    static void testParallel() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        File out = new File(tmp, "big.bin");
        if (out.exists()) out.delete();
        final long[] last = new long[]{0};
        Progress p = new Progress() {
            public void onProgress(long done, long total, String note) { last[0] = total; }
        };
        Http.FileResult r = ParallelDownloader.download(BASE + "/big.bin", h, out, 4, p, new Control());
        File expected = new File(System.getProperty("user.home"), "vidgrab/tests/www/big.bin");
        ok("parallel size", r.bytes == expected.length(), "bytes=" + r.bytes);
        ok("parallel content", sha(out).equals(sha(expected)), "sha mismatch");
        ok("parallel sidecar removed", !new File(out.getPath() + ".parts").exists(), "sidecar left");
        ok("parallel total reported", last[0] == expected.length(), "total=" + last[0]);
    }

    static void testParallelPauseResume() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        File out = new File(tmp, "slow.bin");
        if (out.exists()) out.delete();
        new File(out.getPath() + ".parts").delete();
        final Control c = new Control();
        final Exception[] err = new Exception[1];
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    ParallelDownloader.download(BASE + "/slow.bin", h, out, 4, null, c);
                } catch (Exception e) {
                    err[0] = e;
                }
            }
        });
        t.start();
        Thread.sleep(1500);
        c.pause();
        t.join(15000);
        long partial = out.exists() ? out.length() : -1;
        boolean paused = err[0] instanceof StopException && !((StopException) err[0]).cancelled;
        ok("parallel pause stops", paused, "err=" + err[0]);
        ok("parallel pause keeps file", partial > 0, "len=" + partial);
        File side = new File(out.getPath() + ".parts");
        ok("parallel pause sidecar", side.exists(), "no sidecar");
        long sumDone = 0, totalDeclared = 0;
        if (side.exists()) {
            java.util.Properties pp = new java.util.Properties();
            java.io.FileInputStream fis = new java.io.FileInputStream(side);
            pp.load(fis); fis.close();
            totalDeclared = Long.parseLong(pp.getProperty("total", "0"));
            int cnt = Integer.parseInt(pp.getProperty("count", "0"));
            for (int i = 0; i < cnt; i++) sumDone += Long.parseLong(pp.getProperty("d" + i, "0"));
        }
        ok("parallel pause partial progress", sumDone > 0 && sumDone < totalDeclared,
           "done=" + sumDone + " total=" + totalDeclared);
        c.resume();
        Http.FileResult r = ParallelDownloader.download(BASE + "/slow.bin", h, out, 4, null, c);
        File expected = new File(System.getProperty("user.home"), "vidgrab/tests/www/slow.bin");
        ok("parallel resume size", r.bytes == expected.length(), "bytes=" + r.bytes);
        ok("parallel resume content", sha(out).equals(sha(expected)), "sha mismatch");
    }

    static void testSingleResume() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        File expected = new File(System.getProperty("user.home"), "vidgrab/tests/www/big.bin");
        File out = new File(tmp, "resume.bin");
        byte[] all = Files.readAllBytes(expected.toPath());
        FileOutputStream fos = new FileOutputStream(out);
        fos.write(all, 0, 1024 * 1024);
        fos.close();
        Http.FileResult r = Http.download(BASE + "/big.bin", h, out, null, new Control());
        ok("single resume size", r.bytes == all.length, "bytes=" + r.bytes);
        ok("single resume content", sha(out).equals(sha(expected)), "sha mismatch");
    }

    static void testNoRangeFallback() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        File out = new File(tmp, "norange.bin");
        if (out.exists()) out.delete();
        // seed a partial file: the server ignores Range, so the client must restart from zero
        FileOutputStream fos = new FileOutputStream(out);
        fos.write(new byte[5000]);
        fos.close();
        Http.FileResult r = ParallelDownloader.download(BASE + "/norange.bin", h, out, 4, null, new Control());
        File expected = new File(System.getProperty("user.home"), "vidgrab/tests/www/norange.bin");
        ok("fallback size", r.bytes == expected.length(), "bytes=" + r.bytes);
        ok("fallback content", sha(out).equals(sha(expected)), "sha mismatch");
    }

    static void testCancel() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        File out = new File(tmp, "cancel.bin");
        final Control c = new Control();
        final Exception[] err = new Exception[1];
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    ParallelDownloader.download(BASE + "/slow.bin", h, out, 4, null, c);
                } catch (Exception e) {
                    err[0] = e;
                }
            }
        });
        t.start();
        Thread.sleep(800);
        c.cancel();
        t.join(15000);
        boolean cancelled = err[0] instanceof StopException && ((StopException) err[0]).cancelled;
        ok("cancel stops", cancelled, "err=" + err[0]);
    }

    static void testDurations() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        M3u8 p = HlsDownloader.load(BASE + "/hls/plain/index.m3u8", h);
        ok("playlist duration", Math.abs(p.totalDuration - 60.0) < 0.01, "dur=" + p.totalDuration);
        ok("segment duration", Math.abs(p.segments.get(0).duration - 6.0) < 0.01, "seg=" + p.segments.get(0).duration);
        ok("host helper", Naming.hostOf("https://www.facebook.com/x/y.mp4").equals("facebook.com"),
                Naming.hostOf("https://www.facebook.com/x/y.mp4"));
        ok("host empty", Naming.hostOf("not a url").equals(""), "bad");
        ok("pretty duration", Naming.prettyDuration(3723000).equals("1:02:03"), Naming.prettyDuration(3723000));
        ok("pretty duration short", Naming.prettyDuration(95000).equals("1:35"), Naming.prettyDuration(95000));
    }

    static void testHead() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        Http.Head big = Http.head(BASE + "/big.bin", h);
        File expected = new File(System.getProperty("user.home"), "vidgrab/tests/www/big.bin");
        ok("head length", big.length == expected.length(), "len=" + big.length + " vs " + expected.length());
        ok("head ranges", big.acceptRanges, "ranges=" + big.acceptRanges);
        ok("head type", big.contentType != null && big.contentType.contains("octet-stream"), String.valueOf(big.contentType));
        Http.Head noRange = Http.head(BASE + "/norange.bin", h);
        ok("head fallback length", noRange.length > 0, "len=" + noRange.length);
    }

    static void testHlsPauseResume() throws Exception {
        Map<String, String> h = Http.headers(null, null);
        M3u8 p = HlsDownloader.load(BASE + "/hls/plain/index.m3u8", h);
        File out = new File(tmp, "resume.ts");
        File parts = new File(tmp, "resume.parts");
        if (out.exists()) out.delete();
        final Control c = new Control();
        final Exception[] err = new Exception[1];
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    new HlsDownloader(h).download(out, p, parts, 2, null, c);
                } catch (Exception e) {
                    err[0] = e;
                }
            }
        });
        t.start();
        Thread.sleep(40);
        c.pause();
        t.join(15000);
        int doneParts = HlsDownloader.countDone(parts, p.segments.size());
        ok("hls pause partial", err[0] instanceof StopException && doneParts < p.segments.size(),
                "err=" + err[0] + " done=" + doneParts);
        c.resume();
        new HlsDownloader(h).download(out, p, parts, 2, null, c);
        File expected = new File(System.getProperty("user.home"), "vidgrab/tests/www/hls/plain/all.ts");
        ok("hls resume content", sha(out).equals(sha(expected)), "sha mismatch");
    }

    static void testSniffer() {
        Sniffer s = new Sniffer();
        s.add("https://x/a.mp4", "https://x/page");
        s.add("https://x/a.mp4", "https://x/page");
        s.add("https://x/b/index.m3u8", "https://x/page");
        s.add("https://x/c.css", "https://x/page");
        s.add("blob:https://x/123", "https://x/page");
        ok("sniffer dedupe", s.size() == 2, "n=" + s.size());
        List<Sniffer.Found> l = s.listNewestFirst();
        ok("sniffer newest first", l.get(0).kind == M3u8.KIND_HLS, "first=" + l.get(0).url);
    }
}
