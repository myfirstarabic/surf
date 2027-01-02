package com.vidgrab.app;

import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * A small floating control that sits over other apps (including Chrome): tap to start recording,
 * tap again to stop. It shows the elapsed time. Draggable, and its position is remembered.
 */
public class BubbleService extends Service {

    private static volatile boolean running;
    private WindowManager wm;
    private TextView bubble;
    private WindowManager.LayoutParams lp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private static final int SIZE_DP = 56;
    private static final int DRAG_DP = 8;
    private static final int EDGE_DP = 8;
    private long downAt;
    private float downX, downY;
    private int startX, startY;
    private boolean dragged;

    private int[] screenSize() {
        int w = 1080, h = 1920;
        try {
            android.util.DisplayMetrics m = new android.util.DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(m);
            w = m.widthPixels;
            h = m.heightPixels;
        } catch (Throwable ignored) { }
        return new int[]{w, h};
    }

    private int clampX(int x, int screenW) {
        int size = Ui.dp(this, SIZE_DP);
        int min = -Ui.dp(this, 4);
        int max = screenW - size + Ui.dp(this, 4);
        return Math.max(min, Math.min(max, x));
    }

    private int clampY(int y, int screenH) {
        int size = Ui.dp(this, SIZE_DP);
        int min = Ui.dp(this, 24);
        int max = Math.max(min, screenH - size - Ui.dp(this, 48));
        return Math.max(min, Math.min(max, y));
    }

    /** Snap to the nearest side and remember where it landed. */
    private void snapToEdge() {
        try {
            int[] screen = screenSize();
            int size = Ui.dp(this, SIZE_DP);
            int edge = Ui.dp(this, EDGE_DP);
            int targetX = (lp.x + size / 2 < screen[0] / 2) ? edge : screen[0] - size - edge;
            int targetY = clampY(lp.y, screen[1]);
            animateTo(targetX, targetY);
        } catch (Throwable ignored) {
            Settings.setBubblePos(this, lp.x, lp.y);
        }
    }

    private void animateTo(final int toX, final int toY) {
        final int fromX = lp.x, fromY = lp.y;
        final long dur = 160;
        final long t0 = System.currentTimeMillis();
        final Runnable step = new Runnable() {
            public void run() {
                float p = Math.min(1f, (System.currentTimeMillis() - t0) / (float) dur);
                float ease = p * p * (3 - 2 * p);
                lp.x = fromX + Math.round((toX - fromX) * ease);
                lp.y = fromY + Math.round((toY - fromY) * ease);
                try { if (bubble != null && wm != null) wm.updateViewLayout(bubble, lp); }
                catch (Exception ignored) { }
                if (p < 1f) ui.postDelayed(this, 16);
                else Settings.setBubblePos(BubbleService.this, lp.x, lp.y);
            }
        };
        ui.post(step);
    }

    public static boolean running() {
        return running;
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    public static volatile String lastError = "";
    private static volatile String lastReason = "لسه ما بدأش";
    private static volatile long lastAddAt, lastRemoveAt;

    /** Why the bubble is (or is not) on screen, for the diagnostic screen. */
    public static String status() {
        return "البابل: " + (running ? "شغال" : "واقف") + " · " + lastReason
                + (lastAddAt > 0 ? " · آخر إضافة قبل " + Naming.prettyDuration(
                        Math.max(0, System.currentTimeMillis() - lastAddAt)) : "")
                + (lastRemoveAt > 0 ? " · آخر إزالة قبل " + Naming.prettyDuration(
                        Math.max(0, System.currentTimeMillis() - lastRemoveAt)) : "")
                + (lastError.length() > 0 ? " · خطأ: " + lastError : "");
    }

    private void log(String why) {
        lastReason = why;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        T.load(this);
        running = true;
        try {
            startForegroundCompat();
        } catch (Throwable e) {
            lastError = "foreground: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
        }
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        bubble = new TextView(this);
        bubble.setText("⏺");
        bubble.setTextSize(20);
        bubble.setTextColor(0xFFFFFFFF);
        bubble.setGravity(Gravity.CENTER);
        bubble.setBackground(Ui.roundStroke(0xFF0B0F14, 0xFF38BDF8, 28, this));

        lp = new WindowManager.LayoutParams(
                Ui.dp(this, SIZE_DP), Ui.dp(this, SIZE_DP),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams
                        .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
        } catch (Throwable ignored) { }
        lp.gravity = Gravity.TOP | Gravity.START;
        int[] screen = screenSize();
        lp.x = clampX(Settings.bubbleX(this), screen[0]);
        lp.y = clampY(Settings.bubbleY(this), screen[1]);

        bubble.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downAt = System.currentTimeMillis();
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = lp.x;
                        startY = lp.y;
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - downX;
                        float dy = e.getRawY() - downY;
                        int thresh = Ui.dp(BubbleService.this, DRAG_DP);
                        if (!dragged && (Math.abs(dx) > thresh || Math.abs(dy) > thresh)) {
                            dragged = true;
                        }
                        if (!dragged) return true;
                        int[] screen = screenSize();
                        lp.x = clampX(startX + (int) dx, screen[0]);
                        lp.y = clampY(startY + (int) dy, screen[1]);
                        try { wm.updateViewLayout(bubble, lp); } catch (Exception ignored) { }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        boolean tap = !dragged && System.currentTimeMillis() - downAt < 500;
                        snapToEdge();
                        if (tap) toggle();
                        return true;
                    }
                }
                return false;
            }
        });
        try {
            if (wm == null) throw new IllegalStateException("no window manager");
            addBubble("أول تشغيل");
        } catch (Throwable e) {
            lastError = "addView: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            running = false;
            stopSelf();
            return;
        }
        ui.post(tick);
        ui.post(watch);
    }

    private static final String CH = "bubble";

    private void startForegroundCompat() {
        android.app.Notification.Builder nb;
        if (Build.VERSION.SDK_INT >= 26) {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel(
                        CH, "البابل العائم", android.app.NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            nb = new android.app.Notification.Builder(this, CH);
        } else {
            nb = new android.app.Notification.Builder(this);
        }
        nb.setContentTitle("Surf")
                .setContentText("زر الحرق والتابات شغالين")
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setOngoing(true);
        startForeground(4242, nb.build());
    }

    /** Puts the view back if the system (or a fullscreen page) took it away. */
    private void addBubble(String why) {
        if (wm == null || bubble == null) return;
        if (bubble.getParent() != null) return;
        if (!Settings.canDrawOverlays(this)) {
            lastError = "صلاحية الظهور فوق التطبيقات اتشالت (بتحصل بعد كل تحديث) — افتح Surf واضغط «اسمح للبابل»";
            log(lastError);
            Settings.setBubbleEnabled(this, true);   // stay wanted: the app offers to re-grant
            return;
        }
        try {
            wm.addView(bubble, lp);
            lastAddAt = System.currentTimeMillis();
            log("اتضاف: " + why);
        } catch (Throwable e) {
            lastError = "addView: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            log("فشل الإضافة: " + why);
        }
    }

    /** Nothing tells a service that its window vanished, so we look. */
    private final Runnable watch = new Runnable() {
        public void run() {
            if (!running) return;
            try {
                if (bubble == null || wm == null) {
                    log("الـview اتمسح من الخدمة");
                } else if (bubble.getParent() == null) {
                    lastRemoveAt = System.currentTimeMillis();
                    addBubble("النظام شاله (صفحة fullscreen أو تبديل تطبيق)");
                }
            } catch (Throwable ignored) { }
            ui.postDelayed(this, 2000);
        }
    };

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        try {
            int[] screen = screenSize();
            lp.x = clampX(lp.x, screen[0]);
            lp.y = clampY(lp.y, screen[1]);
            if (bubble != null && bubble.getParent() != null) {
                wm.updateViewLayout(bubble, lp);
            } else {
                addBubble("تغيّر اتجاه/مقاس الشاشة");
            }
            Settings.setBubblePos(this, lp.x, lp.y);
        } catch (Throwable ignored) { }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        addBubble("التطبيق اتشال من المهام");
    }

    private void toggle() {
        if (ScreenRecordService.recording) {
            ScreenRecordService.stop(this);
            ui.post(tick);
            return;
        }
        // Consent needs a real activity, but the user must land back in the app they were in.
        // ConsentActivity shows only the system capture dialog and finishes immediately.
        try {
            Intent i = new Intent(this, ConsentActivity.class);
            i.putExtra("audio", Settings.screenAudio(this));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            startActivity(i);
        } catch (Throwable t) {
            lastError = "consent: " + t.getClass().getSimpleName();
        }
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            if (!running || bubble == null) return;
            if (ScreenRecordService.recording) {
                long s = Math.max(0, System.currentTimeMillis() - ScreenRecordService.startedAtMs) / 1000;
                bubble.setText("⏹ " + Naming.prettyDuration(s * 1000));
                bubble.setBackground(Ui.round(0xE6B45309, 28, BubbleService.this));
            } else {
                bubble.setText("⏺");
                bubble.setBackground(Ui.round(0xE6141A22, 28, BubbleService.this));
            }
            ui.postDelayed(this, 700);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        running = true;
        addBubble("onStartCommand");
        ui.removeCallbacks(watch);
        ui.post(watch);
        ui.removeCallbacks(tick);
        ui.post(tick);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        ui.removeCallbacksAndMessages(null);
        try {
            if (wm != null && bubble != null) wm.removeView(bubble);
        } catch (Exception ignored) { }
        bubble = null;
        super.onDestroy();
    }

    public static void show(android.content.Context c) {
        Settings.setBubbleEnabled(c, true);
        if (!Settings.canDrawOverlays(c)) {
            lastError = "مفيش إذن «الظهور فوق التطبيقات»";
            notifyFallback(c, lastError);
            return;
        }
        try {
            c.startService(new Intent(c, BubbleService.class));
        } catch (Throwable e) {
            lastError = "startService: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            notifyFallback(c, lastError);
        }
    }

    /** When the service cannot run, the user still gets a tappable way back in. */
    static void notifyFallback(android.content.Context c, String why) {
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            android.app.Notification.Builder nb;
            if (Build.VERSION.SDK_INT >= 26) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel(
                        "bubble_fail", "البابل", android.app.NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(ch);
                nb = new android.app.Notification.Builder(c, "bubble_fail");
            } else {
                nb = new android.app.Notification.Builder(c);
            }
            android.content.Intent open = new android.content.Intent(c, DownloadsActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(c, 0, open,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT
                            | (Build.VERSION.SDK_INT >= 23
                                    ? android.app.PendingIntent.FLAG_IMMUTABLE : 0));
            nb.setSmallIcon(android.R.drawable.presence_video_online)
                    .setContentTitle("البابل مش شغال")
                    .setContentText(why)
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            nm.notify(4243, nb.build());
        } catch (Throwable ignored) { }
    }

    public static void hide(android.content.Context c) {
        try {
            Settings.setBubbleEnabled(c, false);
            c.stopService(new Intent(c, BubbleService.class));
        } catch (Exception ignored) { }
    }
}



