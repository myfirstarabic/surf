package com.vidgrab.app;

import java.util.ArrayList;
import java.util.List;

/**
 * What the fire button clears, and in which order. Kept pure so the plan can be tested without a
 * device; the WebView calls themselves live in {@link Fire}.
 *
 * Order matters: the page is asked to wipe its own storage first (while it still exists), then the
 * WebView's cache and history go, then the tab is destroyed.
 */
public final class FirePlan {

    public static final String TAB_STORAGE = "tab-storage";
    public static final String TAB_CACHE = "tab-cache";
    public static final String TAB_HISTORY = "tab-history";
    public static final String COOKIES_HOST = "cookies-host";
    public static final String CLOSE_TAB = "close-tab";

    public static final String ALL_COOKIES = "all-cookies";
    public static final String ALL_STORAGE = "all-storage";
    public static final String ALL_CACHE = "all-cache";
    public static final String ALL_HISTORY = "all-history";
    public static final String ALL_FORM_DATA = "all-form-data";
    public static final String CLOSE_ALL = "close-all";

    /** The steps for one tab, in order. */
    public static List<String> forTab() {
        List<String> steps = new ArrayList<String>();
        steps.add(TAB_STORAGE);
        steps.add(COOKIES_HOST);
        steps.add(TAB_CACHE);
        steps.add(TAB_HISTORY);
        steps.add(CLOSE_TAB);
        return steps;
    }

    /** The steps for everything, in order. */
    public static List<String> forAll() {
        List<String> steps = new ArrayList<String>();
        steps.add(ALL_STORAGE);
        steps.add(ALL_COOKIES);
        steps.add(ALL_CACHE);
        steps.add(ALL_HISTORY);
        steps.add(ALL_FORM_DATA);
        steps.add(CLOSE_ALL);
        return steps;
    }

    /** The JavaScript that wipes a page's own storage before the tab goes away. */
    public static String wipeScript() {
        return "(function(){try{"
                + "window.localStorage&&window.localStorage.clear();"
                + "window.sessionStorage&&window.sessionStorage.clear();"
                + "if(window.indexedDB&&indexedDB.databases){indexedDB.databases().then(function(dbs){"
                + "for(var i=0;i<dbs.length;i++){try{indexedDB.deleteDatabase(dbs[i].name);}catch(e){}}"
                + "});}"
                + "if(window.caches&&caches.keys){caches.keys().then(function(ks){"
                + "for(var i=0;i<ks.length;i++){try{caches.delete(ks[i]);}catch(e){}} });}"
                + "try{if(navigator.serviceWorker&&navigator.serviceWorker.getRegistrations){"
                + "navigator.serviceWorker.getRegistrations().then(function(rs){"
                + "for(var i=0;i<rs.length;i++){try{rs[i].unregister();}catch(e){}} });}}catch(e){}"
                + "}catch(e){}})();";
    }

    /** The user-facing label for a step, for the toast and the diagnostic. */
    public static String label(String step) {
        if (TAB_STORAGE.equals(step)) return "مسح تخزين الصفحة";
        if (TAB_CACHE.equals(step)) return "مسح الكاش";
        if (TAB_HISTORY.equals(step)) return "مسح السجل";
        if (COOKIES_HOST.equals(step)) return "مسح كوكيز الموقع";
        if (CLOSE_TAB.equals(step)) return "قفل التاب";
        if (ALL_COOKIES.equals(step)) return "مسح كل الكوكيز";
        if (ALL_STORAGE.equals(step)) return "مسح كل التخزين";
        if (ALL_CACHE.equals(step)) return "مسح كل الكاش";
        if (ALL_HISTORY.equals(step)) return "مسح كل السجل";
        if (ALL_FORM_DATA.equals(step)) return "مسح بيانات الفورم";
        if (CLOSE_ALL.equals(step)) return "قفل كل التابات";
        return step;
    }

    private FirePlan() { }
}



