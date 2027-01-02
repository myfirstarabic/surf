package com.vidgrab.app;

import android.content.Context;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Injects the floating download/record button next to each video element on the page. */
public class PageButton {

    private static String cached;

    public static synchronized String script(Context c) {
        if (cached != null) return cached;
        InputStream in = null;
        try {
            in = c.getAssets().open("page.js");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            cached = out.toString("UTF-8");
        } catch (Exception e) {
            cached = "";
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
        }
        return cached;
    }

    public static void inject(WebView w) {
        if (w == null) return;
        if (!Settings.pageButton(w.getContext())) {
            remove(w);
            return;
        }
        String js = script(w.getContext());
        if (js.length() == 0) return;
        try {
            w.evaluateJavascript(js, null);
        } catch (Exception ignored) { }
    }

    /** Take the in-page button off a tab the user is done with. */
    public static void remove(WebView w) {
        if (w == null) return;
        try {
            w.evaluateJavascript("(function(){try{var e=document.querySelectorAll('[data-vidgrab]');"
                    + "for(var i=0;i<e.length;i++){e[i].remove();}}catch(x){}})();", null);
        } catch (Exception ignored) { }
    }

    public static void setLabel(WebView w, String src, String label, String state) {
        if (w == null) return;
        try {
            String js = "window.__vgSetLabel && window.__vgSetLabel("
                    + JSONObject.quote(src == null ? "" : src) + ","
                    + JSONObject.quote(label) + ","
                    + JSONObject.quote(state) + ");";
            w.evaluateJavascript(js, null);
        } catch (Exception ignored) { }
    }
}



