package com.vidgrab.app;

import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewDatabase;

import java.util.List;

/**
 * The fire button: closes tabs and wipes their data, like DuckDuckGo's flame.
 *
 * One tab: the page's own storage is cleared from inside the page, its host's cookies are expired,
 * the WebView cache and history go, then the tab is destroyed. Everything: all cookies, all WebView
 * storage (localStorage/indexedDB included), cache, history and saved form data, then every tab is
 * closed. The steps themselves come from {@link FirePlan}.
 */
public final class Fire {

    /** Wipes one tab and returns what was done, for the toast and the diagnostic. */
    public static String tab(android.content.Context ctx, WebView w, String url, Runnable close) {
        StringBuilder done = new StringBuilder();
        List<String> steps = FirePlan.forTab();
        for (String step : steps) {
            try {
                if (FirePlan.TAB_STORAGE.equals(step) && w != null) {
                    w.evaluateJavascript(FirePlan.wipeScript(), null);
                } else if (FirePlan.COOKIES_HOST.equals(step)) {
                    clearHostCookies(url);
                } else if (FirePlan.TAB_CACHE.equals(step) && w != null) {
                    w.clearCache(true);
                } else if (FirePlan.TAB_HISTORY.equals(step) && w != null) {
                    w.clearHistory();
                } else if (FirePlan.CLOSE_TAB.equals(step)) {
                    if (close != null) close.run();
                }
            } catch (Throwable t) {
                done.append(" (").append(FirePlan.label(step)).append(" فشل: ")
                        .append(t.getClass().getSimpleName()).append(")");
            }
        }
        try {
            CookieManager.getInstance().flush();
        } catch (Throwable ignored) { }
        // The app keeps its own list too: wipe this tab's pages from it, not just WebView's history.
        try {
            if (ctx != null) {
                History.remove(ctx, url);
                History.removeSite(ctx, url);
            }
        } catch (Throwable t) {
            done.append(" (مسح السجل فشل: ").append(t.getClass().getSimpleName()).append(")");
        }
        return "مسحت التاب: " + done;
    }

    /** Wipes everything and closes every tab. */
    public static String all(android.content.Context ctx, WebView w, Runnable closeAll) {
        StringBuilder done = new StringBuilder();
        List<String> steps = FirePlan.forAll();
        for (String step : steps) {
            try {
                if (FirePlan.ALL_STORAGE.equals(step)) {
                    WebStorage.getInstance().deleteAllData();
                } else if (FirePlan.ALL_COOKIES.equals(step)) {
                    CookieManager cm = CookieManager.getInstance();
                    cm.removeAllCookies(null);
                    cm.flush();
                } else if (FirePlan.ALL_CACHE.equals(step)) {
                    if (w != null) w.clearCache(true);
                } else if (FirePlan.ALL_HISTORY.equals(step)) {
                    if (w != null) w.clearHistory();
                    if (w != null) w.clearFormData();
                } else if (FirePlan.ALL_FORM_DATA.equals(step)) {
                    try {
                        if (ctx != null) WebViewDatabase.getInstance(ctx).clearFormData();
                    } catch (Throwable ignored) { }
                } else if (FirePlan.CLOSE_ALL.equals(step)) {
                    if (closeAll != null) closeAll.run();
                }
            } catch (Throwable t) {
                done.append(" (").append(FirePlan.label(step)).append(" فشل: ")
                        .append(t.getClass().getSimpleName()).append(")");
            }
        }
        // The app's own list lives outside WebView, so it is wiped here, after the WebView steps.
        try {
            if (ctx != null) History.clear(ctx);
        } catch (Throwable t) {
            done.append(" (مسح السجل فشل: ").append(t.getClass().getSimpleName()).append(")");
        }
        return "مسحت كل حاجة: " + done;
    }

    /** Expires every cookie the host gave us, including its subdomains. */
    static void clearHostCookies(String url) {
        if (url == null || url.length() == 0) return;
        try {
            CookieManager cm = CookieManager.getInstance();
            String all = cm.getCookie(url);
            if (all == null || all.length() == 0) return;
            String host = Naming.hostOf(url);
            for (String pair : all.split(";")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String name = pair.substring(0, eq).trim();
                cm.setCookie(url, name + "=; Max-Age=0; Path=/");
                if (host.length() > 0) {
                    cm.setCookie("https://" + host, name + "=; Max-Age=0; Path=/");
                    int dot = host.indexOf('.');
                    if (dot > 0) {
                        cm.setCookie("https://" + host.substring(dot),
                                name + "=; Max-Age=0; Path=/; Domain=." + host.substring(dot));
                    }
                }
            }
            cm.flush();
        } catch (Throwable ignored) { }
    }

    private Fire() { }
}



