package com.vidgrab.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Writes a finished file somewhere the user can find it, and proves the write worked.
 * Video goes to Movies/Surf, audio to Music/Surf, everything else to Download/Surf.
 */
public class Publish {

    public static class Saved {
        public boolean ok;
        public String uri = "";
        public String path = "";
        public long size;
        public String error = "";
    }

    public static String mimeFor(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (n.endsWith(".mp4") || n.endsWith(".m4v")) return "video/mp4";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".mkv")) return "video/x-matroska";
        if (n.endsWith(".mov")) return "video/quicktime";
        if (n.endsWith(".3gp")) return "video/3gpp";
        if (n.endsWith(".ts")) return "video/mp2t";
        if (n.endsWith(".flv")) return "video/x-flv";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".aac")) return "audio/aac";
        if (n.endsWith(".ogg")) return "audio/ogg";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".zip")) return "application/zip";
        if (n.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".txt")) return "text/plain";
        return "application/octet-stream";
    }

    private static Uri collectionFor(Context ctx, String name) {
        int c = SavePlan.collectionFor(name);
        if (Build.VERSION.SDK_INT >= 29) {
            if (c == SavePlan.COLLECTION_VIDEO) return MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            if (c == SavePlan.COLLECTION_AUDIO) return MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            return MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        }
        if (c == SavePlan.COLLECTION_VIDEO) return MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        if (c == SavePlan.COLLECTION_AUDIO) return MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        return MediaStore.Downloads.EXTERNAL_CONTENT_URI;
    }

    /** Saves and verifies. Never throws: the result says what happened and where the file is. */
    public static Saved save(Context ctx, File src, String displayName) {
        Saved out = new Saved();
        if (src == null || !src.exists() || src.length() == 0) {
            out.error = "الملف المؤقت فاضي";
            return out;
        }
        String name = Naming.sanitize(displayName == null ? "ملف" : displayName);
        long want = src.length();

        if (Build.VERSION.SDK_INT >= 29) {
            Saved viaStore = saveToMediaStore(ctx, src, name, want);
            if (viaStore.ok) return viaStore;
            out = viaStore;
        }
        Saved direct = saveToAppFolder(ctx, src, name, want);
        if (direct.ok) return direct;
        if (out.error.length() == 0) out = direct;
        return out;
    }

    private static Saved saveToMediaStore(Context ctx, File src, String name, long want) {
        Saved out = new Saved();
        Uri uri = null;
        try {
            ContentResolver cr = ctx.getContentResolver();
            String dir = SavePlan.dirFor(name);
            String mime = mimeFor(name);

            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, dir);
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            uri = cr.insert(collectionFor(ctx, name), v);
            if (uri == null) {
                out.error = "الميديا ستور رفض إنشاء الملف في " + dir;
                return out;
            }
            OutputStream os = cr.openOutputStream(uri);
            if (os == null) {
                out.error = "مش قادر أكتب في " + dir;
                cr.delete(uri, null, null);
                return out;
            }
            try {
                copy(src, os);
            } finally {
                try { os.close(); } catch (IOException ignored) { }
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, done, null, null);

            long stored = -1;
            String storedName = name;
            Cursor c = cr.query(uri, new String[]{MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        stored = c.getLong(0);
                        String n = c.getString(1);
                        if (n != null && n.length() > 0) storedName = n;
                    }
                } finally {
                    c.close();
                }
            }
            if (stored != want) {
                out.error = "الحجم اللي اتكتب (" + stored + ") مش زي الأصل (" + want + ")";
                try { cr.delete(uri, null, null); } catch (Exception ignored) { }
                return out;
            }
            out.ok = true;
            out.uri = uri.toString();
            out.size = stored;
            out.path = SavePlan.visiblePath(storedName);
            return out;
        } catch (Exception e) {
            out.ok = false;
            out.error = "فشل الحفظ في الميديا ستور: " + shortReason(e);
            if (uri != null) {
                try { ctx.getContentResolver().delete(uri, null, null); } catch (Exception ignored) { }
            }
            return out;
        }
    }

    /**
     * Checks the copy the user will actually open. A MediaStore entry has no File we can stat under
     * scoped storage, so it is read back through its content URI; a plain file is checked directly.
     */
    public static String verify(android.content.Context ctx, Saved saved, long expectedLen) {
        if (saved == null || !saved.ok) return "مفيش نسخة منشورة";
        try {
            if (saved.uri != null && saved.uri.length() > 0) {
                android.net.Uri uri = android.net.Uri.parse(saved.uri);
                long size = -1;
                android.database.Cursor c = ctx.getContentResolver().query(uri,
                        new String[]{android.provider.MediaStore.MediaColumns.SIZE}, null, null, null);
                if (c != null) {
                    try {
                        if (c.moveToFirst()) size = c.getLong(0);
                    } finally {
                        c.close();
                    }
                }
                if (size <= 0) return "الميديا ستور مالوش حجم للنسخة المنشورة";
                if (expectedLen > 0 && size != expectedLen) {
                    return "النسخة المنشورة " + size + " بايت والأصل " + expectedLen;
                }
                java.io.InputStream in = ctx.getContentResolver().openInputStream(uri);
                if (in == null) return "مش قادر أفتح النسخة المنشورة";
                try {
                    byte[] head = new byte[16];
                    int n = in.read(head);
                    if (n <= 0) return "النسخة المنشورة فاضية";
                } finally {
                    try { in.close(); } catch (Exception ignored) { }
                }
                return null;
            }
            java.io.File f = new java.io.File(saved.path == null ? "" : saved.path);
            if (!f.exists()) return "الملف مش موجود";
            if (expectedLen > 0 && f.length() != expectedLen) {
                return "النسخة المنشورة " + f.length() + " بايت والأصل " + expectedLen;
            }
            return OutputCheck.problem(f);
        } catch (Exception e) {
            return "مش قادر أتحقق من النسخة المنشورة: " + e.getClass().getSimpleName();
        }
    }

    /** Fallback: a real folder on shared storage, still openable from any file manager. */
    private static Saved saveToAppFolder(Context ctx, File src, String name, long want) {
        Saved out = new Saved();
        File dir = null;
        int c = SavePlan.collectionFor(name);
        if (c == SavePlan.COLLECTION_VIDEO) dir = ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        else if (c == SavePlan.COLLECTION_AUDIO) dir = ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        else dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = ctx.getFilesDir();
        File folder = new File(dir, "Surf");
        try {
            if (!folder.exists() && !folder.mkdirs()) {
                out.error = "مش قادر أعمل مجلد " + folder.getAbsolutePath();
                return out;
            }
            Set<String> taken = new HashSet<String>();
            File[] existing = folder.listFiles();
            if (existing != null) {
                for (File f : existing) taken.add(f.getName());
            }
            String finalName = SavePlan.unique(name, taken);
            File target = new File(folder, finalName);
            FileOutputStream os = new FileOutputStream(target);
            try {
                copy(src, os);
            } finally {
                try { os.close(); } catch (IOException ignored) { }
            }
            if (target.length() != want) {
                out.error = "الحجم بعد الكتابة مش مظبوط (" + target.length() + ")";
                target.delete();
                return out;
            }
            out.ok = true;
            out.size = target.length();
            out.path = target.getAbsolutePath();
            try {
                out.uri = FileShareProvider.uriFor(target).toString();
            } catch (Exception ignored) {
                out.uri = Uri.fromFile(target).toString();
            }
            return out;
        } catch (Exception e) {
            out.error = "فشل الحفظ في " + folder.getAbsolutePath() + ": " + shortReason(e);
            return out;
        }
    }

    private static String shortReason(Exception e) {
        String m = e.getMessage();
        if (m == null || m.length() == 0) return e.getClass().getSimpleName();
        return m.length() > 120 ? m.substring(0, 120) : m;
    }

    static void copy(File src, OutputStream os) throws IOException {
        InputStream in = new FileInputStream(src);
        try {
            byte[] buf = new byte[131072];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            os.flush();
        } finally {
            try { in.close(); } catch (IOException ignored) { }
        }
    }
}



