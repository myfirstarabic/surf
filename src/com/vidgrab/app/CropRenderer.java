package com.vidgrab.app;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Crops the screen capture to one rect before it reaches the encoder: the virtual display renders
 * into an external texture, a shader samples only the crop region, and the result is drawn onto the
 * recorder's surface. No overlay, no scaling of the whole screen: the real pixels are cropped.
 */
public class CropRenderer {

    private static final String VERTEX =
            "attribute vec4 aPos; attribute vec2 aTex; varying vec2 vTex;" +
            "void main(){ gl_Position=aPos; vTex=aTex; }";

    private static final String FRAGMENT =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float; varying vec2 vTex; uniform samplerExternalOES sTex;" +
            "void main(){ gl_FragColor = texture2D(sTex, vTex); }";

    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface window = EGL14.EGL_NO_SURFACE;
    private SurfaceTexture texture;
    private Surface inputSurface;
    private int program;
    private int texId;
    private FloatBuffer verts;
    private FloatBuffer texCoords;
    private volatile boolean running;
    private Thread thread;
    private final int srcW, srcH, dstW, dstH;
    private final RectSpec crop;

    public CropRenderer(Surface output, int srcW, int srcH, int dstW, int dstH, RectSpec crop)
            throws Exception {
        this.srcW = srcW;
        this.srcH = srcH;
        this.dstW = dstW;
        this.dstH = dstH;
        this.crop = crop;
        setupEgl(output);
        setupGl();
    }

    private void setupEgl(Surface output) throws Exception {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (display == EGL14.EGL_NO_DISPLAY) throw new IllegalStateException("مفيش EGL display");
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) {
            throw new IllegalStateException("EGL مش عارف يبدأ");
        }
        int[] attrs = {
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 0,
                EGL14.EGL_STENCIL_SIZE, 0,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                0x3142, 1,   // EGL_RECORDABLE_ANDROID: required for encoder/recorder surfaces
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] n = new int[1];
        if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, n, 0) || n[0] == 0) {
            throw new IllegalStateException("مفيش EGL config");
        }
        int[] ctxAttrs = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttrs, 0);
        if (context == EGL14.EGL_NO_CONTEXT) throw new IllegalStateException("مفيش EGL context");
        int[] surfAttrs = {EGL14.EGL_NONE};
        window = EGL14.eglCreateWindowSurface(display, configs[0], output, surfAttrs, 0);
        if (window == EGL14.EGL_NO_SURFACE) throw new IllegalStateException("مفيش EGL surface");
        if (!EGL14.eglMakeCurrent(display, window, window, context)) {
            throw new IllegalStateException("EGL makeCurrent فشل");
        }
    }

    private void setupGl() {
        program = GLES20.glCreateProgram();
        int vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT);
        GLES20.glAttachShader(program, vs);
        GLES20.glAttachShader(program, fs);
        GLES20.glLinkProgram(program);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] != 1) throw new IllegalStateException("shader link فشل");

        float[] quad = {-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f};
        verts = floats(quad);

        // Crop in normalized texture coordinates; the surface texture is bottom-up.
        float l = crop.left / (float) srcW;
        float t = crop.top / (float) srcH;
        float r = (crop.left + crop.width) / (float) srcW;
        float b = (crop.top + crop.height) / (float) srcH;
        float x0 = l, x1 = r;
        float y0 = 1f - b, y1 = 1f - t;
        texCoords = floats(new float[]{x0, y0, x1, y0, x0, y1, x1, y1});

        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        texId = tex[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        texture = new SurfaceTexture(texId);
        texture.setDefaultBufferSize(srcW, srcH);
        inputSurface = new Surface(texture);
        GLES20.glViewport(0, 0, dstW, dstH);
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] != 1) throw new IllegalStateException("shader compile فشل");
        return s;
    }

    private static FloatBuffer floats(float[] data) {
        FloatBuffer b = ByteBuffer.allocateDirect(data.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(data).position(0);
        return b;
    }

    /** The surface handed to createVirtualDisplay. */
    public Surface getInputSurface() {
        return inputSurface;
    }

    public void start() {
        running = true;
        thread = new Thread(new Runnable() {
            public void run() {
                int aPos = GLES20.glGetAttribLocation(program, "aPos");
                int aTex = GLES20.glGetAttribLocation(program, "aTex");
                while (running) {
                    try {
                        texture.updateTexImage();
                        GLES20.glClearColor(0f, 0f, 0f, 1f);
                        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                        GLES20.glUseProgram(program);
                        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
                        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, verts);
                        GLES20.glEnableVertexAttribArray(aPos);
                        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, texCoords);
                        GLES20.glEnableVertexAttribArray(aTex);
                        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                        EGLExt.eglPresentationTimeANDROID(display, window, texture.getTimestamp());
                        EGL14.eglSwapBuffers(display, window);
                    } catch (Throwable t) {
                        running = false;
                    }
                }
            }
        }, "crop-render");
        thread.start();
    }

    public void stop() {
        running = false;
        try {
            if (thread != null) thread.join(1200);
        } catch (Exception ignored) { }
        thread = null;
        try { if (inputSurface != null) inputSurface.release(); } catch (Exception ignored) { }
        inputSurface = null;
        try { if (texture != null) texture.release(); } catch (Exception ignored) { }
        texture = null;
        try {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT);
            if (window != null && window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window);
            if (context != null && context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            if (display != null && display != EGL14.EGL_NO_DISPLAY) EGL14.eglTerminate(display);
        } catch (Exception ignored) { }
        window = EGL14.EGL_NO_SURFACE;
        context = EGL14.EGL_NO_CONTEXT;
        display = EGL14.EGL_NO_DISPLAY;
    }
}



