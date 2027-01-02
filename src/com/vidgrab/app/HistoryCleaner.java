package com.vidgrab.app;

import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewDatabase;

import java.io.File;
import java.util.List;

/** Clears browsing data and/or the detected-media list, and reports what went. */
public class HistoryCleaner {

    public static class Result {
        public int tabs;
        public boolean cookies;
        public int mediaItems;
        public int downloadRecords;
        public int filesDeleted;
        public int protectedKept;

        public String summary() {
            StringBuilder sb = new StringBuilder();
            sb.append("تم المسح:");
            if (tabs > 0) sb.append("\n• سجل التصفح (").append(tabs).append(" تاب)");
            if (cookies) sb.append("\n• الكوكيز وبيانات المواقع");
            if (protectedKept > 0) sb.append("\n• بيانات ").append(protectedKept)
                    .append(" موقع محمي فضلت زي ما هي");
            if (mediaItems > 0) sb.append("\n• ").append(mediaItems).append(" فيديو مكتشف");
            if (downloadRecords > 0) sb.append("\n• ").append(downloadRecords).append(" سجل تنزيل");
            if (filesDeleted > 0) sb.append("\n• ").append(filesDeleted).append(" ملف محذوف");
            if (sb.indexOf("\n") < 0) sb.append(" مفيش حاجة اتحددت");
            return sb.toString();
        }
    }

    public static Result clear(Context ctx, List<WebView> webViews, Sniffer sniffer,
                               boolean history, boolean cookies, boolean media, boolean files) {
        Result r = new Result();
        // Read before the history goes: the protected hosts come from the pages we know about.
        java.util.List<String> knownUrls = new java.util.ArrayList<String>();
        for (WebView w : webViews) {
            try {
                knownUrls.add(w.getUrl());
            } catch (Throwable ignored) { }
        }
        java.util.Set<String> protect = Guard.all(ctx);
        java.util.List<String> hosts = Wipe.knownHosts(ctx, knownUrls);

        if (history) {
            // The app's own list is not WebView's: without this the sheet still shows old pages.
            try {
                History.clear(ctx);
            } catch (Exception ignored) { }
            for (WebView w : webViews) {
                try {
                    w.clearHistory();
                    w.clearFormData();
                    w.clearCache(true);
                    r.tabs++;
                } catch (Exception ignored) { }
            }
            try {
                WebViewDatabase db = WebViewDatabase.getInstance(ctx);
                db.clearFormData();
                db.clearHttpAuthUsernamePassword();
            } catch (Exception ignored) { }
        }

        if (cookies) {
            try {
                // The protected sites keep their cookies and storage; everything else goes.
                Wipe.cookies(ctx, protect, hosts);
                Wipe.storage(ctx, protect, hosts, null);
                r.cookies = true;
                r.protectedKept = protect.size();
            } catch (Exception ignored) { }
        }

        if (media && sniffer != null) {
            r.mediaItems = sniffer.size();
            sniffer.clear();
            ProbeCache.clear();
        }

        if (files) {
            List<DownloadRecord> all = Downloads.get(ctx).all();
            for (DownloadRecord rec : all) {
                if (rec.state == DownloadRecord.DONE && rec.path.length() > 0) {
                    if (deletePublished(ctx, rec.path)) r.filesDeleted++;
                }
                Downloads.get(ctx).remove(rec.id);
                r.downloadRecords++;
            }
        }

        return r;
    }

    /** Removes a file we published earlier (MediaStore entry or our own provider). */
    static boolean deletePublished(Context ctx, String uriString) {
        try {
            Uri uri = Uri.parse(uriString);
            if ("content".equals(uri.getScheme())) {
                if (FileShareProvider.AUTHORITY.equals(uri.getAuthority())) {
                    String name = uri.getLastPathSegment();
                    File dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    if (dir == null) dir = new File(ctx.getFilesDir(), "downloads");
                    File f = new File(dir, name == null ? "" : name);
                    return f.exists() && f.delete();
                }
                return ctx.getContentResolver().delete(uri, null, null) > 0;
            }
            if ("file".equals(uri.getScheme())) {
                File f = new File(uri.getPath());
                return f.exists() && f.delete();
            }
        } catch (Exception ignored) { }
        return false;
    }
}



