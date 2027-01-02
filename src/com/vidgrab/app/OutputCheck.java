package com.vidgrab.app;

import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;

import java.io.File;

/**
 * The app checks its own output before calling it a success: a file the system player cannot open
 * must never be reported as "تم".
 */
public class OutputCheck {

    /** Null when the file is playable; otherwise the concrete reason it is not. */
    public static String problem(File f) {
        if (f == null || !f.exists()) return "الملف مش موجود";
        if (f.length() == 0) return "الملف فاضي";
        byte[] head = MediaGuard.head(f);
        String kind = FileGate.mediaKind(head);
        if (kind.length() == 0) return "الملف مش فيديو (" + MediaGuard.describe(head) + ")";
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            String hasVideo = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO);
            if (!"yes".equals(hasVideo)) return "مفيش مسار فيديو في الملف";
            String dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long d = dur == null ? 0 : Long.parseLong(dur.trim());
            if (d <= 0) return "مدة الفيديو صفر (الملف ما اتقفلش صح)";
            String w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            int wi = w == null ? 0 : Integer.parseInt(w.trim());
            int hi = h == null ? 0 : Integer.parseInt(h.trim());
            // A track with a duration but no samples is still an unplayable file (init-only fMP4).
            String rule = MediaPolicy.check(videoFrames(f), d, wi, hi, f.length(), 0);
            return rule;
        } catch (Exception e) {
            return "الملف مش مقروء كميديا (" + e.getClass().getSimpleName() + ")";
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
    }

    /** Track count straight from the container, for the diagnostic block. */
    public static String tracks(File f) {
        if (f == null || !f.exists()) return "";
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(f.getAbsolutePath());
            int video = 0, audio = 0;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat mf = ex.getTrackFormat(i);
                String mime = mf == null ? "" : String.valueOf(mf.getString("mime"));
                if (mime.startsWith("video/")) video++;
                else if (mime.startsWith("audio/")) audio++;
            }
            return "video=" + video + " audio=" + audio;
        } catch (Exception e) {
            return "tracks unreadable (" + e.getClass().getSimpleName() + ")";
        } finally {
            try { ex.release(); } catch (Exception ignored) { }
        }
    }

    /** One line for the row and the diagnostic: duration, mimes, frames, size. */
    public static String report(File f) {
        if (f == null || !f.exists()) return "الملف مش موجود";
        StringBuilder sb = new StringBuilder();
        sb.append(Naming.prettySize(f.length()));
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            String dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            sb.append(" · مدة ").append(dur == null ? "?" : dur).append("ms");
            sb.append(" · ").append(w == null ? "?" : w).append("×").append(h == null ? "?" : h);
        } catch (Exception e) {
            sb.append(" · مش مقروء");
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
        sb.append(" · ").append(tracks(f));
        return sb.toString();
    }

    /** Frame count for the video track, read straight from the container. */
    public static int videoFrames(File f) {
        if (f == null || !f.exists()) return -1;
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(f.getAbsolutePath());
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat mf = ex.getTrackFormat(i);
                if (mf == null) continue;
                String mime = String.valueOf(mf.getString("mime"));
                if (!mime.startsWith("video/")) continue;
                ex.selectTrack(i);
                int n = 0;
                while (ex.getSampleTime() >= 0) {
                    n++;
                    if (!ex.advance()) break;
                }
                return n;
            }
            return 0;
        } catch (Exception e) {
            return -1;
        } finally {
            try { ex.release(); } catch (Exception ignored) { }
        }
    }

    /** What the first bytes actually are: the one line that tells us what was written. */
    public static String sniff(File f) {
        byte[] head = MediaGuard.head(f);
        String kind = FileGate.mediaKind(head);
        StringBuilder sb = new StringBuilder();
        sb.append(kind.length() == 0 ? "غير معروف" : kind);
        sb.append(" · أول بايتات: ");
        int n = Math.min(12, head.length);
        for (int i = 0; i < n; i++) {
            sb.append(String.format(java.util.Locale.US, "%02X", head[i] & 0xff));
            if (i < n - 1) sb.append(' ');
        }
        if (f != null) sb.append(" · حجم: ").append(f.length()).append(" بايت");
        return sb.toString();
    }
}



