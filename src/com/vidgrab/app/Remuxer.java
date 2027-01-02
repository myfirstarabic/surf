package com.vidgrab.app;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.Locale;

/** Remuxes a recorded .ts into .mp4 by copying its H.264/AAC tracks. No re-encoding. */
public class Remuxer {

    public interface Progress {
        void onProgress(int percent);
    }

    public static class Result {
        public boolean ok;
        public String message = "";
        public File out;
    }

    public static Result remux(File in, File out, Progress p) {
        Result res = new Result();
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        try {
            ex.setDataSource(in.getAbsolutePath());
            int videoTrack = -1;
            int audioTrack = -1;
            MediaFormat videoFormat = null;
            MediaFormat audioFormat = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                mime = mime.toLowerCase(Locale.US);
                if (videoTrack < 0 && mime.startsWith("video/")
                        && (mime.contains("avc") || mime.contains("hevc") || mime.contains("h264"))) {
                    videoTrack = i;
                    videoFormat = f;
                } else if (audioTrack < 0 && mime.startsWith("audio/")
                        && (mime.contains("mp4a") || mime.contains("aac"))) {
                    audioTrack = i;
                    audioFormat = f;
                }
            }
            if (videoTrack < 0 && audioTrack < 0) {
                res.message = "الملف مش فيه تراك H.264/AAC ينفع يتحوّل";
                return res;
            }
            // Live TS timestamps often start far from zero. Rebase both tracks to the same
            // origin so the MP4 starts at 0:00 and keeps A/V sync.
            long offset = firstPts(ex, videoTrack, audioTrack);

            mux = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int vOut = videoTrack >= 0 ? mux.addTrack(videoFormat) : -1;
            int aOut = audioTrack >= 0 ? mux.addTrack(audioFormat) : -1;
            mux.start();

            long totalBytes = in.length();
            ByteBuffer buf = ByteBuffer.allocate(1 << 20);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

            copyTrack(ex, videoTrack, vOut, mux, buf, info, totalBytes, p, 0,
                    videoTrack >= 0 && audioTrack >= 0 ? 90 : 100, offset);
            if (audioTrack >= 0) {
                copyTrack(ex, audioTrack, aOut, mux, buf, info, totalBytes, p,
                        videoTrack >= 0 ? 90 : 0, 100, offset);
            }

            mux.stop();
            res.ok = true;
            res.out = out;
            if (p != null) p.onProgress(100);
            return res;
        } catch (Exception e) {
            res.ok = false;
            res.message = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            if (out.exists()) out.delete();
            return res;
        } finally {
            try { ex.release(); } catch (Exception ignored) { }
            try { if (mux != null) mux.release(); } catch (Exception ignored) { }
        }
    }

    /** Earliest presentation timestamp across the tracks we keep, or 0 when unknown. */
    private static long firstPts(MediaExtractor ex, int videoTrack, int audioTrack) {
        long best = Long.MAX_VALUE;
        int[] tracks = new int[] { videoTrack, audioTrack };
        for (int t : tracks) {
            if (t < 0) continue;
            try {
                ex.selectTrack(t);
                ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                long ts = ex.getSampleTime();
                if (ts >= 0 && ts < best) best = ts;
                ex.unselectTrack(t);
            } catch (Exception ignored) { }
        }
        return best == Long.MAX_VALUE ? 0 : best;
    }

    private static long copyTrack(MediaExtractor ex, int track, int outTrack, MediaMuxer mux,
                                  ByteBuffer buf, MediaCodec.BufferInfo info, long total,
                                  Progress p, int fromPct, int toPct, long offset) {
        if (track < 0 || outTrack < 0) return 0;
        ex.selectTrack(track);
        long copied = 0;
        while (true) {
            int size = ex.readSampleData(buf, 0);
            if (size < 0) break;
            info.offset = 0;
            info.size = size;
            long pts = ex.getSampleTime() - offset;
            info.presentationTimeUs = pts < 0 ? 0 : pts;
            info.flags = ex.getSampleFlags();
            mux.writeSampleData(outTrack, buf, info);
            copied += size;
            ex.advance();
            if (p != null && total > 0) {
                int pct = fromPct + (int) ((toPct - fromPct) * Math.min(1.0, copied / (double) total));
                p.onProgress(Math.min(toPct, pct));
            }
        }
        ex.unselectTrack(track);
        return copied;
    }
}



