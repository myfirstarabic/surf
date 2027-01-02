package com.vidgrab.app;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * A blob: URL is a file the page built in memory: the browser cannot fetch it from outside, so the
 * page reads it and hands it over in chunks. Small blobs (a recorded clip, a generated file) arrive
 * whole; a blob backed by a MediaSource (a live player) cannot be read this way at all, and that
 * case is reported instead of half-written.
 */
public final class BlobDownload {

    public static final int CHUNK = 384 * 1024;
    private static final long MAX = 3L * 1024 * 1024 * 1024;

    private static final class Job {
        File tmp;
        OutputStream out;
        long size;
        long written;
        String name;
        String mime;
        boolean failed;
    }

    private static final Map<String, Job> JOBS = new HashMap<String, Job>();
    private static int seq;

    public static synchronized String begin(Context c, long size, String mime) {
        String id = "blob" + (++seq);
        Job j = new Job();
        j.size = size;
        j.mime = mime == null ? "" : mime;
        j.name = Naming.ensureExt("ملف من الصفحة " + System.currentTimeMillis(),
                Naming.extForContentType(j.mime));
        if (size > MAX) {
            j.failed = true;
            JOBS.put(id, j);
            return id;
        }
        try {
            j.tmp = new File(c.getCacheDir(), "blob_" + System.currentTimeMillis());
            j.out = new FileOutputStream(j.tmp);
        } catch (Exception e) {
            j.failed = true;
        }
        JOBS.put(id, j);
        return id;
    }

    public static synchronized void chunk(String id, String base64) {
        Job j = JOBS.get(id);
        if (j == null || j.failed || j.out == null || base64 == null) return;
        try {
            byte[] data = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
            j.out.write(data);
            j.written += data.length;
        } catch (Throwable t) {
            j.failed = true;
        }
    }

    /** Returns the saved record, or null with {@link #error(String)} set for the caller. */
    public static synchronized String finish(Context c, String id) {
        Job j = JOBS.remove(id);
        if (j == null) return "empty";
        try {
            if (j.out != null) {
                j.out.flush();
                j.out.close();
            }
        } catch (Throwable ignored) { }
        if (j.failed) {
            cleanup(j);
            return "failed";
        }
        if (j.written == 0) {
            cleanup(j);
            return "empty";
        }
        try {
            Publish.Saved saved = Publish.save(c, j.tmp, j.name);
            if (!saved.ok) {
                cleanup(j);
                return saved.error == null ? "save" : saved.error;
            }
            DownloadRecord rec = new DownloadRecord();
            rec.kind = M3u8.KIND_FILE;
            rec.state = DownloadRecord.DONE;
            rec.fileName = j.name;
            rec.path = saved.uri;
            rec.localPath = saved.path;
            rec.total = saved.size > 0 ? saved.size : j.written;
            rec.mime = j.mime;
            rec.note = T.t("من الصفحة · ") + Naming.typeLabel(j.mime, j.name);
            Downloads.get(c).add(rec);
            return null;
        } catch (Throwable t) {
            cleanup(j);
            return t.getClass().getSimpleName();
        } finally {
            cleanup(j);
        }
    }

    public static synchronized void fail(String id) {
        Job j = JOBS.remove(id);
        if (j != null) cleanup(j);
    }

    private static void cleanup(Job j) {
        try { if (j.out != null) j.out.close(); } catch (Throwable ignored) { }
        try { if (j.tmp != null && j.tmp.exists()) j.tmp.delete(); } catch (Throwable ignored) { }
    }

    /** The script that reads the blob in the page and streams it over. */
    public static String script(String url, String id, int chunk) {
        return "(function(){try{"
                + "var id=" + org.json.JSONObject.quote(id) + ";"
                + "fetch(" + org.json.JSONObject.quote(url) + ").then(function(r){return r.blob();})"
                + ".then(function(b){"
                + "var CH=" + chunk + ",size=b.size,off=0;"
                + "try{Android.blobStart(id,size);}catch(e){return;}"
                + "function step(){"
                + "if(off>=size){try{Android.blobEnd(id);}catch(e){}return;}"
                + "var fr=new FileReader();"
                + "fr.onload=function(){try{var s=String(fr.result),i=s.indexOf(',');"
                + "Android.blobChunk(id,i>=0?s.slice(i+1):s);}catch(e){}"
                + "off+=CH;step();};"
                + "fr.onerror=function(){try{Android.blobFail(id);}catch(e){}};"
                + "try{fr.readAsDataURL(b.slice(off,off+CH));}catch(e){"
                + "try{Android.blobFail(id);}catch(x){}}"
                + "}"
                + "step();"
                + "}).catch(function(e){try{Android.blobFail(id);}catch(x){}});"
                + "}catch(e){try{Android.blobFail(id);}catch(x){}}})();";
    }

    private BlobDownload() { }
}
