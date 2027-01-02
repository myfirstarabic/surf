import com.vidgrab.app.RectSpec;

public class RectTest {
    static int pass = 0, fail = 0;

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    public static void main(String[] a) {
        RectSpec r = RectSpec.normalize(100, 200, 721, 1281, 1080, 2400);
        ok("odd sides become even", r.width % 2 == 0 && r.height % 2 == 0, r.describe());
        ok("usable after normalize", r.usable(), r.describe());
        ok("stays on screen", r.inside(1080, 2400), r.save());
        ok("shows its size", r.describe().equals("720×1280"), r.describe());

        RectSpec edge = RectSpec.normalize(1000, 2300, 800, 800, 1080, 2400);
        ok("clamped inside the screen", edge.inside(1080, 2400), edge.save());

        RectSpec neg = RectSpec.normalize(-50, -50, 400, 400, 1080, 2400);
        ok("negative origin clamped", neg.left >= 0 && neg.top >= 0, neg.save());

        RectSpec tiny = RectSpec.normalize(10, 10, 20, 20, 1080, 2400);
        ok("too small is not usable", !tiny.usable(), tiny.describe());

        ok("full screen detected", RectSpec.normalize(0, 0, 1080, 2400, 1080, 2400).fullScreen(1080, 2400), "full");
        ok("real crop is not full screen", !r.fullScreen(1080, 2400), "crop");

        RectSpec back = RectSpec.parse(r.save(), 1080, 2400);
        ok("saved rect round-trips", back != null && back.save().equals(r.save()), String.valueOf(back));
        ok("bad saved rect rejected", RectSpec.parse("x,y", 1080, 2400) == null, "bad");
        ok("offscreen saved rect rejected", RectSpec.parse("2000,0,400,400", 1080, 2400) == null, "offscreen");
        ok("empty saved rect rejected", RectSpec.parse("", 1080, 2400) == null, "empty");

        RectSpec css = RectSpec.fromCss(0, 20, 360, 640, 3, 1080, 2400);
        ok("css rect scaled by dpr", css.width == 1080 && css.height == 1920, css.describe());
        RectSpec cssClip = RectSpec.fromCss(10, 20, 360, 640, 3, 1080, 2400);
        ok("css rect clamped to screen", cssClip.width == 1050, cssClip.describe());
        RectSpec css1 = RectSpec.fromCss(0, 0, 400, 300, 0, 1080, 2400);
        ok("zero dpr treated as 1", css1.width == 400 && css1.height == 300, css1.describe());

        System.out.println("RECT pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
