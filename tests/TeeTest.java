import com.vidgrab.app.Http;
import com.vidgrab.app.TeeRecorder;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

/** Tee recording: the player's own bytes, written once, in playlist order. */
public class TeeTest {
    static int pass = 0, fail = 0;
    static final String BASE = "http://127.0.0.1:8814";
    static File tmp;

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    static byte[] get(String path) throws Exception {
        Http.Resp r = Http.get(BASE + path, new HashMap<String, String>());
        return r.bytes;
    }

    public static void main(String[] a) throws Exception {
        tmp = new File(System.getProperty("java.io.tmpdir"), "vidgrab-tee");
        tmp.mkdirs();
        Map<String, String> h = new HashMap<String, String>();

        String man = BASE + "/guard/good/index.m3u8";
        byte[] manifest = get("/guard/good/index.m3u8");
        ok("manifest recognised", TeeRecorder.isManifest(manifest), "manifest");
        ok("media not a manifest", !TeeRecorder.isManifest(get("/guard/good/good0.ts")), "segment");

        File out = new File(tmp, "tee.ts");
        if (out.exists()) out.delete();
        TeeRecorder t = new TeeRecorder();
        t.start(out);
        t.onManifest(man, manifest);

        byte[] s0 = get("/guard/good/good0.ts");
        byte[] s1 = get("/guard/good/good1.ts");
        byte[] s2 = get("/guard/good/good2.ts");

        // the player asks out of order
        t.onBody(BASE + "/guard/good/good1.ts", s1);
        t.onBody(BASE + "/guard/good/good0.ts", s0);
        t.onBody(BASE + "/guard/good/good2.ts", s2);
        ok("all three pieces written", t.pieces() == 3, "pieces " + t.pieces());
        ok("file size is the three segments", out.length() == 3L * 2065, "size " + out.length());

        byte[] data = Files.readAllBytes(out.toPath());
        ok("order follows the playlist", markerAt(data, 0).equals("SEG0")
                && markerAt(data, 2065).equals("SEG1") && markerAt(data, 4130).equals("SEG2"),
                markerAt(data, 0) + "/" + markerAt(data, 2065) + "/" + markerAt(data, 4130));

        // the player asks again for a segment it already got
        long before = out.length();
        t.onBody(BASE + "/guard/good/good1.ts", s1);
        ok("duplicate not written twice", out.length() == before, "size " + out.length());

        // a playlist arriving where a segment belongs is treated as a manifest, never as media
        byte[] bad = get("/guard/bad/index.m3u8");
        long before2 = out.length();
        t.onBody(BASE + "/guard/bad0.ts", bad);
        ok("playlist body never written", out.length() == before2, "size " + out.length());

        t.finishOrDrop();
        ok("finished file kept", out.exists() && out.length() == 3L * 2065, "size " + out.length());

        // nothing captured -> no stub file
        File empty = new File(tmp, "empty.mp4");
        if (empty.exists()) empty.delete();
        TeeRecorder t2 = new TeeRecorder();
        t2.start(empty);
        String err = null;
        try {
            t2.finishOrDrop();
        } catch (Exception e) {
            err = e.getMessage();
        }
        ok("empty tee recording refused", err != null && !empty.exists(), String.valueOf(err));

        // unknown media URL (never seen in a playlist) still gets captured
        File out3 = new File(tmp, "tee3.ts");
        if (out3.exists()) out3.delete();
        TeeRecorder t3 = new TeeRecorder();
        t3.start(out3);
        t3.onBody(BASE + "/guard/good/good0.ts", s0);
        ok("unknown media url captured", out3.length() == 2065, "size " + out3.length());

        Map<String, String> verb = new HashMap<String, String>();
        verb.put("User-Agent", "player-ua/1.0");
        verb.put("X-Player-Token", "abc123");
        verb.put("Cookie", "s=1");
        com.vidgrab.app.Http.Resp echo = com.vidgrab.app.Http.getVerbatim(BASE + "/echo", verb);
        String got = new String(echo.bytes, "UTF-8").toLowerCase();
        ok("verbatim keeps the player's headers", got.contains("x-player-token") && got.contains("abc123"), got);
        ok("verbatim keeps the player's UA", got.contains("player-ua/1.0"), got);
        ok("verbatim adds no encoding header", !got.contains("accept-encoding"), got);

        // the interceptor must never touch anything that is not media
        ok("m3u8 is media", com.vidgrab.app.FileGate.isMediaUrl("https://h/a/index.m3u8?tok=1"), "m3u8");
        ok("mpd is media", com.vidgrab.app.FileGate.isMediaUrl("https://h/a/live.mpd"), "mpd");
        ok("ts segment is media", com.vidgrab.app.FileGate.isMediaUrl("https://h/a/seg-12.ts?x=1"), "ts");
        ok("m4s is media", com.vidgrab.app.FileGate.isMediaUrl("https://h/a/f1.m4s"), "m4s");
        ok("json api is not media", !com.vidgrab.app.FileGate.isMediaUrl("https://h/api/rooms.json"), "json");
        ok("xhr path is not media", !com.vidgrab.app.FileGate.isMediaUrl("https://h/api/models?limit=20"), "api");
        ok("image is not media", !com.vidgrab.app.FileGate.isMediaUrl("https://h/i/a.jpg"), "jpg");
        ok("script is not media", !com.vidgrab.app.FileGate.isMediaUrl("https://h/a.js"), "js");
        ok("page is not media", !com.vidgrab.app.FileGate.isMediaUrl("https://h/room/stripchat"), "page");

        System.out.println("TEE pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }

    static String markerAt(byte[] d, int at) {
        try {
            return new String(d, at + 4, 4, "UTF-8");
        } catch (Exception e) {
            return "?";
        }
    }
}
