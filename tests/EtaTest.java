package com.vidgrab.app;

/** Off-device check of the download ETA maths; run from the com.vidgrab.app package. */
public class EtaTest {
    static int bad;

    static void eq(String name, String expect, String got) {
        System.out.println((expect.equals(got) ? "PASS " : "FAIL ") + name + " -> \"" + got + "\"");
        if (!expect.equals(got)) bad++;
    }

    public static void main(String[] a) {
        long MB = 1024L * 1024L;
        long GB = 1024L * MB;

        // no speed yet: never a number
        eq("speed 0", "جاري الحساب", Eta.line(0, 100 * MB, 0, 0, 0));
        eq("negative speed", "جاري الحساب", Eta.line(50 * MB, 100 * MB, 0, 0, -5));

        // plain file maths
        eq("150s left", "باقي 2:30", Eta.line(50 * MB, 200 * MB, 0, 0, MB));
        eq("10s left", "باقي أقل من دقيقة", Eta.line(90 * MB, 100 * MB, 0, 0, MB));
        eq("rounds up, never 0:00", "باقي أقل من دقيقة", Eta.line(99 * MB, 100 * MB, 0, 0, 50 * MB));
        eq("finished", "باقي لحظات", Eta.line(100 * MB, 100 * MB, 0, 0, MB));
        eq("half an hour", "باقي 30:00", Eta.line(0, 1800 * MB, 0, 0, MB));
        eq("over an hour", "باقي 1:06:40", Eta.line(0, 4000 * MB, 0, 0, MB));
        eq("exactly an hour", "باقي 1:00:00", Eta.line(0, 3600 * MB, 0, 0, MB));
        eq("over a day", "باقي 2 يوم و 3 ساعة",
                Eta.line(0, (2L * 86400 + 3 * 3600 + 10) * MB, 0, 0, MB));

        // HLS: no byte total, estimated from the average segment
        eq("hls estimate", "باقي 1:10", Eta.line(30 * MB, -1, 3, 10, MB));
        eq("hls with no speed", "جاري الحساب", Eta.line(30 * MB, -1, 3, 10, 0));
        eq("hls before a segment", "جاري الحساب", Eta.line(0, -1, 0, 10, MB));
        // a job whose size is unknown and which is not HLS
        eq("unknown size", "جاري الحساب", Eta.line(5 * MB, -1, 0, 0, MB));

        // the pure remainder helper
        System.out.println((Eta.remaining(50 * MB, 100 * MB, 0, 0) == 50 * MB ? "PASS " : "FAIL ")
                + "remaining(file)");
        System.out.println((Eta.remaining(30 * MB, -1, 3, 10) == 70 * MB ? "PASS " : "FAIL ")
                + "remaining(hls)");
        System.out.println((Eta.remaining(0, -1, 0, 0) == -1 ? "PASS " : "FAIL ") + "remaining(unknown)");

        System.out.println(bad == 0 ? "ALL PASS" : bad + " FAILED");
        if (bad != 0) System.exit(1);
    }
}
