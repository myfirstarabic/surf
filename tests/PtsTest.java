import com.vidgrab.app.PtsNormalizer;

/**
 * The recording rules that the reference implementation brought in, proven without a device:
 * base timestamp normalisation, monotonic timestamps per track, audio-before-video dropping, and the
 * bounded pending queue with drop counting.
 */
public class PtsTest {

    static int pass = 0, fail = 0;

    static void ok(String name, boolean cond, String detail) {
        if (cond) { pass++; } else { fail++; System.out.println("FAIL " + name + (detail == null ? "" : " — " + detail)); }
    }

    public static void main(String[] a) {
        // --- base normalisation
        PtsNormalizer n = new PtsNormalizer(1000);
        ok("no base yet", !n.hasBase(), null);
        PtsNormalizer.Sample v0 = n.accept(false, 5_000_000L, 100, 1);
        ok("first video sets base", n.hasBase() && n.base() == 5_000_000L, "base=" + n.base());
        ok("first video pts is 0", v0 != null && v0.ptsUs == 0, v0 == null ? "null" : String.valueOf(v0.ptsUs));
        PtsNormalizer.Sample v1 = n.accept(false, 5_033_333L, 100, 0);
        ok("relative pts", v1.ptsUs == 33_333L, String.valueOf(v1.ptsUs));

        // --- monotonic per track
        PtsNormalizer.Sample late = n.accept(false, 5_010_000L, 100, 0);
        ok("late video clamped", late.ptsUs == 33_333L, String.valueOf(late.ptsUs));
        PtsNormalizer.Sample audio1 = n.accept(true, 5_040_000L, 50, 0);
        ok("audio keeps its own clock", audio1 != null && audio1.ptsUs == 40_000L,
                audio1 == null ? "null" : String.valueOf(audio1.ptsUs));
        PtsNormalizer.Sample audioLate = n.accept(true, 5_020_000L, 50, 0);
        ok("late audio clamped", audioLate.ptsUs == 40_000L, String.valueOf(audioLate.ptsUs));

        // --- audio before the first video is dropped
        PtsNormalizer early = new PtsNormalizer(1000);
        ok("audio before video dropped", early.accept(true, 1_000L, 10, 0) == null, null);
        ok("still no base", !early.hasBase(), null);

        // --- pending queue cap and drop counting
        PtsNormalizer q = new PtsNormalizer(250);
        ok("queued 1", q.accept(false, 0, 100, 1) != null && q.pendingCount() == 1, null);
        ok("queued 2", q.accept(false, 33_333, 100, 0) != null && q.pendingCount() == 2, null);
        ok("cap drops the third", q.accept(false, 66_666, 100, 0) == null, null);
        ok("drop counted", q.dropped() == 1, "dropped=" + q.dropped());
        ok("pending bytes capped", q.pendingBytes() <= 250, "bytes=" + q.pendingBytes());
        ok("pending kept for flush", q.takePending().size() == 2, null);
        ok("pending cleared", q.pendingCount() == 0 && q.pendingBytes() == 0, null);

        // --- after the muxer starts everything is written, never queued
        q.muxStarted();
        PtsNormalizer.Sample after = q.accept(false, 99_999, 100, 0);
        ok("after start returns a sample", after != null, null);
        ok("after start queues nothing", q.pendingCount() == 0, null);

        // --- key-frame flag survives, other flags do not
        PtsNormalizer k = new PtsNormalizer(1000);
        PtsNormalizer.Sample key = k.accept(false, 0, 10, 0x1);
        PtsNormalizer.Sample nonKey = k.accept(false, 1, 10, 0x4);
        ok("key flag kept", key.flags == 1, String.valueOf(key.flags));
        ok("non-key cleared", nonKey.flags == 0, String.valueOf(nonKey.flags));

        System.out.println("PTS pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
