import com.vidgrab.app.*;
import java.io.File;
import java.util.Map;

public class Real2 {
    static int pass = 0, fail = 0;
    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n + "  [" + d + "]"); }
        else { fail++; System.out.println("FAIL  " + n + "  :: " + d); }
    }
    public static void main(String[] a) throws Exception {
        File tmp = new File(System.getProperty("java.io.tmpdir"), "vidgrab-real2");
        tmp.mkdirs();
        Map<String, String> h = Http.headers(null, null);

        String[] mp4s = {
            "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/1080/Big_Buck_Bunny_1080_10s_5MB.mp4",
            "https://download.blender.org/peach/bigbuckbunny_movies/BigBuckBunny_320x180.mp4",
            "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"
        };
        for (String url : mp4s) {
            try {
                ParallelDownloader.Probe pr = ParallelDownloader.probe(url, h);
                if (pr.total <= 0) { ok("probe " + shortU(url), false, "total=" + pr.total + " code/type=" + pr.contentType); continue; }
                ok("probe " + shortU(url), true, "total=" + pr.total + " ranges=" + pr.ranges);
                File out = new File(tmp, "v_" + Math.abs(url.hashCode()) + ".mp4");
                if (out.exists()) out.delete();
                final Control c = new Control();
                if (pr.total > 20L * 1024 * 1024) {
                    // big file: verify parallel works, then cancel
                    final String u = url;
                    Thread t = new Thread(new Runnable() {
                        public void run() {
                            try { ParallelDownloader.download(u, h, out, 4, null, c); } catch (Exception ignored) { }
                        }
                    });
                    t.start();
                    Thread.sleep(2500);
                    c.cancel();
                    t.join(8000);
                    ok("partial download " + shortU(url), out.length() > 200000, "bytes=" + out.length());
                    out.delete();
                    new File(out.getPath() + ".parts").delete();
                } else {
                    Http.FileResult r = ParallelDownloader.download(url, h, out, 4, null, c);
                    byte[] head = new byte[12];
                    java.io.FileInputStream in = new java.io.FileInputStream(out);
                    in.read(head); in.close();
                    String magic = new String(head, 4, 4, "US-ASCII");
                    ok("full download " + shortU(url), r.bytes == pr.total && magic.equals("ftyp"),
                        "bytes=" + r.bytes + " total=" + pr.total + " box=" + magic);
                }
            } catch (Exception e) {
                ok("mp4 " + shortU(url), false, String.valueOf(e));
            }
        }

        // real AES-128 encrypted stream (Apple bipbop 4x3)
        try {
            M3u8 m = HlsDownloader.load(
                "https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_4x3/bipbop_4x3_variant.m3u8", h);
            M3u8 v = m.master && !m.variants.isEmpty() ? HlsDownloader.load(m.variants.get(0).url, h) : m;
            boolean enc = !v.segments.isEmpty() && v.segments.get(0).key != null && v.segments.get(0).key.isAes128();
            ok("bipbop4x3 encrypted", enc, "enc=" + enc + " segs=" + v.segments.size()
                + (v.segments.isEmpty() ? "" : " key=" + v.segments.get(0).key));
            if (enc && v.segments.size() >= 3) {
                v.segments = v.segments.subList(0, 3);
                File out = new File(tmp, "aes.ts");
                new HlsDownloader(h).download(out, v, 0, null, new Control());
                byte[] head = new byte[1];
                java.io.FileInputStream in = new java.io.FileInputStream(out);
                in.read(head); in.close();
                ok("real aes decrypt", (head[0] & 0xff) == 0x47, String.format("first=0x%02x size=%d", head[0] & 0xff, out.length()));
            }
        } catch (Exception e) {
            ok("bipbop4x3", false, String.valueOf(e));
        }
        System.out.println("\nREAL2 pass=" + pass + " fail=" + fail);
    }
    static String shortU(String u) {
        int i = u.lastIndexOf('/');
        return i >= 0 ? u.substring(i + 1) : u;
    }
}
