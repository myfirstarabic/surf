import com.vidgrab.app.SavePlan;

import java.util.HashSet;
import java.util.Set;

public class SaveTest {
    static int pass = 0, fail = 0;

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    static void eq(String n, String got, String want) {
        boolean same = want == null ? got == null : want.equals(got);
        ok(n, same, "got [" + got + "] want [" + want + "]");
    }

    public static void main(String[] a) {
        eq("mp4 goes to Movies", SavePlan.dirFor("clip.mp4"), "Movies/Surf");
        eq("webm goes to Movies", SavePlan.dirFor("clip.webm"), "Movies/Surf");
        eq("ts goes to Movies", SavePlan.dirFor("rec.ts"), "Movies/Surf");
        eq("mp3 goes to Music", SavePlan.dirFor("song.mp3"), "Music/Surf");
        eq("m4a goes to Music", SavePlan.dirFor("audio.m4a"), "Music/Surf");
        eq("pdf goes to Download", SavePlan.dirFor("doc.pdf"), "Download/Surf");
        eq("apk goes to Download", SavePlan.dirFor("app.apk"), "Download/Surf");
        eq("image goes to Download", SavePlan.dirFor("pic.jpg"), "Download/Surf");

        eq("visible path mp4", SavePlan.visiblePath("clip.mp4"), "Movies/Surf/clip.mp4");
        eq("visible path mp3", SavePlan.visiblePath("song.mp3"), "Music/Surf/song.mp3");
        eq("visible path pdf", SavePlan.visiblePath("doc.pdf"), "Download/Surf/doc.pdf");

        ok("video collection", SavePlan.collectionFor("a.mp4") == SavePlan.COLLECTION_VIDEO, "mp4");
        ok("audio collection", SavePlan.collectionFor("a.mp3") == SavePlan.COLLECTION_AUDIO, "mp3");
        ok("file collection", SavePlan.collectionFor("a.zip") == SavePlan.COLLECTION_FILES, "zip");
        ok("uppercase extension still video", SavePlan.collectionFor("A.MP4") == SavePlan.COLLECTION_VIDEO, "MP4");

        Set<String> taken = new HashSet<String>();
        eq("free name kept", SavePlan.unique("clip.mp4", taken), "clip.mp4");
        taken.add("clip.mp4");
        eq("clash numbered", SavePlan.unique("clip.mp4", taken), "clip (1).mp4");
        taken.add("clip (1).mp4");
        eq("second clash numbered", SavePlan.unique("clip.mp4", taken), "clip (2).mp4");
        eq("null set is fine", SavePlan.unique("x.mp4", null), "x.mp4");

        eq("remuxed recording is mp4", SavePlan.recordingName("ماتش", true), "ماتش.mp4");
        eq("failed remux keeps ts", SavePlan.recordingName("ماتش", false), "ماتش.ts");
        eq("empty title default", SavePlan.recordingName("", true), "تسجيل.mp4");
        String longName = SavePlan.recordingName(
                "عنوان طويل جدا جدا جدا جدا جدا جدا جدا جدا جدا جدا جدا جدا جدا جدا جدا جدا", true);
        ok("long title truncated", longName.length() <= 64, "len " + longName.length());

        ok("saved line has path", SavePlan.savedLine("Movies/Surf/a.mp4", 2048)
                .contains("Movies/Surf/a.mp4"), SavePlan.savedLine("Movies/Surf/a.mp4", 2048));

        System.out.println("SAVE pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
