import com.vidgrab.app.Sniffer;

public class SniffTest {
    static int pass = 0, fail = 0;

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    public static void main(String[] a) {
        ok("ts is a segment", Sniffer.looksLikeSegment("https://cdn.x/a/seg-1-v1-a1.ts"), "ts");
        ok("m4s is a segment", Sniffer.looksLikeSegment("https://cdn.x/v/chunk_5.m4s"), "m4s");
        ok("init is a segment", Sniffer.looksLikeSegment("https://cdn.x/v/init.mp4"), "init");
        ok("segment path is a segment", Sniffer.looksLikeSegment("https://cdn.x/segment/12.mp4"), "segment dir");
        ok("plain mp4 is not a segment", !Sniffer.looksLikeSegment("https://cdn.x/movie.mp4"), "mp4");
        ok("playlist is not a segment", !Sniffer.looksLikeSegment("https://cdn.x/live/index.m3u8?t=1"), "m3u8");

        ok("ts not interesting", !Sniffer.interesting("https://cdn.x/a/seg-9.ts"), "ts");
        ok("m4s not interesting", !Sniffer.interesting("https://cdn.x/a/seg-9.m4s"), "m4s");
        ok("m3u8 interesting", Sniffer.interesting("https://cdn.x/live/index.m3u8"), "m3u8");
        ok("mp4 interesting", Sniffer.interesting("https://cdn.x/movie.mp4"), "mp4");
        ok("mpd interesting", Sniffer.interesting("https://cdn.x/manifest.mpd"), "mpd");
        ok("blob not interesting", !Sniffer.interesting("blob:https://cdn.x/1"), "blob");

        Sniffer s = new Sniffer();
        s.add("https://cdn.x/live/index.m3u8?token=AAA", "https://page/1", "tab1", "", "", "tab1");
        s.add("https://cdn.x/live/index.m3u8?token=BBB", "https://page/1", "tab1", "", "", "tab1");
        ok("signed variants collapse", s.size() == 1, "size " + s.size());
        ok("newest token kept", s.list().get(0).url.endsWith("token=BBB"), s.list().get(0).url);

        s.add("https://cdn.x/other.mp4", "https://page/1", "tab1", "", "", "tab1");
        s.add("https://cdn2.x/other.mp4", "https://page/2", "tab2", "", "", "tab2");
        ok("different hosts kept", s.size() == 3, "size " + s.size());
        ok("forTab filters", s.forTab("tab2").size() == 1, "size " + s.forTab("tab2").size());
        ok("forTab empty for unknown", s.forTab("nope").isEmpty(), "not empty");

        // 40 segments in one live session must not become 40 rows
        Sniffer live = new Sniffer();
        for (int i = 0; i < 40; i++) {
            live.add("https://cdn.x/a/seg-" + i + "-v1-a1.ts", "https://p", "t", "", "", "t");
        }
        live.add("https://cdn.x/a/index.m3u8", "https://p", "t", "", "", "t");
        ok("segment flood collapses to one row", live.size() == 1, "size " + live.size());
        ok("the row is the playlist", live.list().get(0).url.endsWith("index.m3u8"), live.list().get(0).url);

        System.out.println("SNIFF pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
