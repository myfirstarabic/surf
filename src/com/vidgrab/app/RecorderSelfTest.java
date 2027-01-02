package com.vidgrab.app;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.SystemClock;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Proves the GL -> encoder -> muxer path without the screen projection: a moving colour pattern is
 * rendered into a MediaCodec input surface for a few seconds, encoded to H.264, muxed to MP4 and
 * validated.
 *
 * This used to go through MediaRecorder. On the user's device that path accepted 90/90 swaps and
 * still reported no data at stop(), so the test now uses the same MediaCodec + MediaMuxer path that
 * the (passing) YUV self-test already proves on that hardware.
 */
public class RecorderSelfTest {

    public static final int SECONDS = 3;
    public static final int FPS = 30;

    /** Null when the self-test produced a playable file; otherwise the concrete reason. */
    public static String run(Context c, File out, int w, int h) {
        if (out.exists()) out.delete();
        MediaCodec codec = null;
        MediaMuxer muxer = null;
        EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface window = EGL14.EGL_NO_SURFACE;
        Surface input = null;
        String codecName = "?";
        int swapsOk = 0, swapsFailed = 0, framesWritten = 0;
        try {
            MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", w, h);
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000);
            fmt.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
            fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            try {
                fmt.setInteger(MediaFormat.KEY_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
            } catch (Exception ignored) { }
            codec = MediaCodec.createEncoderByType("video/avc");
            codecName = codec.getName();
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            input = codec.createInputSurface();
            codec.start();

            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (display == EGL14.EGL_NO_DISPLAY) return "مفيش EGL display";
            int[] ver = new int[2];
            EGL14.eglInitialize(display, ver, 0, ver, 1);
            int[] attrs = {
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    0x3142, 1,   // EGL_RECORDABLE_ANDROID
                    EGL14.EGL_NONE
            };
            EGLConfig[] cfgs = new EGLConfig[1];
            int[] n = new int[1];
            EGL14.eglChooseConfig(display, attrs, 0, cfgs, 0, 1, n, 0);
            if (n[0] == 0) return "مفيش EGL config (codec " + codecName + ")";
            context = EGL14.eglCreateContext(display, cfgs[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            window = EGL14.eglCreateWindowSurface(display, cfgs[0], input,
                    new int[]{EGL14.EGL_NONE}, 0);
            if (window == EGL14.EGL_NO_SURFACE) {
                return "مفيش EGL surface (eglGetError=0x"
                        + Integer.toHexString(EGL14.eglGetError()) + ")";
            }
            if (!EGL14.eglMakeCurrent(display, window, window, context)) {
                return "EGL makeCurrent فشل (eglGetError=0x"
                        + Integer.toHexString(EGL14.eglGetError()) + ")";
            }

            int prog = GLES20.glCreateProgram();
            int vs = shader(GLES20.GL_VERTEX_SHADER,
                    "attribute vec2 aPos; varying vec2 v; void main(){ v=aPos*0.5+0.5;"
                            + " gl_Position=vec4(aPos,0.0,1.0); }");
            int fs = shader(GLES20.GL_FRAGMENT_SHADER,
                    "precision mediump float; varying vec2 v; uniform float t;"
                            + " void main(){ gl_FragColor=vec4(fract(v.x+t), fract(v.y+t*0.5),"
                            + " 0.5+0.5*sin(t*6.0), 1.0); }");
            GLES20.glAttachShader(prog, vs);
            GLES20.glAttachShader(prog, fs);
            GLES20.glLinkProgram(prog);
            int[] linked = new int[1];
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0);
            if (linked[0] != 1) return "shader link فشل";

            float[] quad = {-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f};
            FloatBuffer buf = ByteBuffer.allocateDirect(quad.length * 4)
                    .order(ByteOrder.nativeOrder()).asFloatBuffer();
            buf.put(quad).position(0);
            int aPos = GLES20.glGetAttribLocation(prog, "aPos");
            int tLoc = GLES20.glGetUniformLocation(prog, "t");
            GLES20.glViewport(0, 0, w, h);

            // Real-time pacing: an encoder surface drops everything when 90 frames arrive in 5 ms.
            long frameNs = 1_000_000_000L / FPS;
            long frameMs = 1000L / FPS;
            int frames = SECONDS * FPS;
            long t0 = SystemClock.elapsedRealtime();
            for (int i = 0; i < frames; i++) {
                GLES20.glClearColor(0f, 0f, 0f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                GLES20.glUseProgram(prog);
                GLES20.glUniform1f(tLoc, i / (float) FPS);
                GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, buf);
                GLES20.glEnableVertexAttribArray(aPos);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                EGLExt.eglPresentationTimeANDROID(display, window, i * frameNs);
                if (!EGL14.eglSwapBuffers(display, window)) swapsFailed++;
                else swapsOk++;
                long due = t0 + (i + 1) * frameMs;
                long wait = due - SystemClock.elapsedRealtime();
                if (wait > 0) {
                    try { Thread.sleep(wait); } catch (InterruptedException ignored) { }
                }
            }
            if (swapsOk == 0) {
                return "مفيش swap نجح (eglGetError=0x"
                        + Integer.toHexString(EGL14.eglGetError()) + ")";
            }
            GLES20.glFinish();
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(display, window);
            window = EGL14.EGL_NO_SURFACE;

            codec.signalEndOfInputStream();
            muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int track = -1;
            boolean muxStarted = false;
            long deadline = SystemClock.elapsedRealtime() + 8000;
            while (SystemClock.elapsedRealtime() < deadline) {
                int idx = codec.dequeueOutputBuffer(info, 500);
                if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) continue;
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxStarted = true;
                    continue;
                }
                if (idx < 0) continue;
                ByteBuffer ob = codec.getOutputBuffer(idx);
                if (ob != null && info.size > 0 && muxStarted) {
                    ob.position(info.offset);
                    ob.limit(info.offset + info.size);
                    muxer.writeSampleData(track, ob, info);
                    framesWritten++;
                }
                codec.releaseOutputBuffer(idx, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            if (!muxStarted) {
                return "الإنكودر مطلعش أي تتبع (codec " + codecName + " · swap " + swapsOk + ")";
            }
            muxer.stop();
            muxer.release();
            muxer = null;
            codec.stop();
            codec.release();
            codec = null;

            if (framesWritten == 0) {
                return "الإنكودر مكتبش ولا فريم (codec " + codecName + " · swap " + swapsOk + ")";
            }
            String bad = OutputCheck.problem(out);
            if (bad != null) {
                return "الاختبار طلع ملف مش سليم: " + bad + " · " + OutputCheck.sniff(out)
                        + " · swap " + swapsOk + " · فريمز " + framesWritten;
            }
            return null;
        } catch (Throwable t) {
            return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage())
                    + " · swap " + swapsOk + "/" + swapsFailed + " · فريمز " + framesWritten
                    + " · codec " + codecName;
        } finally {
            try { if (codec != null) { codec.stop(); codec.release(); } } catch (Exception ignored) { }
            try { if (muxer != null) { muxer.stop(); muxer.release(); } } catch (Exception ignored) { }
            try { if (input != null) input.release(); } catch (Exception ignored) { }
            try {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT);
                if (window != null && window != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(display, window);
                }
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                if (display != EGL14.EGL_NO_DISPLAY) EGL14.eglTerminate(display);
            } catch (Exception ignored) { }
        }
    }

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        return s;
    }
}



