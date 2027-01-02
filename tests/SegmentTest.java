import com.vidgrab.app.M3u8;
import com.vidgrab.app.Sniffer;

public class SegmentTest {

    static int pass = 0, fail = 0;

    static void ok(String name, boolean cond) {
        if (cond) { pass++; } else { fail++; System.out.println("FAIL " + name); }
    }

    public static void main(String[] a) {
        // Numbered parts are chunks, never a row of their own.
        ok("part3.mp4", Sniffer.looksLikeSegment(
                "https://cdn.example.com/v/221229290_492_564_part3.mp4"));
        ok("part12.ts", Sniffer.looksLikeSegment("https://cdn.example.com/v/part12.ts"));
        ok("seg7.m4s", Sniffer.looksLikeSegment("https://cdn.example.com/v/seg7.m4s"));
        ok("segment_3.mp4", Sniffer.looksLikeSegment("https://cdn.example.com/v/segment_3.mp4"));
        ok("chunk-9.mp4", Sniffer.looksLikeSegment("https://cdn.example.com/v/chunk-9.mp4"));
        ok("_part1_ok query", Sniffer.looksLikeSegment("https://cdn.example.com/x_part1.mp4?t=9"));
        ok("existing seg path", Sniffer.looksLikeSegment("https://cdn.example.com/seg/a.ts"));

        // Real files stay visible.
        ok("plain mp4", !Sniffer.looksLikeSegment("https://cdn.example.com/v/movie.mp4"));
        ok("part word only", !Sniffer.looksLikeSegment("https://cdn.example.com/v/departure.mp4"));
        ok("partial word", !Sniffer.looksLikeSegment("https://cdn.example.com/v/partial.mp4"));
        ok("numbered name", !Sniffer.looksLikeSegment("https://cdn.example.com/v/221229290.mp4"));
        ok("playlist", !Sniffer.looksLikeSegment("https://cdn.example.com/v/index.m3u8"));

        // Segments never reach the list at all.
        Sniffer s = Sniffer.shared();
        s.clear();
        s.add("https://cdn.example.com/v/index.m3u8", "https://page.example/watch");
        s.add("https://cdn.example.com/v/221229290_492_564_part3.mp4", "https://page.example/watch");
        s.add("https://cdn.example.com/v/221229290_492_564_part4.mp4", "https://page.example/watch");
        s.add("https://cdn.example.com/v/movie.mp4", "https://page.example/watch");
        ok("list hides parts", s.size() == 2);
        ok("list keeps playlist", s.playlistFor(
                "https://cdn.example.com/v/221229290_492_564_part3.mp4") != null);
        ok("playlist url", "https://cdn.example.com/v/index.m3u8".equals(
                s.playlistFor("https://cdn.example.com/v/part9.mp4").url));
        ok("no playlist other dir", s.playlistFor("https://cdn.example.com/other/part9.mp4") == null);
        ok("no playlist other host", s.playlistFor("https://elsewhere.example/v/part9.mp4") == null);
        ok("kind of part", M3u8.kindOf("https://cdn.example.com/v/x_part3.mp4") != M3u8.KIND_HLS);

        System.out.println("SEG pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
