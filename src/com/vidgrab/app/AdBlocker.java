package com.vidgrab.app;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Ad/tracker blocker backed by assets compiled from EasyList + EasyPrivacy. */
public class AdBlocker {

    private static final String HOSTS_ASSET = "block_hosts.bin";
    private static final String ALLOW_ASSET = "allow_hosts.txt";
    private static final String EXTRA_ASSET = "block_extra.txt";

    private static AdBlocker inst;

    public static synchronized AdBlocker get(Context c) {
        if (inst == null) inst = new AdBlocker(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;
    private final BlockList list = new BlockList();
    private volatile boolean loaded;

    private AdBlocker(Context c) {
        this.ctx = c;
    }

    public synchronized void ensureLoaded() {
        if (loaded) return;
        try {
            list.setHashes(readAll(ctx.getAssets().open(HOSTS_ASSET)));
        } catch (Throwable ignored) { }
        try {
            String txt = new String(readAll(ctx.getAssets().open(ALLOW_ASSET)), "UTF-8");
            for (String line : txt.split("\n")) list.addAllow(line);
        } catch (Throwable ignored) { }
        try {
            String txt = new String(readAll(ctx.getAssets().open(EXTRA_ASSET)), "UTF-8");
            for (String line : txt.split("\n")) list.addBlocked(line);
        } catch (Throwable ignored) { }
        loaded = true;
    }

    /** Told on every page load so the site's own requests are never blocked. */
    public void setPageHost(String host) {
        ensureLoaded();
        list.setPageHost(host);
    }

    public String pageSite() {
        return list.pageSite();
    }

    private int blockedFirstParty;

    public boolean shouldBlock(String url) {
        ensureLoaded();
        return list.shouldBlock(url);
    }

    /** Blocked requests that belonged to the page's own site: must stay zero. */
    public int blockedFirstParty() {
        return blockedFirstParty;
    }

    public boolean shouldBlockCounted(String url) {
        boolean block = shouldBlock(url);
        if (block) {
            String host = Naming.hostOf(url == null ? "" : url.toLowerCase(java.util.Locale.US));
            if (list.isFirstParty(host)) blockedFirstParty++;
        }
        return block;
    }

    static byte[] readAll(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(1 << 16);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally {
            try { in.close(); } catch (Exception ignored) { }
        }
    }

    /** CSS that collapses common ad slots so the page does not keep empty gaps. */
    public static final String COSMETIC_CSS =
            "[id^=\"google_ads\"],[id*=\"div-gpt-ad\"],[id*=\"taboola\"],[id*=\"outbrain\"],"
            + "[class*=\"adsbygoogle\"],[class*=\"ad-slot\"],[class*=\"adslot\"],"
            + "[class*=\"advertisement\"],[data-ad-slot],[data-ad-client],"
            + "iframe[src*=\"doubleclick.net\"],iframe[src*=\"googlesyndication.com\"],"
            + "iframe[src*=\"adservice\"],ins.adsbygoogle"
            + "{display:none!important;height:0!important;min-height:0!important;margin:0!important;padding:0!important;}";
}



