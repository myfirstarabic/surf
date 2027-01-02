package com.vidgrab.app;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.nio.ByteBuffer;

/**
 * Dependency-free self-test: encodes synthetic YUV frames with explicit timestamps into MediaMuxer.
 * No GL, no projection. If this passes, the muxer and PTS handling are fine and the break is above.
 */
public class MuxerSelfTest {

    public static final int W = 320;
    public static final int H = 240;
    public static final int FPS = 30;
    public static final int SECONDS = 2;

    /** Null when a playable file came out; otherwise the concrete reason. */
    public static String run(File out) {
        if (out.exists()) out.delete();
        MediaCodec codec = null;
        MediaMuxer muxer = null;
        try {
            MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", W, H);
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, 1_500_000);
            fmt.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
            fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            codec = MediaCodec.createEncoderByType("video/avc");
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();

            muxer = new MediaMuxer(out.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int track = -1;
            boolean muxStarted = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int frames = FPS * SECONDS;
            int written = 0;
            long frameUs = 1_000_000L / FPS;

            for (int i = 0; i < frames; i++) {
                int inIdx = codec.dequeueInputBuffer(10000);
                if (inIdx >= 0) {
                    ByteBuffer in = codec.getInputBuffer(inIdx);
                    if (in != null) {
                        in.clear();
                        byte[] yuv = frame(i);
                        in.put(yuv, 0, Math.min(yuv.length, in.remaining()));
                        codec.queueInputBuffer(inIdx, 0, Math.min(yuv.length, in.capacity()),
                                i * frameUs, 0);
                    }
                }
                while (true) {
                    int outIdx = codec.dequeueOutputBuffer(info, 0);
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break;
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = muxer.addTrack(codec.getOutputFormat());
                        muxer.start();
                        muxStarted = true;
                        continue;
                    }
                    if (outIdx < 0) continue;
                    if (muxStarted && info.size > 0) {
                        ByteBuffer buf = codec.getOutputBuffer(outIdx);
                        if (buf != null) {
                            buf.position(info.offset);
                            buf.limit(info.offset + info.size);
                            muxer.writeSampleData(track, buf, info);
                            written++;
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                }
            }
            // drain
            int inIdx = codec.dequeueInputBuffer(10000);
            if (inIdx >= 0) {
                codec.queueInputBuffer(inIdx, 0, 0, frames * frameUs,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            }
            for (int guard = 0; guard < 200; guard++) {
                int outIdx = codec.dequeueOutputBuffer(info, 10000);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (track < 0) {
                        track = muxer.addTrack(codec.getOutputFormat());
                        muxer.start();
                        muxStarted = true;
                    }
                    continue;
                }
                if (outIdx < 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                    continue;
                }
                if (muxStarted && info.size > 0) {
                    ByteBuffer buf = codec.getOutputBuffer(outIdx);
                    if (buf != null) {
                        buf.position(info.offset);
                        buf.limit(info.offset + info.size);
                        muxer.writeSampleData(track, buf, info);
                        written++;
                    }
                }
                codec.releaseOutputBuffer(outIdx, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            if (!muxStarted) return "المشفر ما طلّعش فورمات ولا مقطع";
            if (written == 0) return "مفيش أي فريم اتكتب في الملف";
            try {
                muxer.stop();
            } catch (Exception e) {
                return "muxer.stop(): " + e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : ": " + e.getMessage());
            }
            muxer.release();
            muxer = null;
            codec.stop();
            codec.release();
            codec = null;
            String bad = OutputCheck.problem(out);
            if (bad != null) {
                return "الملف طلع مش سليم: " + bad + " · " + OutputCheck.sniff(out)
                        + " · فريمات مكتوبة: " + written;
            }
            return null;
        } catch (Throwable t) {
            return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage());
        } finally {
            try { if (muxer != null) muxer.release(); } catch (Exception ignored) { }
            try { if (codec != null) { codec.stop(); codec.release(); } } catch (Exception ignored) { }
        }
    }

    /** A moving gradient in YUV420 planar, so frames actually differ. */
    static byte[] frame(int i) {
        int size = W * H * 3 / 2;
        byte[] yuv = new byte[size];
        int shift = (i * 4) % W;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int v = ((x + shift) * 255 / W + y) % 256;
                yuv[y * W + x] = (byte) (16 + v * 219 / 255);
            }
        }
        for (int c = 0; c < W * H / 4; c++) {
            yuv[W * H + c] = (byte) 128;
            yuv[W * H + W * H / 4 + c] = (byte) (128 + (i % 40));
        }
        return yuv;
    }
}



