import com.vidgrab.app.UserAgent;
import java.util.Locale;

public class UaTest {
    static int pass = 0, fail = 0;
    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }
    public static void main(String[] a) {
        String m = UserAgent.mobile("14", "SM-A536B", UserAgent.CHROME_VERSION);
        System.out.println("mobile UA: " + m);
        ok("no wv token", !UserAgent.hasWebViewMarkers(m), m);
        ok("has Chrome", m.contains("Chrome/131"), m);
        ok("has Mobile", m.contains("Mobile Safari"), m);
        ok("has device model", m.contains("SM-A536B"), m);

        String d = UserAgent.desktop(null, UserAgent.CHROME_VERSION);
        System.out.println("desktop UA: " + d);
        ok("desktop has no Mobile", !d.contains("Mobile"), d);
        ok("desktop has Windows NT", d.contains("Windows NT 10.0"), d);
        ok("desktop no wv", !UserAgent.hasWebViewMarkers(d), d);

        String ar = UserAgent.acceptLanguage(new Locale("ar", "EG"));
        System.out.println("accept-language ar-EG: " + ar);
        ok("accept-language ar-EG", ar.startsWith("ar-EG") && ar.contains("en-US"), ar);
        String en = UserAgent.acceptLanguage(Locale.US);
        ok("accept-language en-US", en.startsWith("en-US"), en);
        ok("accept-language null safe", UserAgent.acceptLanguage(null).contains("en"), "null");

        ok("detects webview ua", UserAgent.hasWebViewMarkers(
                "Mozilla/5.0 (Linux; Android 13; Pixel 6 Build/TQ3A; wv) AppleWebKit/537.36 Version/4.0 Chrome/120 Mobile Safari/537.36"), "not detected");
        ok("empty model safe", UserAgent.mobile("14", "", "").contains("Pixel 6"), "fallback");
        System.out.println("\nUA pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
