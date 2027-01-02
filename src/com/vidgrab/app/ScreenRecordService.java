package com.vidgrab.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;

/**
 * Records the screen with MediaProjection. Video is always captured; audio is the app's own playback
 * when Android allows it, otherwise the microphone if the user asked for it, otherwise silence -
 * and the state is always reported.
 */
public class ScreenRecordService extends Service {

    public static final String CHANNEL = "screen";
    public static final int NOTIF_ID = 4501;

    public static final int AUDIO_SILENT = ScreenPlan.AUDIO_SILENT;
    public static final int AUDIO_APP = ScreenPlan.AUDIO_APP;
    public static final int AUDIO_MIC = ScreenPlan.AUDIO_MIC;
    public static final int AUDIO_SILENT_BLOCKED = ScreenPlan.AUDIO_SILENT_BLOCKED;
    public static final int AUDIO_SILENT_FAILED = ScreenPlan.AUDIO_SILENT_FAILED;

    public static volatile boolean recording;
    public static volatile long startedAtMs;
    public static volatile long bytes;
    public static volatile int audioState = AUDIO_SILENT;
    public static volatile String qualityLine = "";
    public static volatile long capBytes;

    private MediaProjection projection;
    private VirtualDisplay display;
    private MediaCodec videoEncoder;
    private volatile boolean videoEos;
    private MediaCodec audioEncoder;
    private AudioRecord audioRecord;
    private MediaMuxer muxer;
    private File outFile;
    private Thread videoThread;
    private Thread audioThread;
    private final Object muxLock = new Object();
    private boolean muxStarted;
    private int videoTrack = -1;
    private int audioTrack = -1;
    private int expectedTracks = 1;
    private volatile int videoBuffers, audioBuffers;
    // Counters and guards adapted from the reference implementation.
    private static final long WAIT_AUDIO_MS = 2500;
    private static final long PENDING_MAX_BYTES = 8L * 1024 * 1024;
    private long baseUs = -1;
    private long firstAudioPts = -1;
    private final long[] lastPts = new long[2];
    private int vEncoded, vWritten, aWritten, pendingDropped;
    private long pendingBytes;
    private long videoReadyAt;
    private volatile boolean audioExpected;
    private volatile String vdState = "—";
    private volatile boolean capturedVisible = true;
    private final PtsNormalizer normalizer = new PtsNormalizer(PENDING_MAX_BYTES);
    private final java.util.ArrayList<Pending> pendingSamples = new java.util.ArrayList<Pending>();

    private static class Pending {
        boolean audio;
        byte[] data;
        long ptsUs;
        int flags;
    }
    private volatile long videoFormatAt, audioFormatAt;
    private volatile String audioNote = "";
    private volatile String publishNote = "";
    private volatile String stopNote = "";
    private final StringBuilder events = new StringBuilder();
    private volatile boolean stopRequested;
    private volatile boolean capReached;
    private volatile int framesWritten;
    private volatile String step = "بداية";
    private volatile String recorderError = "";
    private volatile boolean projectionStopped;
    private volatile String recorderEvent = "";
    private volatile long stopAtMs;
    private CropRenderer cropRenderer;
    private volatile String cropNote = "";
    private volatile RectSpec cropRect;
    private volatile String displayInfo = "";
    private volatile long firstFrameAt;
    private volatile String projectionStopReason = "";
    private int width;
    private int height;
    private int bitrate;
    private final Handler ui = new Handler(Looper.getMainLooper());

    public static void stop(Context c) {
        try {
            Intent i = new Intent(c, ScreenRecordService.class);
            i.setAction("stop");
            c.startService(i);
        } catch (Exception ignored) { }
    }

    public static void begin(Context c, Intent consent, int audioMode) {
        Intent i = new Intent(c, ScreenRecordService.class);
        i.setAction("start");
        i.putExtra("consent", consent);
        i.putExtra("audio", audioMode);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "تسجيل الشاشة",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForegroundCompat(buildNotification(0));
        if (intent != null && "stop".equals(intent.getAction())) {
            stopRequested = true;
            return START_NOT_STICKY;
        }
        if (intent != null && "start".equals(intent.getAction()) && !recording) {
            Intent consent = intent.getParcelableExtra("consent");
            int audioMode = intent.getIntExtra("audio", Settings.AUDIO_APP);
            start(consent, audioMode);
        }
        return START_NOT_STICKY;
    }

    private void start(Intent consent, int audioMode) {
        step = "consent";
        if (consent == null) {
            notifyDone(false, "مفيش موافقة على تسجيل الشاشة");
            stopSelf();
            return;
        }
        try {
            MediaProjectionManager mgr =
                    (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            if (mgr == null) throw new IllegalStateException("الجهاز مش بيدعم تسجيل الشاشة");
            step = "projection";
            projection = mgr.getMediaProjection(android.app.Activity.RESULT_OK, consent);
            if (projection == null) throw new IllegalStateException("الموافقة انتهت، اطلبها من جديد");
        } catch (Exception e) {
            notifyDone(false, "مش قادر أبدأ تسجيل الشاشة: " + shortReason(e));
            failRow("مش قادر أبدأ تسجيل الشاشة: " + shortReason(e) + " [" + step + "]");
            stopSelf();
            return;
        }

        int targetHeight = Settings.recHeight(this);
        capBytes = Settings.sizeCapMb(this) * 1024L * 1024L;
        int[] real = realScreenSize();
        int[] size = ScreenPlan.size(real[0], real[1], targetHeight);
        width = size[0];
        height = size[1];
        bitrate = ScreenPlan.bitrateFor(height);
        qualityLine = ScreenPlan.describe(width, height, bitrate);

        outFile = new File(getCacheDir(), "screen_" + System.currentTimeMillis() + ".mp4");
        try {
            muxer = new MediaMuxer(outFile.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        } catch (Exception e) {
            notifyDone(false, "مش قادر أفتح ملف التسجيل: " + shortReason(e));
            stopSelf();
            return;
        }

        audioState = AUDIO_SILENT;
        // MediaCodec + input Surface + MediaMuxer: the path the device proved with self-test 2.
        try {
            step = "codec";
            startCodecPath(audioMode);
            step = "started";
        } catch (Exception e) {
            recorderError = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            notifyDone(false, "مش قادر أبدأ التسجيل: " + recorderError + " [" + step + "]");
            failRow("مش قادر أبدأ التسجيل: " + recorderError + " [" + step + "]");
            releaseAll();
            stopSelf();
            return;
        }

        recording = true;
        startedAtMs = System.currentTimeMillis();
        try { RecordTileService.refresh(this); } catch (Throwable ignored) { }
        PendingRecording.begin(this, startedAtMs, outFile.getAbsolutePath(),
                width, height, audioMode);
        bytes = 0;
        stopRequested = false;
        ui.post(update);
    }

    /** Level that matches the frame size, so players accept the stream. */
    static int avcLevel(int w, int h) {
        long mb = (long) Math.ceil(w / 16.0) * (long) Math.ceil(h / 16.0);
        if (mb <= 1620) return android.media.MediaCodecInfo.CodecProfileLevel.AVCLevel31;
        if (mb <= 3600) return android.media.MediaCodecInfo.CodecProfileLevel.AVCLevel32;
        if (mb <= 8192) return android.media.MediaCodecInfo.CodecProfileLevel.AVCLevel4;
        return android.media.MediaCodecInfo.CodecProfileLevel.AVCLevel42;
    }

    /** Real screen size: currentWindowMetrics on 30+, getRealMetrics below. */
    private int[] realScreenSize() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowManager wm =
                        (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
                if (wm != null) {
                    android.graphics.Rect r = wm.getCurrentWindowMetrics().getBounds();
                    if (r.width() > 0 && r.height() > 0) return new int[]{r.width(), r.height()};
                }
            }
        } catch (Exception ignored) { }
        try {
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            android.view.WindowManager wm =
                    (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm != null && wm.getDefaultDisplay() != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
                if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                    return new int[]{dm.widthPixels, dm.heightPixels};
                }
            }
        } catch (Exception ignored) { }
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    /** MediaCodec encoder + input surface, audio, and the virtual display. */
    /** Largest supported encoder size not bigger than the requested one, kept even. */
    static int[] supportedSize(int w, int h) {
        int cw = w, ch = h;
        while (cw >= 320 && ch >= 240) {
            try {
                android.media.MediaCodecList list =
                        new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS);
                for (android.media.MediaCodecInfo ci : list.getCodecInfos()) {
                    if (!ci.isEncoder()) continue;
                    for (String t : ci.getSupportedTypes()) {
                        if (!t.equalsIgnoreCase("video/avc")) continue;
                        android.media.MediaCodecInfo.VideoCapabilities vc =
                                ci.getCapabilitiesForType(t).getVideoCapabilities();
                        if (vc != null && vc.isSizeSupported(cw, ch)) {
                            return new int[]{cw - cw % 2, ch - ch % 2};
                        }
                    }
                }
            } catch (Exception ignored) { }
            cw -= cw % 2 == 0 ? 16 : 1;
            ch -= ch % 2 == 0 ? 16 : 1;
            cw -= cw % 2;
            ch -= ch % 2;
        }
        return new int[]{w - w % 2, h - h % 2};
    }

    /** The region to record: the page's own video rect, else the saved manual rect, else null. */
    private RectSpec chooseCrop() {
        int[] real = realScreenSize();
        RectSpec fromPage = VideoRect.toScreen(real[0], real[1]);
        if (fromPage != null && fromPage.usable()) return fromPage;
        RectSpec saved = RectSpec.parse(Settings.savedRect(this), real[0], real[1]);
        if (saved != null && saved.usable()) return saved;
        return null;
    }

    /** MediaCodec encoder + input surface, audio, and the virtual display. */
    private void startCodecPath(int audioMode) throws Exception {
        MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", width, height);
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE, ScreenPlan.fps());
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        // A static screen must not produce a zero-frame file.
        try {
            fmt.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100000L);
        } catch (Throwable ignored) { }
        try {
            fmt.setInteger(MediaFormat.KEY_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
            fmt.setInteger(MediaFormat.KEY_LEVEL, avcLevel(width, height));
        } catch (Exception ignored) { }
        videoEncoder = MediaCodec.createEncoderByType("video/avc");
        videoEncoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        Surface input = videoEncoder.createInputSurface();
        videoEncoder.start();

        Surface target = input;
        if (cropRect != null) {
            try {
                cropRenderer = new CropRenderer(input, width, height,
                        cropRect.width, cropRect.height, cropRect);
                cropRenderer.start();
                target = cropRenderer.getInputSurface();
                cropNote = "منطقة الفيديو فقط · " + cropRect.describe();
            } catch (Throwable t) {
                cropRenderer = null;
                cropNote = "القص مش متاح (" + t.getClass().getSimpleName() + ") — الشاشة كاملة";
            }
        } else {
            cropNote = "الشاشة كاملة — مفيش منطقة محددة";
        }

        expectedTracks = 1;
        // Proof build: video only, no audio track. An expected audio track that never delivers is
        // the leading hypothesis for a muxer that never starts, so it is not part of this path.
        if (!Settings.videoOnlyRecording(this)) {
        if (audioMode == Settings.AUDIO_MIC) {
            // The reference (and the review) capture playback only, never the microphone.
            audioState = AUDIO_SILENT;
            audioNote = "المايك مش مستخدم — صوت التشغيل بس";
        } else if (audioMode == Settings.AUDIO_APP) {
            if (startAppAudio()) {
                audioState = AUDIO_APP;
                expectedTracks = 2;
                audioExpected = true;
            } else {
                audioState = AUDIO_SILENT_FAILED;
            }
        } else {
            audioState = AUDIO_SILENT;
        }
        } else {
            audioState = AUDIO_SILENT;
            audioNote = "فيديو بس — من غير مسار صوت";
        }

        // Android 14+ requires the callback before the display exists.
        try {
            projection.registerCallback(new android.media.projection.MediaProjection.Callback() {
                @Override
                public void onStop() {
                    projectionStopped = true;
                    projectionStopReason = "الكابشر وقف فورًا بعد ما بدأ (onStop) — أندرويد رفض الجلسة";
                    note("projection.onStop");
                    stopRequested = true;
                }

                @Override
                public void onCapturedContentResize(int w, int h) {
                    note("resize " + w + "×" + h);
                }

                @Override
                public void onCapturedContentVisibilityChanged(boolean visible) {
                    capturedVisible = visible;
                    note("visible=" + visible);
                }
            }, new android.os.Handler(android.os.Looper.getMainLooper()));
        } catch (Exception ignored) { }

        try {
            display = projection.createVirtualDisplay("vidgrab-screen", width, height,
                    getResources().getDisplayMetrics().densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
                            | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC, target,
                    new android.hardware.display.VirtualDisplay.Callback() {
                        @Override
                        public void onPaused() {
                            vdState = "paused";
                            note("display.onPaused");
                        }

                        @Override
                        public void onResumed() {
                            vdState = "resumed";
                            note("display.onResumed");
                        }

                        @Override
                        public void onStopped() {
                            vdState = "stopped";
                            note("display.onStopped");
                        }
                    }, new android.os.Handler(android.os.Looper.getMainLooper()));
        } catch (Throwable t) {
            display = projection.createVirtualDisplay("vidgrab-screen", width, height,
                    getResources().getDisplayMetrics().densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
                            | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC, target, null, null);
        }
        if (display == null) {
            throw new IllegalStateException("createVirtualDisplay رجّع null (مقاس "
                    + width + "×" + height + "، AUTO_MIRROR)");
        }
        try {
            displayInfo = "display=" + (display.getDisplay() == null ? "?"
                    : display.getDisplay().getDisplayId() + "/" + display.getDisplay().getName())
                    + " " + width + "×" + height;
        } catch (Throwable ignored) { }

        videoThread = new Thread(new Runnable() {
            public void run() {
                drainVideo();
            }
        }, "screen-video");
        videoThread.start();
    }

    private void drainVideo() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try {
            while (!videoEos) {
                int idx = videoEncoder.dequeueOutputBuffer(info, 10000);
                if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) continue;
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    videoFormatAt = System.currentTimeMillis();
                    synchronized (muxLock) {
                        videoTrack = muxer.addTrack(videoEncoder.getOutputFormat());
                        videoReadyAt = System.currentTimeMillis();
                        note("فورمات الفيديو بعد " + (videoReadyAt - startedAtMs) + "ms");
                        startMuxIfReady();
                        // If the audio format never arrives, no further codec event is guaranteed,
                        // so the audio timeout would never be evaluated: re-check independently.
                        ui.postDelayed(new Runnable() {
                            public void run() {
                                synchronized (muxLock) {
                                    if (!muxStarted && videoTrack >= 0) {
                                        note("مهلة الصوت انتهت — إعادة فحص بدء المكسّر");
                                        startMuxIfReady();
                                    }
                                }
                            }
                        }, WAIT_AUDIO_MS + 100);
                    }
                    continue;
                }
                if (idx < 0) continue;
                ByteBuffer buf = videoEncoder.getOutputBuffer(idx);
                if (buf != null && info.size > 0) {
                    buf.position(info.offset);
                    buf.limit(info.offset + info.size);
                    submit(false, buf, info);
                }
                videoEncoder.releaseOutputBuffer(idx, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    videoEos = true;
                    break;
                }
                checkLimits();
            }
        } catch (Exception e) {
            notifyDone(false, "التسجيل وقف: " + shortReason(e));
            stopRequested = true;
        }
    }

    private synchronized void note(String what) {
        if (events.length() > 400) return;
        events.append(what).append(" · ");
    }

    /** The counters the outside review asked for, on one line. */
    private String audioStateLine() {
        try {
            if (audioRecord == null) return "AudioRecord: مفيش";
            return "AudioRecord state=" + audioRecord.getState();
        } catch (Throwable t) {
            return "AudioRecord: ?";
        }
    }

    private String counters() {
        long now = System.currentTimeMillis();
        return "فيديو مُرمَّز " + vEncoded + " / مكتوب " + vWritten
                + " · صوت مُرمَّز " + audioBuffers + " / مكتوب " + aWritten
                + " · طابور مسقط " + pendingDropped + " · شاشة " + vdState
                + " · مرئية " + capturedVisible
                + " · تتبع الفيديو " + (videoTrack >= 0 ? "جاهز" : "مفيش")
                + (videoFormatAt > 0 ? " بعد " + (videoFormatAt - startedAtMs) + "ms" : "")
                + " · مكسر " + (muxStarted ? "شغال" : "مش بدأ")
                + (audioNote.length() > 0 ? " · " + audioNote : "")
                + " · " + audioStateLine()
                + (events.length() > 0 ? " · " + events : "");
    }

    private void checkLimits() {
        if (capBytes > 0 && bytes >= capBytes && !capReached) {
            capReached = true;
            stopRequested = true;
        }
    }

    private void startMuxIfReady() {
        if (muxStarted || videoTrack < 0) return;
        boolean audioOk = !audioExpected || audioTrack >= 0;
        boolean timedOut = videoReadyAt > 0
                && System.currentTimeMillis() - videoReadyAt > WAIT_AUDIO_MS;
        if (!audioOk && !timedOut) return;
        if (!audioOk) {
            note("صوت مالوش فورمات في " + WAIT_AUDIO_MS + "ms → فيديو بس");
            audioExpected = false;
            audioState = AUDIO_SILENT_FAILED;
        }
        startMuxNow();
    }

    /** Samples that arrived before the muxer was ready, capped so a stall cannot eat memory. */
    private void submit(boolean audio, ByteBuffer b, MediaCodec.BufferInfo src) {
        b.position(src.offset);
        b.limit(src.offset + src.size);
        synchronized (muxLock) {
            if (!audio) {
                vEncoded++;
                videoBuffers++;
            } else {
                if (!audioExpected || audioTrack < 0) return;
                audioBuffers++;
            }
            PtsNormalizer.Sample s = normalizer.accept(audio, src.presentationTimeUs,
                    src.size, src.flags);
            if (s == null) return;
            if (!muxStarted) {
                // queued: keep a copy of the bytes until the muxer can take them
                if (s.ptsUs == 0 && s.size == 0) return;
                byte[] copy = new byte[src.size];
                b.get(copy);
                Pending p = new Pending();
                p.audio = audio;
                p.data = copy;
                p.ptsUs = s.ptsUs;
                p.flags = s.flags;
                pendingSamples.add(p);
                return;
            }
            writeLocked(audio, b, src.size, s.ptsUs, s.flags);
        }
    }

    /** Writes one sample with a normalised timestamp. Called with the mux lock held. */
    private void writeLocked(boolean audio, ByteBuffer b, int size, long ptsUs, int flags) {
        try {
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            bi.set(b.position(), size, ptsUs, flags);
            muxer.writeSampleData(audio ? audioTrack : videoTrack, b, bi);
            if (audio) aWritten++; else vWritten++;
            bytes += size;
            framesWritten = vWritten;
            step = "frames";
        } catch (Throwable ignored) { }
    }

    private void startMuxNow() {
        if (muxStarted || videoTrack < 0) return;
        try {
            muxer.start();
            muxStarted = true;
            normalizer.muxStarted();
            note("مكسر بدأ · طابور " + pendingSamples.size());
            for (Pending p : pendingSamples) {
                writeLocked(p.audio, ByteBuffer.wrap(p.data), p.data.length, p.ptsUs, p.flags);
            }
            pendingSamples.clear();
            normalizer.takePending();
        } catch (Exception e) {
            notifyDone(false, "الماكسّر مش عارف يبدأ: " + shortReason(e) + " [" + step + "]");
            stopRequested = true;
        }
    }

    /** Android 10+: capture the app's own playback when the playing app allows it. */
    private boolean startAppAudio() {
        if (Build.VERSION.SDK_INT < 29) return false;
        try {
            AudioPlaybackCaptureConfiguration cfg =
                    new AudioPlaybackCaptureConfiguration.Builder(projection)
                            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME)
                            .build();
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(44100)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                    .build();
            int min = AudioRecord.getMinBufferSize(44100, AudioFormat.CHANNEL_IN_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT);
            audioRecord = new AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(Math.max(min * 2, 16384))
                    .setAudioPlaybackCaptureConfig(cfg)
                    .build();
            if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) return false;
            audioEncoder = MediaCodec.createEncoderByType("audio/mp4a-latm");
            MediaFormat af = MediaFormat.createAudioFormat("audio/mp4a-latm", 44100, 2);
            af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            af.setInteger(MediaFormat.KEY_BIT_RATE, 128000);
            audioEncoder.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            audioEncoder.start();
            audioRecord.startRecording();
            startAudioPump();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean startMicAudio() {
        try {
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(44100)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build();
            int min = AudioRecord.getMinBufferSize(44100, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            audioRecord = new AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(Math.max(min * 2, 16384))
                    .build();
            if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) return false;
            audioEncoder = MediaCodec.createEncoderByType("audio/mp4a-latm");
            MediaFormat af = MediaFormat.createAudioFormat("audio/mp4a-latm", 44100, 1);
            af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            af.setInteger(MediaFormat.KEY_BIT_RATE, 96000);
            audioEncoder.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            audioEncoder.start();
            audioRecord.startRecording();
            startAudioPump();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void startAudioPump() {
        audioThread = new Thread(new Runnable() {
            public void run() {
                pumpAudio();
            }
        }, "screen-audio");
        audioThread.start();
    }

    private void pumpAudio() {
        byte[] buf = new byte[8192];
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try {
            while (!stopRequested) {
                int read = audioRecord.read(buf, 0, buf.length);
                if (read <= 0) continue;
                int inIdx = audioEncoder.dequeueInputBuffer(10000);
                if (inIdx >= 0) {
                    ByteBuffer in = audioEncoder.getInputBuffer(inIdx);
                    if (in != null) {
                        in.clear();
                        in.put(buf, 0, read);
                        audioEncoder.queueInputBuffer(inIdx, 0, read,
                                System.nanoTime() / 1000, 0);
                    }
                }
                while (true) {
                    int outIdx = audioEncoder.dequeueOutputBuffer(info, 0);
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break;
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        synchronized (muxLock) {
                            audioTrack = muxer.addTrack(audioEncoder.getOutputFormat());
                            startMuxIfReady();
                        }
                        continue;
                    }
                    if (outIdx < 0) continue;
                    ByteBuffer out = audioEncoder.getOutputBuffer(outIdx);
                    if (out != null && info.size > 0) {
                        out.position(info.offset);
                        out.limit(info.offset + info.size);
                        submit(true, out, info);
                    }
                    audioEncoder.releaseOutputBuffer(outIdx, false);
                    checkLimits();
                }
            }
        } catch (Exception e) {
            audioNote = "تعذر التقاط صوت التطبيق: " + shortReason(e);
            note("audio-pump-error:" + e.getClass().getSimpleName());
        }
    }

    private final Runnable update = new Runnable() {
        public void run() {
            if (!recording) return;
            if (outFile != null) bytes = outFile.length();
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                try {
                    nm.notify(NOTIF_ID, buildNotification(System.currentTimeMillis() - startedAtMs));
                } catch (Exception ignored) { }
            }
            // Watchdog: a recorder that writes nothing in 3 s is not going to recover.
            long elapsedNow = System.currentTimeMillis() - startedAtMs;
            if (!stopRequested && outFile != null && elapsedNow > 3000 && outFile.length() < 2000) {
                recorderError = "الكابشر مش بيوصل أي فريم (الملف " + outFile.length()
                        + " بايت بعد " + (elapsedNow / 1000) + " ثانية). "
                        + "لو في شاشة الموافقة اخترت تطبيق واحد بس، اختار «الشاشة بالكامل». "
                        + displayInfo;
                stopRequested = true;
            }
            if (stopRequested) {
                finish();
                return;
            }
            ui.postDelayed(this, 1000);
        }
    };

    /** Every stop path ends in exactly one row, even if something inside throws. */
    /** A failure before recording starts still has to be visible in the list. */
    private void failRow(String reason) {
        try {
            DownloadRecord bad = new DownloadRecord();
            bad.kind = M3u8.KIND_FILE;
            bad.state = DownloadRecord.ERROR;
            bad.fileName = "تسجيل شاشة";
            bad.error = reason;
            bad.diagStatus = "step: " + step;
            Downloads.get(this).add(bad);
        } catch (Throwable ignored) { }
        try { PendingRecording.clear(this); } catch (Throwable ignored) { }
    }

    private void finish() {
        try {
            finishInner();
        } catch (Throwable t) {
            try {
                if (PendingRecording.exists(this)) PendingRecording.reconcile(this);
            } catch (Throwable ignored) { }
            try {
                DownloadRecord bad = new DownloadRecord();
                bad.kind = M3u8.KIND_FILE;
                bad.state = DownloadRecord.ERROR;
                bad.fileName = "تسجيل شاشة";
                bad.error = "التسجيل اتوقف بخطأ: " + t.getClass().getSimpleName()
                        + (t.getMessage() == null ? "" : ": " + t.getMessage());
                Downloads.get(this).add(bad);
            } catch (Throwable ignored) { }
            try { stopForegroundCompat(); } catch (Throwable ignored) { }
            try { stopSelf(); } catch (Throwable ignored) { }
        }
    }

    private void finishInner() {
        recording = false;
        try { RecordTileService.refresh(this); } catch (Throwable ignored) { }
        ui.removeCallbacks(update);
        stopAtMs = System.currentTimeMillis();
        // Codec path teardown: stop the producer, end the video stream, drain it, then close the muxer.
        try {
            if (display != null) {
                display.release();
                display = null;
            }
        } catch (Throwable ignored) { }
        try {
            if (cropRenderer != null) cropRenderer.stop();
        } catch (Throwable ignored) { }
        cropRenderer = null;
        try {
            if (videoEncoder != null) videoEncoder.signalEndOfInputStream();
        } catch (Throwable ignored) { }
        try {
            if (videoThread != null) videoThread.join(5000);
        } catch (Throwable ignored) { }
        try {
            if (audioRecord != null) audioRecord.stop();
        } catch (Throwable ignored) { }
        try {
            if (audioThread != null) audioThread.join(1500);
        } catch (Throwable ignored) { }
        synchronized (muxLock) {
            if (muxStarted) {
                try {
                    muxer.stop();
                } catch (Exception e) {
                    recorderError = recorderError.length() > 0 ? recorderError
                            : "الماكسّر وقف بخطأ: " + shortReason(e);
                }
            }
        }
        try {
            if (projection != null) projection.stop();
        } catch (Exception ignored) { }
        releaseAll();

        long elapsed = System.currentTimeMillis() - startedAtMs;
        boolean ok = outFile != null && outFile.exists() && outFile.length() > 0;
        stopNote = "ملف مؤقت: " + (outFile == null ? "مفيش" : outFile.getAbsolutePath())
                + (outFile == null ? "" : (outFile.exists() ? " موجود " + outFile.length() + " بايت"
                        : " مش موجود"));
        String reason = null;
        String sniff = outFile == null ? "" : OutputCheck.sniff(outFile);
        String tracks = outFile == null ? "" : OutputCheck.tracks(outFile);
        if (!ok) reason = "مفيش بيانات اتسجلت";
        else if (capReached) reason = "وصل سقف الحجم (" + Settings.sizeCapMb(this) + " ميجا)";
        if (ok) {
            String bad = OutputCheck.problem(outFile);
            if (bad != null) {
                ok = false;
                if (recorderError.length() > 0) {
                    reason = recorderError + (recorderEvent.length() > 0 ? " · " + recorderEvent : "")
                            + (cropRect != null ? " · القص كان شغال (" + cropRect.describe() + ")" : "")
                            + " · مدة المحاولة: " + (elapsed / 1000) + "ث";
                } else if (projectionStopped && elapsed < 3000) {
                    reason = projectionStopReason;
                } else {
                    reason = bad + " · وقفنا عند: " + step + " (" + width + "×" + height + ")";
                }
                outFile.delete();
            }
        }
        if (ok) {
            // Never call a file done before the system itself can read it back.
            String bad = OutputCheck.problem(outFile);
            if (bad != null) {
                ok = false;
                reason = bad + " · " + tracks;
                outFile.delete();
            }
        }
        String path = null;
        String name = null;
        if (ok) {
            name = SavePlan.recordingName("تسجيل شاشة " + Naming.stamp(), true);
            final long lenAtStop = outFile.length();
            Publish.Saved saved = Publish.save(this, outFile, name);
            if (saved.ok) {
                path = saved.path;
                name = new File(saved.path).getName();
                // Verify the copy the user will open through its own handle (MediaStore has no File).
                String bad = Publish.verify(this, saved, lenAtStop);
                if (bad != null) {
                    ok = false;
                    reason = "النسخة المنشورة مش سليمة: " + bad
                            + " · الملف وقت الوقف " + lenAtStop + " بايت"
                            + " · المنشور " + saved.size + " بايت"
                            + " · " + counters();
                } else {
                    publishNote = "الملف وقت الوقف " + lenAtStop + " بايت · المنشور "
                            + saved.size + " بايت";
                }
                outFile.delete();
            } else {
                ok = false;
                reason = "مش اتخزن: " + saved.error;
            }
        }
        if (ok) {
            DownloadRecord rec = new DownloadRecord();
            rec.kind = M3u8.KIND_FILE;
            rec.state = DownloadRecord.DONE;
            rec.fileName = name;
            rec.path = path == null ? "" : FileShareProvider.uriFor(new File(path)).toString();
            rec.localPath = path;
            rec.total = new File(path).length();
            rec.note = "تسجيل شاشة · " + Naming.prettyDuration(elapsed) + " · "
                    + ScreenPlan.audioLabel(audioState) + (capReached ? " · وصل السقف" : "")
                    + " · " + cropNote
                    + " · " + OutputCheck.report(path == null ? null : new File(path))
                    + (publishNote.length() > 0 ? " · " + publishNote : "")
                    + " · " + counters();
            Downloads.get(this).add(rec);
        } else {
            DownloadRecord bad = new DownloadRecord();
            bad.kind = M3u8.KIND_FILE;
            bad.state = DownloadRecord.ERROR;
            bad.fileName = "تسجيل شاشة";
            bad.error = reason;
            bad.diagStatus = sniff + " · step: " + step + " · " + counters()
                    + " · " + stopNote;
            bad.diagHeaders = tracks;
            bad.diagSource = "output";
            Downloads.get(this).add(bad);
        }
        PendingRecording.clear(this);
        notifyDone(ok, ok
                ? Naming.prettyDuration(elapsed) + " · " + ScreenPlan.audioLabel(audioState)
                        + (capReached ? " · وقف عند سقف الحجم" : "")
                : (reason == null ? "فشل" : reason));
        stopForegroundCompat();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        try {
            if (PendingRecording.exists(this)) PendingRecording.reconcile(this);
        } catch (Throwable ignored) { }
        super.onDestroy();
    }

    private void releaseAll() {
        try {
            if (audioRecord != null) {
                audioRecord.stop();
                audioRecord.release();
            }
        } catch (Exception ignored) { }
        audioRecord = null;
        try { if (audioEncoder != null) { audioEncoder.stop(); audioEncoder.release(); } }
        catch (Exception ignored) { }
        audioEncoder = null;
        try { if (videoEncoder != null) { videoEncoder.stop(); videoEncoder.release(); } }
        catch (Exception ignored) { }
        videoEncoder = null;
        display = null;
        projection = null;
    }

    private Notification buildNotification(long elapsedMs) {
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        nb.setSmallIcon(R.drawable.ic_record);
        nb.setContentTitle("بيسجل الشاشة");
        String bps = "";
        if (elapsedMs > 1500 && bytes > 0) {
            bps = String.format(java.util.Locale.US, " · %.1f Mbps",
                    (bytes * 8.0 / 1000000.0) / (elapsedMs / 1000.0));
        }
        String cap = capBytes > 0 ? " · من " + Naming.prettySize(capBytes) : "";
        String text = Naming.prettyDuration(elapsedMs) + " · " + Naming.prettySize(bytes)
                + bps + " · " + ScreenPlan.audioLabel(audioState) + cap;
        nb.setContentText(text);
        nb.setStyle(new Notification.BigTextStyle().bigText(text));
        nb.setOngoing(true);
        nb.setOnlyAlertOnce(true);
        Intent stop = new Intent(this, ScreenRecordService.class);
        stop.setAction("stop");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getService(this, 2, stop, flags);
        nb.addAction(new Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel, "إيقاف", pi).build());
        return nb.build();
    }

    private void notifyDone(boolean ok, String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        try {
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
            b.setSmallIcon(ok ? R.drawable.ic_check : R.drawable.ic_close);
            b.setContentTitle(ok ? "تسجيل الشاشة اتحفظ" : "تسجيل الشاشة فشل");
            b.setContentText(text);
            b.setStyle(new Notification.BigTextStyle().bigText(text));
            b.setAutoCancel(true);
            nm.notify(NOTIF_ID + 1, b.build());
        } catch (Exception ignored) { }
    }

    private void startForegroundCompat(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            try { startForeground(NOTIF_ID, n); } catch (Exception ignored) { }
        }
    }

    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
        } catch (Exception ignored) { }
    }

    private static String shortReason(Exception e) {
        String m = e.getMessage();
        if (m == null || m.length() == 0) return e.getClass().getSimpleName();
        return m.length() > 110 ? m.substring(0, 110) : m;
    }
}



