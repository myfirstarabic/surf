package com.vidgrab.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Serves finished files from app storage so any player can open them. */
public class FileShareProvider extends ContentProvider {

    public static final String AUTHORITY = "com.vidgrab.app.files";

    /** Old form: a bare name inside the downloads folder. */
    public static Uri uriFor(String fileName) {
        return Uri.parse("content://" + AUTHORITY + "/" + Uri.encode(fileName));
    }

    /** Preferred: the file itself, encoded as its path. */
    public static Uri uriFor(File f) {
        return Uri.parse("content://" + AUTHORITY + "/" + Uri.encode(f.getAbsolutePath()));
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        try {
            return resolveInner(uri);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Exception e) {
            throw new FileNotFoundException(e.toString());
        }
    }

    private File resolveInner(Uri uri) throws Exception {
        String raw = uri.getLastPathSegment();
        if (raw == null || raw.length() == 0) throw new FileNotFoundException("no path");
        File f = new File(raw);
        if (!f.isAbsolute()) {
            File dir = getContext().getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) dir = new File(getContext().getFilesDir(), "downloads");
            f = new File(dir, raw);
        }
        String path = f.getCanonicalPath();
        String rootA = getContext().getFilesDir().getCanonicalPath();
        File ext = getContext().getExternalFilesDir(null);
        String rootB = ext == null ? rootA : ext.getCanonicalPath();
        if (!path.startsWith(rootA) && !path.startsWith(rootB)) {
            throw new FileNotFoundException("outside app storage: " + path);
        }
        if (!f.exists()) throw new FileNotFoundException(path);
        return f;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = resolve(uri);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        String name = "";
        long size = 0;
        try {
            File f = resolve(uri);
            name = f.getName();
            size = f.length();
        } catch (Exception e) {
            name = uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment();
        }
        String[] cols = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols, 1);
        c.addRow(new Object[]{name, size});
        return c;
    }

    @Override
    public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        return Publish.mimeFor(name == null ? "" : name);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}



