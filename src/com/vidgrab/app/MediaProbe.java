package com.vidgrab.app;

import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;

import java.util.Map;

/** Everything we can learn about a candidate stream before downloading it. */
public class MediaProbe {
    public String url = "";
    public int kind = M3u8.KIND_FILE;
    public long durationMs = -1;
    public long sizeBytes = -1;
    public boolean sizeEstimated;
    public int width;
    public int height;
    public int segments;
    public long bandwidth;
    public Bitmap thumb;
    public String error = "";
    public boolean probed;
    public boolean live;

    public boolean hasSize() {
        return sizeBytes > 0;
    }

    public String metaLine() {
        StringBuilder sb = new StringBuilder();
        if (durationMs > 0) sb.append(Naming.prettyDuration(durationMs));
        if (sizeBytes > 0) {
            if (sb.length() > 0) sb.append(" · ");
            if (sizeEstimated) sb.append("~");
            sb.append(Naming.prettySize(sizeBytes));
        }
        if (width > 0 && height > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(width).append("×").append(height);
        }
        if (segments > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(segments).append(" مقطع");
        }
        if (live) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("بث حي");
        }
        if (sb.length() == 0) sb.append(kind == M3u8.KIND_HLS ? "بث مقسم" : "ملف فيديو");
        return sb.toString();
    }

    public static MediaProbe probe(String url, int kind, Map<String, String> headers) {
        MediaProbe p = new MediaProbe();
        p.url = url;
        p.kind = kind;
        try {
            if (kind == M3u8.KIND_HLS) {
                M3u8 master = HlsDownloader.load(url, headers);
                M3u8 media = master;
                if (master.master && !master.variants.isEmpty()) {
                    M3u8.Variant best = master.variants.get(0);
                    p.bandwidth = best.bandwidth;
                    p.width = best.width;
                    p.height = best.height;
                    try {
                        media = HlsDownloader.load(best.url, headers);
                    } catch (Exception ignored) { }
                }
                p.segments = media.segments.size();
                p.live = media.isLive();
                if (media.totalDuration > 0) p.durationMs = (long) (media.totalDuration * 1000);
                if (p.bandwidth > 0 && p.durationMs > 0) {
                    p.sizeBytes = (long) (p.bandwidth / 8.0 * (p.durationMs / 1000.0));
                    p.sizeEstimated = true;
                }
            } else {
                Http.Head h = Http.head(url, headers);
                if (h.length > 0) p.sizeBytes = h.length;
            }
        } catch (Throwable t) {
            p.error = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        }

        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(url, headers);
            String d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) {
                try {
                    long v = Long.parseLong(d.trim());
                    if (v > 0 && p.durationMs <= 0) p.durationMs = v;
                } catch (NumberFormatException ignored) { }
            }
            if (p.width <= 0) {
                p.width = intMeta(mmr, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                p.height = intMeta(mmr, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            }
            Bitmap frame = null;
            try {
                frame = mmr.getFrameAtTime(1000000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            } catch (Throwable ignored) { }
            if (frame == null) {
                try { frame = mmr.getFrameAtTime(0); } catch (Throwable ignored) { }
            }
            p.thumb = scale(frame, 320);
        } catch (Throwable ignored) {
        } finally {
            try { mmr.release(); } catch (Throwable ignored) { }
        }
        p.probed = true;
        return p;
    }

    static int intMeta(MediaMetadataRetriever mmr, int key) {
        try {
            String v = mmr.extractMetadata(key);
            if (v == null) return 0;
            return Integer.parseInt(v.trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    static Bitmap scale(Bitmap src, int maxWidth) {
        if (src == null) return null;
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= 0 || h <= 0) return null;
        if (w <= maxWidth) return src;
        int nh = Math.max(1, (int) (h * (maxWidth / (float) w)));
        Bitmap out = Bitmap.createScaledBitmap(src, maxWidth, nh, true);
        if (out != src) src.recycle();
        return out;
    }
}



