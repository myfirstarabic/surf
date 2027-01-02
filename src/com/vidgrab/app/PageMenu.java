package com.vidgrab.app;

/**
 * What a long press landed on. One rule, used by every path that opens the page menu, so the
 * sheet can never mix the two: a press inside a link is a link press, even when an <img> sits
 * inside that anchor (a Google goto link is exactly that).
 *
 * Pure on purpose, so the classification can be tested without a device.
 */
public final class PageMenu {

    public static final int NONE = 0;
    public static final int LINK = 1;
    public static final int IMAGE = 2;

    public static int kind(String tag, String href, String src) {
        boolean hasLink = href != null && href.length() > 0;
        if (hasLink) return LINK;
        boolean isImg = "img".equals(tag) && src != null && src.length() > 0;
        return isImg ? IMAGE : NONE;
    }

    private PageMenu() { }
}
