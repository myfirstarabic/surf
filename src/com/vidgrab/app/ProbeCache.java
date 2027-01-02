package com.vidgrab.app;

import java.util.LinkedHashMap;
import java.util.Map;

/** Keeps probe results (thumbnail, duration, size) so reopening the sheet is instant. */
public class ProbeCache {
    private static final int MAX = 60;
    private static final Map<String, MediaProbe> map = new LinkedHashMap<String, MediaProbe>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, MediaProbe> eldest) {
            return size() > MAX;
        }
    };

    public static synchronized MediaProbe get(String url) {
        return map.get(url);
    }

    public static synchronized void put(String url, MediaProbe p) {
        if (url != null && p != null) map.put(url, p);
    }

    public static synchronized void clear() {
        map.clear();
    }
}



