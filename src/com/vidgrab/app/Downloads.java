package com.vidgrab.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** In-memory download list, persisted to SharedPreferences, with change listeners. */
public class Downloads {
    private static final int KEEP = 60;
    private static Downloads inst;

    public static synchronized Downloads get(Context c) {
        if (inst == null) inst = new Downloads(c.getApplicationContext());
        return inst;
    }

    private final List<DownloadRecord> items = new ArrayList<DownloadRecord>();
    private final List<Runnable> listeners = new ArrayList<Runnable>();
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private long nextId = 1;

    private Downloads(Context c) {
        prefs = c.getSharedPreferences("vidgrab", Context.MODE_PRIVATE);
        load();
    }

    private void load() {
        try {
            JSONArray arr = new JSONArray(prefs.getString("downloads", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                DownloadRecord r = DownloadRecord.fromJson(arr.getJSONObject(i));
                if (r.url == null || r.url.length() == 0) continue;
                items.add(r);
                if (r.id >= nextId) nextId = r.id + 1;
            }
        } catch (Exception ignored) { }
    }

    private void save() {
        JSONArray arr = new JSONArray();
        int kept = 0;
        for (DownloadRecord r : items) {
            if (kept >= KEEP) break;
            arr.put(r.toJson());
            kept++;
        }
        prefs.edit().putString("downloads", arr.toString()).apply();
    }

    public synchronized List<DownloadRecord> all() {
        return new ArrayList<DownloadRecord>(items);
    }

    public synchronized DownloadRecord byId(long id) {
        for (DownloadRecord r : items) if (r.id == id) return r;
        return null;
    }

    public synchronized DownloadRecord add(DownloadRecord r) {
        if (r.id == 0) r.id = nextId++;
        items.add(0, r);
        save();
        fire();
        return r;
    }

    /** Forget every download record. Files on disk are left alone. */
    public synchronized void clear() {
        items.clear();
        save();
        fire();
    }

    public synchronized void remove(long id) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id == id) {
                items.remove(i);
                break;
            }
        }
        save();
        fire();
    }

    /** State changed: persist and refresh the UI. */
    public synchronized void changed() {
        save();
        fire();
    }

    /** Progress tick: refresh the UI only. */
    public void tick() {
        fire();
    }

    public synchronized DownloadRecord nextQueued() {
        for (DownloadRecord r : items) if (r.state == DownloadRecord.QUEUED) return r;
        return null;
    }

    public synchronized int activeCount() {
        int n = 0;
        for (DownloadRecord r : items) if (r.isActive()) n++;
        return n;
    }

    public synchronized boolean has(long id) {
        return byId(id) != null;
    }

    public void addListener(Runnable r) {
        synchronized (listeners) {
            if (!listeners.contains(r)) listeners.add(r);
        }
    }

    public void removeListener(Runnable r) {
        synchronized (listeners) {
            listeners.remove(r);
        }
    }

    private void fire() {
        final List<Runnable> copy;
        synchronized (listeners) {
            copy = new ArrayList<Runnable>(listeners);
        }
        if (copy.isEmpty()) return;
        main.post(new Runnable() {
            public void run() {
                for (Runnable r : copy) {
                    try { r.run(); } catch (Throwable ignored) { }
                }
            }
        });
    }
}



