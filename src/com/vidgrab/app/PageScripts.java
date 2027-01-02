package com.vidgrab.app;

/**
 * Which of our page scripts have reported in on the current page. Shown as a small dot over the
 * browser and quoted in diagnostics, so "the menu did not appear" can be told apart from "the page
 * script never ran".
 */
public final class PageScripts {

    private static final java.util.LinkedHashMap<String, Long> SEEN =
            new java.util.LinkedHashMap<String, Long>();

    public static synchronized void mark(String name) {
        if (name == null) return;
        SEEN.put(name, System.currentTimeMillis());
    }

    public static synchronized void clear() {
        SEEN.clear();
    }

    public static synchronized boolean seen(String name) {
        return name != null && SEEN.containsKey(name);
    }

    public static synchronized String summary() {
        if (SEEN.isEmpty()) return "سكريبتات الصفحة: ولا واحد رد";
        StringBuilder sb = new StringBuilder("سكريبتات الصفحة:");
        for (String k : SEEN.keySet()) sb.append(" ").append(k);
        return sb.toString();
    }

    private PageScripts() { }
}



