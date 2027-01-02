package com.vidgrab.app;

import java.util.Locale;

/** Where a finished file goes: a visible folder the user can open in any file manager. */
public class SavePlan {

    public static final String VIDEO_DIR = "Movies/Surf";
    public static final String AUDIO_DIR = "Music/Surf";
    public static final String FILE_DIR = "Download/Surf";

    public static final int COLLECTION_VIDEO = 0;
    public static final int COLLECTION_AUDIO = 1;
    public static final int COLLECTION_FILES = 2;

    public static int collectionFor(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (n.endsWith(".mp4") || n.endsWith(".m4v") || n.endsWith(".webm") || n.endsWith(".mkv")
                || n.endsWith(".mov") || n.endsWith(".3gp") || n.endsWith(".ts") || n.endsWith(".flv")
                || n.endsWith(".avi")) {
            return COLLECTION_VIDEO;
        }
        if (n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".aac") || n.endsWith(".ogg")
                || n.endsWith(".wav") || n.endsWith(".opus") || n.endsWith(".flac")) {
            return COLLECTION_AUDIO;
        }
        return COLLECTION_FILES;
    }

    public static String dirFor(String name) {
        int c = collectionFor(name);
        if (c == COLLECTION_VIDEO) return VIDEO_DIR;
        if (c == COLLECTION_AUDIO) return AUDIO_DIR;
        return FILE_DIR;
    }

    /** What the user sees in the app, e.g. Movies/Surf/clip.mp4 */
    public static String visiblePath(String name) {
        return dirFor(name) + "/" + name;
    }

    /** First free name, adding " (1)", " (2)" before the extension. */
    public static String unique(String name, java.util.Set<String> taken) {
        if (taken == null || !taken.contains(name)) return name;
        String base = Naming.stripExt(name);
        String ext = name.substring(base.length());
        for (int i = 1; i < 1000; i++) {
            String candidate = base + " (" + i + ")" + ext;
            if (!taken.contains(candidate)) return candidate;
        }
        return base + " (" + System.currentTimeMillis() + ")" + ext;
    }

    /** A recording is MP4 when the remux worked, otherwise the raw stream keeps its real extension. */
    public static String recordingName(String title, boolean remuxed) {
        String raw = title == null ? "" : title.trim();
        String base = Naming.cleanBase(raw);
        if (base.length() == 0) base = raw.length() == 0 ? "تسجيل" : "تسجيل-" + Naming.stamp();
        if (base.length() > 60) base = base.substring(0, 60);
        return base + (remuxed ? ".mp4" : ".ts");
    }

    public static String savedLine(String path, long size) {
        if (path == null || path.length() == 0) return "اتحفظ";
        return path + (size > 0 ? "  ·  " + Naming.prettySize(size) : "");
    }
}



