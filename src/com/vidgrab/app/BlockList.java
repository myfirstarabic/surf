package com.vidgrab.app;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Pure-Java matcher for the compiled ad/tracker host list. */
public class BlockList {

    private int[] hashes = new int[0];
    private final Set<String> allow = new HashSet<String>();

    /** Loads the 4-byte big-endian FNV-1a hashes of blocked hostnames. */
    public void setHashes(byte[] raw) {
        if (raw == null) return;
        int n = raw.length / 4;
        int[] arr = new int[n];
        for (int i = 0; i < n; i++) {
            int o = i * 4;
            arr[i] = ((raw[o] & 0xff) << 24) | ((raw[o + 1] & 0xff) << 16)
                    | ((raw[o + 2] & 0xff) << 8) | (raw[o + 3] & 0xff);
        }
        Arrays.sort(arr);
        hashes = arr;
    }

    private final Set<String> extraBlocked = new HashSet<String>();

    /** Extra hosts blocked regardless of the compiled table. */
    public void addBlocked(String host) {
        if (host == null) return;
        String h = host.trim().toLowerCase(Locale.US);
        if (h.length() > 3) extraBlocked.add(h);
    }

    public int extraCount() {
        return extraBlocked.size();
    }

    public void addAllow(String host) {
        if (host == null) return;
        String h = host.trim().toLowerCase(Locale.US);
        if (h.length() > 2) allow.add(h);
    }

    public int size() {
        return hashes.length;
    }

    public int allowSize() {
        return allow.size();
    }

    /** The page's own site: it is always first party, whatever the lists say. */
    private String pageSite = "";

    /** Allow the current page's registrable domain and every subdomain of it. */
    public void setPageHost(String host) {
        pageSite = registrable(host);
    }

    public String pageSite() {
        return pageSite;
    }

    /** Best-effort eTLD+1: last two labels, with a few common multi-part suffixes handled. */
    public static String registrable(String host) {
        if (host == null) return "";
        String h = host.trim().toLowerCase(Locale.US);
        if (h.startsWith("www.")) h = h.substring(4);
        if (h.length() == 0) return "";
        String[] p = h.split("\\.");
        if (p.length < 2) return h;
        String last2 = p[p.length - 2] + "." + p[p.length - 1];
        String[] twoPart = {"co.uk", "org.uk", "ac.uk", "com.au", "co.jp", "com.br", "co.in",
                "com.tr", "com.eg", "net.au", "co.za", "com.sa", "co.nz"};
        for (String t : twoPart) {
            if (last2.equals(t) && p.length >= 3) {
                return p[p.length - 3] + "." + last2;
            }
        }
        return last2;
    }

    /** True when the host belongs to the page's own site. */
    public boolean isFirstParty(String host) {
        if (pageSite.length() == 0 || host == null || host.length() == 0) return false;
        String h = host.toLowerCase(Locale.US);
        if (h.startsWith("www.")) h = h.substring(4);
        return h.equals(pageSite) || h.endsWith("." + pageSite);
    }

    /** Never blocks media (manifests, segments, files) or allow-listed hosts. */
    public boolean shouldBlock(String url) {
        if (url == null || url.length() < 8) return false;
        String low = url.toLowerCase(Locale.US);
        if (!low.startsWith("http://") && !low.startsWith("https://")) return false;
        if (M3u8.kindOf(low) != M3u8.KIND_OTHER) return false;
        if (low.contains(".m3u8") || low.contains(".m4s") || low.contains(".mpd")
                || low.contains("mime=video") || low.contains("mime%3dvideo")) return false;
        String host = Naming.hostOf(low);
        if (host.length() == 0) return false;
        if (host.startsWith("www.")) host = host.substring(4);
        if (host.length() < 4) return false;
        if (isFirstParty(host)) return false;
        if (isAllowed(host)) return false;
        return isBlocked(host);
    }

    public boolean isAllowed(String host) {
        String h = host;
        while (true) {
            if (allow.contains(h)) return true;
            int dot = h.indexOf('.');
            if (dot < 0) return false;
            h = h.substring(dot + 1);
            if (h.indexOf('.') < 0) return allow.contains(h);
        }
    }

    public boolean isBlocked(String host) {
        String h = host;
        while (true) {
            if (extraBlocked.contains(h)) return true;
            if (Arrays.binarySearch(hashes, fnv1a(h)) >= 0) return true;
            int dot = h.indexOf('.');
            if (dot < 0) return false;
            h = h.substring(dot + 1);
            if (h.indexOf('.') < 0) return false;
        }
    }

    public static int fnv1a(String s) {
        int h = 0x811c9dc5;
        for (int i = 0; i < s.length(); i++) {
            h ^= (s.charAt(i) & 0xff);
            h *= 0x01000193;
        }
        return h;
    }
}



