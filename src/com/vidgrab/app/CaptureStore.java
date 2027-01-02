package com.vidgrab.app;

import android.content.Context;
import android.util.Base64;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Keeps the bytes the player already decoded-to-buffer, instead of asking the CDN for them again.
 *
 * Live streams here rotate short-lived tokens, so a second request from us gets 403. Tapping
 * SourceBuffer.appendBuffer means we never make that request: we store exactly what the page was
 * allowed to fetch, then remux the fragments into a playable MP4 afterwards.
 */
public final class CaptureStore {

    /** Beyond this we stop accepting chunks rather than fill the phone. */
    private static final long MAX_BYTES = 400L * 1024 * 1024;

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();
    private static final AtomicLong BYTES = new AtomicLong();
    private static volatile boolean armed;
    private static volatile File out;
    private static volatile FileOutputStream stream;
    private static volatile int chunks;
    private static volatile String error = "";
    private static volatile long startedAt;

    public static synchronized void arm(Context c) {
        closeQuietly();
        File dir = new File(c.getCacheDir(), "capture");
        if (!dir.exists()) dir.mkdirs();
        out = new File(dir, "live_" + System.currentTimeMillis() + ".mp4");
        try {
            stream = new FileOutputStream(out);
        } catch (Exception e) {
            stream = null;
            error = "مش قادر أفتح ملف الالتقاط: " + e.getClass().getSimpleName();
            armed = false;
            return;
        }
        BYTES.set(0);
        chunks = 0;
        error = "";
        startedAt = System.currentTimeMillis();
        armed = true;
    }

    public static boolean armed() {
        return armed;
    }

    public static String status() {
        return "التقاط البث: " + (armed ? "شغال" : "واقف")
                + " · قطع " + chunks + " · " + Naming.prettySize(BYTES.get())
                + (error.length() > 0 ? " · " + error : "");
    }

    /** Called from the page on every appendBuffer, already base64. */
    public static void append(String b64) {
        if (!armed || b64 == null || b64.length() == 0) return;
        if (BYTES.get() >= MAX_BYTES) {
            error = "وصل سقف الالتقاط";
            return;
        }
        final byte[] data;
        try {
            data = Base64.decode(b64, Base64.DEFAULT);
        } catch (Exception e) {
            return;
        }
        WRITER.execute(new Runnable() {
            public void run() {
                FileOutputStream s = stream;
                if (s == null) return;
                try {
                    s.write(data);
                    BYTES.addAndGet(data.length);
                    chunks++;
                } catch (Exception e) {
                    error = "فشل الكتابة: " + e.getClass().getSimpleName();
                }
            }
        });
    }

    /** Stops accepting chunks and returns the raw fragment file. */
    public static synchronized File finish() {
        armed = false;
        final File done = out;
        WRITER.execute(new Runnable() {
            public void run() {
                closeQuietly();
            }
        });
        try {
            // let the queued writes land before the caller remuxes
            Thread.sleep(250);
        } catch (InterruptedException ignored) { }
        return done;
    }

    private static void closeQuietly() {
        FileOutputStream s = stream;
        stream = null;
        if (s != null) {
            try { s.flush(); } catch (Exception ignored) { }
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    private CaptureStore() { }
}



