package com.vidgrab.app;

import java.util.Locale;

/**
 * What to do with a window a page asked for (target=_blank, window.open).
 *
 * A page that opens a file in a new window is asking for a download, not a tab: those keep going
 * through the normal download path. Everything else becomes a tab, and a request that came from a
 * tap takes the user to it the way Chrome does.
 *
 * Pure on purpose, so the decision can be tested without a device.
 */
public final class NewWindow {

    /** Extensions that mean "a file", not "a page": these go to the download path. */
    private static final String[] FILE_EXT = {
            "pdf", "zip", "rar", "7z", "tar", "gz", "tgz", "apk", "exe", "msi", "dmg", "iso",
            "doc", "docx", "xls", "xlsx", "ppt", "pptx", "epub", "txt", "csv", "srt", "vtt",
            "jpg", "jpeg", "png", "gif", "webp", "svg", "heic", "ttf", "otf", "woff", "woff2"
    };

    /** True when a new-window request is really a file: it must stay a download, never a tab. */
    public static boolean isFileLink(String url) {
        if (url == null) return false;
        String low = url.toLowerCase(Locale.US);
        if (low.startsWith("blob:") || low.startsWith("data:")) return true;
        int kind = M3u8.kindOf(url);
        if (kind == M3u8.KIND_FILE || kind == M3u8.KIND_HLS || kind == M3u8.KIND_DASH) return true;
        String name = Naming.fromUrl(url);
        if (name == null) name = "";
        String base = name.toLowerCase(Locale.US);
        for (String ext : FILE_EXT) {
            if (base.endsWith("." + ext)) return true;
        }
        return false;
    }

    /** What to do with a window the page asked for. */
    public static final int DROP = 0;
    public static final int BACKGROUND = 1;
    public static final int FOREGROUND = 2;
    public static final int DOWNLOAD = 3;

    /**
     * A file link is a download. A window nobody pressed for is an ad popup, whatever the WebView
     * says about gestures. A window that follows a real press opens: in front when it is the link
     * that was pressed (or the same site), behind the page otherwise, so a legitimate button that
     * opens another site still works without stealing the screen.
     */
    public static int decide(String url, boolean realPress, boolean sameSite, boolean matchesTap,
                             boolean fileLink) {
        if (fileLink) return DOWNLOAD;
        if (!realPress) return DROP;
        if (sameSite || matchesTap) return FOREGROUND;
        return BACKGROUND;
    }

    private NewWindow() { }
}
