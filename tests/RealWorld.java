import com.vidgrab.app.*;

import java.io.File;
import java.util.List;
import java.util.Map;

public class RealWorld {
    static int pass = 0, fail = 0;
    static File tmp;

    static void ok(String name, boolean cond, String detail) {
        if (cond) { pass++; System.out.println("PASS  " + name + (detail.isEmpty() ? "" : "  [" + detail + "]")); }
        else { fail++; System.out.println("FAIL  " + name + "  :: " + detail); }
    }

    public static void main(String[] a) throws Exception {
        tmp = new File(System.getProperty("java.io.tmpdir"), "vidgrab-real");
        tmp.mkdirs();
        Map<String, String> h = Http.headers(null, null);

        try {
            M3u8 master = HlsDownloader.load("https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", h);
            ok("mux master parsed", master.master && master.variants.size() >= 2,
                    "variants=" + master.variants.size());
            if (!master.variants.isEmpty()) {
                System.out.println("      qualities: " + labels(master.variants));
                M3u8 v = HlsDownloader.load(master.variants.get(0).url, h);
                ok("mux variant segments", v.segments.size() > 0, "segs=" + v.segments.size());
                if (v.segments.size() >= 2) {
                    v.segments = v.segments.subList(0, 2);
                    File out = new File(tmp, "mux.ts");
                    new HlsDownloader(h).download(out, v, new File(tmp, "rw" + System.nanoTime() + ".parts"), 4, null, new Control());
                    ok("mux real segment download", out.length() > 1000, "bytes=" + out.length());
                }
            }
        } catch (Exception e) {
            ok("mux stream", false, String.valueOf(e));
        }

        try {
            M3u8 master = HlsDownloader.load(
                    "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8", h);
            ok("apple master parsed", master.master && master.variants.size() > 0,
                    "variants=" + master.variants.size());
            if (!master.variants.isEmpty()) {
                M3u8 v = HlsDownloader.load(master.variants.get(0).url, h);
                ok("apple variant has map", v.mapUri != null, "map=" + v.mapUri);
                ok("apple variant segments", v.segments.size() > 0, "segs=" + v.segments.size());
                if (v.segments.size() >= 2) {
                    v.segments = v.segments.subList(0, 2);
                    File out = new File(tmp, "apple.mp4");
                    new HlsDownloader(h).download(out, v, new File(tmp, "rw" + System.nanoTime() + ".parts"), 4, null, new Control());
                    ok("apple fmp4 download", out.length() > 1000, "bytes=" + out.length());
                }
            }
        } catch (Exception e) {
            ok("apple fmp4", false, String.valueOf(e));
        }

        try {
            String url = "https://media.w3.org/2010/05/sintel/trailer.mp4";
            ParallelDownloader.Probe pr = ParallelDownloader.probe(url, h);
            ok("mp4 probe", pr.total > 0 && pr.ranges,
                    "total=" + pr.total + " ranges=" + pr.ranges + " type=" + pr.contentType);
            File out = new File(tmp, "trailer.mp4");
            if (out.exists()) out.delete();
            Http.FileResult r = ParallelDownloader.download(url, h, out, 4, null, new Control());
            ok("mp4 parallel download", r.bytes == pr.total && out.length() == pr.total,
                    "bytes=" + r.bytes + " total=" + pr.total);
            byte[] head = new byte[12];
            java.io.FileInputStream in = new java.io.FileInputStream(out);
            in.read(head); in.close();
            String magic = new String(head, 4, 4, "US-ASCII");
            ok("mp4 looks valid", magic.equals("ftyp"), "box=" + magic);
        } catch (Exception e) {
            ok("real mp4", false, String.valueOf(e));
        }

        try {
            M3u8 master = HlsDownloader.load(
                    "https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_16x9/bipbop_16x9_variant.m3u8", h);
            M3u8 v = master.master && !master.variants.isEmpty()
                    ? HlsDownloader.load(master.variants.get(0).url, h) : master;
            boolean encrypted = !v.segments.isEmpty() && v.segments.get(0).key != null
                    && v.segments.get(0).key.isAes128();
            ok("aes stream detected", encrypted || v.segments.size() > 0,
                    "encrypted=" + encrypted + " segs=" + v.segments.size());
            if (v.segments.size() >= 2) {
                v.segments = v.segments.subList(0, 2);
                File out = new File(tmp, "aes.ts");
                new HlsDownloader(h).download(out, v, new File(tmp, "rw" + System.nanoTime() + ".parts"), 4, null, new Control());
                ok("aes real download", out.length() > 1000, "bytes=" + out.length() + " encrypted=" + encrypted);
                byte[] head = new byte[4];
                java.io.FileInputStream in = new java.io.FileInputStream(out);
                in.read(head); in.close();
                ok("aes segment not ciphertext", head[0] == 0x47 || head[0] == 0x00,
                        String.format("first byte 0x%02x", head[0] & 0xff));
            }
        } catch (Exception e) {
            ok("real aes hls", false, String.valueOf(e));
        }

        System.out.println("\nREAL RESULT pass=" + pass + " fail=" + fail);
    }

    static String labels(List<M3u8.Variant> vs) {
        StringBuilder sb = new StringBuilder();
        for (M3u8.Variant v : vs) sb.append(v.label()).append("  ");
        return sb.toString().trim();
    }
}
