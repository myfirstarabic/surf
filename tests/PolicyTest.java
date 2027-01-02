import com.vidgrab.app.MediaPolicy;

public class PolicyTest {
    static int pass = 0, fail = 0;

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    public static void main(String[] a) {
        ok("init only rejected", MediaPolicy.check(0, 30000, 1280, 720, 3200, 30000) != null,
                String.valueOf(MediaPolicy.check(0, 30000, 1280, 720, 3200, 30000)));
        ok("init only names frames", MediaPolicy.check(0, 30000, 1280, 720, 3200, 30000).contains("فريم"),
                MediaPolicy.check(0, 30000, 1280, 720, 3200, 30000));
        ok("tiny file rejected", MediaPolicy.check(300, 30000, 1280, 720, 3200, 30000) != null, "tiny");
        ok("zero duration rejected", MediaPolicy.check(300, 0, 1280, 720, 900000, 30000) != null, "dur");
        ok("zero size rejected", MediaPolicy.check(300, 30000, 0, 720, 900000, 30000) != null, "w");
        ok("unreadable rejected", MediaPolicy.check(-1, 30000, 1280, 720, 900000, 30000) != null, "unreadable");
        ok("real file accepted", MediaPolicy.check(450, 30000, 1280, 720, 900000, 30000) == null,
                String.valueOf(MediaPolicy.check(450, 30000, 1280, 720, 900000, 30000)));
        ok("short clip of small size accepted", MediaPolicy.check(20, 900, 720, 1280, 40000, 900) == null,
                String.valueOf(MediaPolicy.check(20, 900, 720, 1280, 40000, 900)));
        ok("empty file rejected", MediaPolicy.check(0, 0, 0, 0, 0, 0) != null, "empty");

        System.out.println("POLICY pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
