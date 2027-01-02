package com.vidgrab.app;

/**
 * Tells an ad redirect apart from a link the user tapped.
 *
 * Rules, in order: a tap always wins (a finger down, or a lift within {@link #TAP_GRACE_MS}), so
 * does a file link (that is a download, not a redirect), a same-site jump, a host the tab already
 * visited (an OAuth return, a short-link target), and a site in compat mode. Everything else that
 * changes the main frame with no user gesture and no tap behind it is an ad redirect.
 *
 * Pure on purpose, so the decision can be tested without a device.
 */
public final class NavGuard {

    /** How long after a real press the navigation still counts as the user's own. */
    public static final long TAP_GRACE_MS = 10000;

    public static boolean isAdJump(boolean mainFrame, boolean hasGesture, boolean pageLoaded,
                                   boolean fingerDown, long msSinceLift, boolean fileLink,
                                   boolean seenHost, String toHost, String fromHost,
                                   boolean compat) {
        if (!mainFrame) return false;
        if (hasGesture) return false;
        if (!pageLoaded) return false;
        if (compat) return false;
        if (fileLink) return false;                       // a download, never an ad
        if (seenHost) return false;                       // this tab has been there already
        if (fingerDown) return false;                     // the user is touching the page
        if (msSinceLift >= 0 && msSinceLift < TAP_GRACE_MS) return false;
        if (toHost == null || toHost.length() == 0) return false;
        if (fromHost == null || fromHost.length() == 0) return false;
        if (sameSite(toHost, fromHost)) return false;
        return true;
    }

    static boolean sameSite(String a, String b) {
        String ba = baseDomain(a);
        return ba.length() > 0 && ba.equals(baseDomain(b));
    }

    public static String baseDomain(String host) {
        if (host == null) return "";
        String[] parts = host.toLowerCase(java.util.Locale.US).split("\\.");
        if (parts.length <= 2) return host.toLowerCase(java.util.Locale.US);
        String tld = parts[parts.length - 1];
        String sld = parts[parts.length - 2];
        if (sld.length() <= 3 && tld.length() <= 3) {
            return parts[parts.length - 3] + "." + sld + "." + tld;
        }
        return sld + "." + tld;
    }

    private NavGuard() { }
}
