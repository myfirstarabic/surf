package com.vidgrab.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/**
 * A recording that started but has not produced a row yet. If the service or the whole process dies
 * before the stop path runs, the next launch turns this into a real row instead of losing it.
 */
public class PendingRecording {

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("vidgrab_pending", Context.MODE_PRIVATE);
    }

    public static void begin(Context c, long startedAt, String path, int w, int h, int audio) {
        prefs(c).edit()
                .putLong("started", startedAt)
                .putString("path", path == null ? "" : path)
                .putInt("w", w)
                .putInt("h", h)
                .putInt("audio", audio)
                .apply();
    }

    public static boolean exists(Context c) {
        return prefs(c).getString("path", "").length() > 0;
    }

    public static String path(Context c) {
        return prefs(c).getString("path", "");
    }

    public static void clear(Context c) {
        prefs(c).edit().clear().apply();
    }

    /**
     * Turns a pending recording into exactly one row: the file if it is playable, otherwise the
     * concrete reason. Safe to call from the service and from app start.
     */
    public static void reconcile(Context c) {
        String p = path(c);
        if (p == null || p.length() == 0) return;
        clear(c);
        File f = new File(p);
        String problem = f.exists() && f.length() > 0 ? OutputCheck.problem(f) : "الملف مكنش موجود";
        if (problem == null) {
            String name = SavePlan.recordingName("تسجيل شاشة " + Naming.stamp(), true);
            Publish.Saved saved = Publish.save(c, f, name);
            DownloadRecord rec = new DownloadRecord();
            rec.kind = M3u8.KIND_FILE;
            if (saved != null && saved.ok) {
                rec.state = DownloadRecord.DONE;
                rec.fileName = new File(saved.path).getName();
                rec.path = saved.uri;
                rec.localPath = saved.path;
                rec.total = saved.size;
                rec.note = "تسجيل شاشة · " + OutputCheck.report(new File(saved.path));
            } else {
                rec.state = DownloadRecord.ERROR;
                rec.fileName = "تسجيل شاشة";
                rec.error = "اتسجل بس مش اتخزّن: " + (saved == null ? "مفيش مساحة؟" : saved.error);
            }
            Downloads.get(c).add(rec);
            if (f.exists()) f.delete();
        } else {
            DownloadRecord bad = new DownloadRecord();
            bad.kind = M3u8.KIND_FILE;
            bad.state = DownloadRecord.ERROR;
            bad.fileName = "تسجيل شاشة";
            bad.error = problem;
            bad.diagStatus = f.exists() ? OutputCheck.sniff(f) : "مفيش ملف";
            bad.diagHeaders = f.exists() ? OutputCheck.tracks(f) : "";
            Downloads.get(c).add(bad);
            if (f.exists()) f.delete();
        }
    }
}



