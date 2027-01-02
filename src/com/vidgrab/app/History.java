package com.vidgrab.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * A small, local history for the overflow menu: the last visited pages, newest first.
 * Private tabs are never recorded. Kept deliberately small (200 entries) and easy to wipe.
 */
public final class History {

    private static final int MAX = 200;

    public static final class Entry {
        public String url = "";
        public String title = "";
        public long at;
    }

    public static void add(Context c, String url, String title) {
        String clean = clean(url);
        if (clean == null) return;
        url = clean;
        List<Entry> all = list(c);
        for (int i = 0; i < all.size(); i++) {
            if (url.equals(all.get(i).url)) all.remove(i--);
        }
        Entry e = new Entry();
        e.url = url;
        e.title = title == null ? "" : title;
        e.at = System.currentTimeMillis();
        all.add(0, e);
        while (all.size() > MAX) all.remove(all.size() - 1);
        save(c, all);
    }

    public static List<Entry> list(Context c) {
        List<Entry> out = new ArrayList<Entry>();
        try {
            JSONArray arr = new JSONArray(prefs(c).getString("history", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONArray row = arr.optJSONArray(i);
                if (row == null || row.length() < 3) continue;
                Entry e = new Entry();
                e.url = row.optString(0, "");
                e.title = row.optString(1, "");
                e.at = row.optLong(2, 0);
                // Old builds recorded app links (intent://…): they are not pages, so drop them.
                if (clean(e.url) != null) out.add(e);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Wipes the saved list now, not later: the clear has to survive a kill right after Flush. */
    public static void clear(Context c) {
        try {
            prefs(c).edit().remove("history").commit();
        } catch (Throwable ignored) { }
    }

    /** Drops one page from the list (single-tab Flush). */
    public static void remove(Context c, String url) {
        String target = clean(url);
        if (target == null) return;
        List<Entry> all = list(c);
        boolean changed = false;
        for (int i = 0; i < all.size(); i++) {
            if (target.equals(all.get(i).url)) {
                all.remove(i--);
                changed = true;
            }
        }
        if (changed) save(c, all);
    }

    /** Drops every page of one site (single-tab Flush, so the tab leaves nothing behind). */
    public static void removeSite(Context c, String url) {
        String host = SiteRules.hostOf(url);
        if (host.length() == 0) return;
        List<Entry> all = list(c);
        boolean changed = false;
        for (int i = 0; i < all.size(); i++) {
            String h = SiteRules.hostOf(all.get(i).url);
            if (h.equals(host) || h.endsWith("." + host) || host.endsWith("." + h)) {
                all.remove(i--);
                changed = true;
            }
        }
        if (changed) save(c, all);
    }

    /**
     * What actually belongs in the list: a web page. App links (intent://…) are turned into the
     * page they stand for, and anything that is not http(s) is dropped instead of recorded.
     */
    public static String clean(String url) {
        if (url == null) return null;
        String u = url.trim();
        if (u.length() == 0) return null;
        String low = u.toLowerCase(java.util.Locale.US);
        if (low.startsWith("intent:")) {
            String web = SiteRules.httpsFromIntent(u);
            if (web == null) return null;
            u = web.trim();
            low = u.toLowerCase(java.util.Locale.US);
        }
        if (!low.startsWith("http://") && !low.startsWith("https://")) return null;
        if (u.length() > 2000) u = u.substring(0, 2000);
        return u;
    }

    public static int size(Context c) {
        return list(c).size();
    }

    private static void save(Context c, List<Entry> all) {
        JSONArray arr = new JSONArray();
        try {
            for (Entry e : all) {
                JSONArray row = new JSONArray();
                row.put(e.url);
                row.put(e.title);
                row.put(e.at);
                arr.put(row);
            }
        } catch (Exception ignored) { }
        prefs(c).edit().putString("history", arr.toString()).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("vidgrab", Context.MODE_PRIVATE);
    }

    private History() { }
}



