package com.vidgrab.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Wipes site data everywhere except the protected sites.
 *
 * Cookies: everything is removed, then the protected hosts get their cookies back. Storage:
 * WebStorage can only be cleared all at once, so when anything is protected the wipe goes origin by
 * origin instead, in a throwaway WebView that is given each origin's address without a network
 * fetch, and the protected origins are simply never visited.
 */
public final class Wipe {

    /** One year: a restored cookie has to outlive the next app start to be worth keeping. */
    private static final int KEEP_SECONDS = 365 * 24 * 60 * 60;

    /** Every host the user has been on, from the app's own list plus the urls passed in. */
    public static List<String> knownHosts(Context ctx, List<String> urls) {
        List<String> out = new ArrayList<String>();
        if (urls != null) {
            for (String u : urls) {
                String h = Guard.normalize(u);
                if (h.length() > 0 && !out.contains(h)) out.add(h);
            }
        }
        try {
            for (History.Entry e : History.list(ctx)) {
                String h = Guard.normalize(e.url);
                if (h.length() > 0 && !out.contains(h)) out.add(h);
            }
        } catch (Throwable ignored) { }
        return out;
    }

    /** Expires every cookie, then puts the protected hosts' cookies back. */
    public static void cookies(Context ctx, Set<String> protect, List<String> hosts) {
        CookieManager cm = CookieManager.getInstance();
        Map<String, String> kept = new LinkedHashMap<String, String>();
        if (protect != null && !protect.isEmpty()) {
            List<String> keepHosts = new ArrayList<String>(protect);
            if (hosts != null) {
                for (String h : hosts) {
                    if (Guard.covered(protect, h) && !keepHosts.contains(h)) keepHosts.add(h);
                }
            }
            for (String h : keepHosts) {
                try {
                    String raw = cm.getCookie("https://" + h + "/");
                    if (raw != null && raw.length() > 0) kept.put(h, raw);
                } catch (Throwable ignored) { }
            }
        }
        try {
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Throwable ignored) { }

        for (Map.Entry<String, String> e : kept.entrySet()) {
            String host = e.getKey();
            for (String pair : e.getValue().split(";")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String name = pair.substring(0, eq).trim();
                String value = pair.substring(eq + 1).trim();
                if (name.length() == 0) continue;
                try {
                    cm.setCookie("https://" + host + "/", name + "=" + value
                            + "; Path=/; Max-Age=" + KEEP_SECONDS);
                } catch (Throwable ignored) { }
            }
        }
        try {
            cm.flush();
        } catch (Throwable ignored) { }
    }

    /** Clears site storage everywhere except the protected origins, then calls back. */
    public static void storage(Context ctx, Set<String> protect, List<String> hosts, Runnable done) {
        if (protect == null || protect.isEmpty()) {
            try {
                WebStorage.getInstance().deleteAllData();
            } catch (Throwable ignored) { }
            if (done != null) done.run();
            return;
        }
        List<String> targets = new ArrayList<String>();
        if (hosts != null) {
            for (String h : hosts) {
                if (!Guard.covered(protect, h)) targets.add(h);
            }
        }
        wipeOrigins(ctx, targets, done);
    }

    /**
     * Visits each origin in a throwaway WebView and runs the page-side wipe there. The origin comes
     * from the base url, so nothing is downloaded and no cookie is needed.
     */
    private static void wipeOrigins(final Context ctx, final List<String> hosts, final Runnable done) {
        final Handler ui = new Handler(Looper.getMainLooper());
        class Step implements Runnable {
            int i;

            public void run() {
                if (i >= hosts.size()) {
                    if (done != null) done.run();
                    return;
                }
                final String host = hosts.get(i++);
                final WebView w;
                try {
                    w = new WebView(ctx.getApplicationContext());
                    w.getSettings().setJavaScriptEnabled(true);
                } catch (Throwable t) {
                    ui.post(this);
                    return;
                }
                final boolean[] moved = new boolean[]{false};
                final Runnable advance = new Runnable() {
                    public void run() {
                        if (moved[0]) return;
                        moved[0] = true;
                        try {
                            w.destroy();
                        } catch (Throwable ignored) { }
                        ui.post(Step.this);
                    }
                };
                try {
                    w.setWebViewClient(new WebViewClient() {
                        public void onPageFinished(WebView v, String url) {
                            try {
                                v.evaluateJavascript(FirePlan.wipeScript(), null);
                            } catch (Throwable ignored) { }
                            ui.postDelayed(advance, 260);
                        }
                    });
                    w.loadDataWithBaseURL("https://" + host + "/",
                            "<html><body></body></html>", "text/html", "utf-8", null);
                } catch (Throwable t) {
                    advance.run();
                    return;
                }
                ui.postDelayed(advance, 1800);   // never wait on a page that does not finish
            }
        }
        ui.post(new Step());
    }

    private Wipe() { }
}
