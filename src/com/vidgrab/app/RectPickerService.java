package com.vidgrab.app;

import android.app.Service;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The manual area picker: a draggable, resizable frame over whatever is on screen.
 *
 * The overlay window carries FLAG_SECURE, so it never appears in the recording, and the chosen rect
 * is stored with Settings.setSavedRect and used as the crop when the page's video rect is unknown.
 * Nothing outside the frame is recorded: ScreenRecordService crops to this rect.
 */
public class RectPickerService extends Service {

    private static final int HANDLE_DP = 22;
    private static final int GRAB_DP = 34;

    private WindowManager wm;
    private Frame frame;
    private WindowManager.LayoutParams lp;
    private final Handler ui = new Handler(Looper.getMainLooper());

    public static void show(android.content.Context c) {
        try {
            c.startService(new Intent(c, RectPickerService.class));
        } catch (Throwable t) {
            Toast.makeText(c, "مش قادر أفتح محدد المساحة: " + t.getClass().getSimpleName(),
                    Toast.LENGTH_LONG).show();
        }
    }

    public static void hide(android.content.Context c) {
        try {
            c.stopService(new Intent(c, RectPickerService.class));
        } catch (Throwable ignored) { }
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        int[] screen = screenSize();
        RectSpec saved = RectSpec.parse(Settings.savedRect(this), screen[0], screen[1]);
        if (saved == null) {
            int w = screen[0] * 3 / 4;
            int h = Math.min(screen[1] * 2 / 3, w * 16 / 9);
            saved = RectSpec.normalize((screen[0] - w) / 2, (screen[1] - h) / 2, w, h,
                    screen[0], screen[1]);
        }
        frame = new Frame(this, saved, screen[0], screen[1]);
        lp = new WindowManager.LayoutParams(screen[0], screen[1],
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_SECURE,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        try {
            wm.addView(frame, lp);
        } catch (Throwable t) {
            Toast.makeText(this, "مش قادر أعرض المحدد: " + t.getClass().getSimpleName()
                    + " — لازم إذن الظهور فوق التطبيقات", Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }

    @Override
    public void onDestroy() {
        try {
            if (wm != null && frame != null) wm.removeView(frame);
        } catch (Throwable ignored) { }
        frame = null;
        super.onDestroy();
    }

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

    private void done() {
        RectSpec r = frame.rect;
        Settings.setSavedRect(this, r.save());
        Toast.makeText(this, "المساحة: " + r.describe()
                + " — التسجيل هيقص على المساحة دي بس", Toast.LENGTH_LONG).show();
        stopSelf();
    }

    private void cancel() {
        Toast.makeText(this, "اتلغى — المساحة القديمة زي ما هي", Toast.LENGTH_SHORT).show();
        stopSelf();
    }

    /** Draws the frame, the handles, the size label and the confirm bar; owns the gestures. */
    private static class Frame extends View {
        RectSpec rect;
        final int screenW, screenH;
        final Paint dim = new Paint();
        final Paint line = new Paint();
        final Paint handle = new Paint();
        final Paint bar = new Paint();
        final Paint text = new Paint();
        int mode = 0;   // 0 none, 1 move, 2..5 corners
        float downX, downY;
        RectSpec start;

        Frame(android.content.Context c, RectSpec r, int w, int h) {
            super(c);
            rect = r;
            screenW = w;
            screenH = h;
            dim.setColor(0x66000000);
            line.setColor(0xFF38BDF8);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Ui.dp(c, 2));
            handle.setColor(0xFF38BDF8);
            bar.setColor(0xE6141A22);
            text.setColor(Color.WHITE);
            text.setTextSize(Ui.dp(c, 15));
            text.setAntiAlias(true);
        }

        private Rect barRect() {
            int w = Ui.dp(getContext(), 200);
            int h = Ui.dp(getContext(), 46);
            return new Rect((screenW - w) / 2, Math.min(screenH - h - Ui.dp(getContext(), 40),
                    rect.top + rect.height + Ui.dp(getContext(), 16)),
                    (screenW + w) / 2, Math.min(screenH - Ui.dp(getContext(), 40),
                    rect.top + rect.height + Ui.dp(getContext(), 16) + h));
        }

        private Rect cancelRect() {
            Rect b = barRect();
            return new Rect(b.left, b.top, b.left + b.width() / 2 - Ui.dp(getContext(), 4), b.bottom);
        }

        private Rect okRect() {
            Rect b = barRect();
            return new Rect(b.left + b.width() / 2 + Ui.dp(getContext(), 4), b.top, b.right, b.bottom);
        }

        @Override
        protected void onDraw(Canvas cv) {
            cv.drawRect(0, 0, screenW, rect.top, dim);
            cv.drawRect(0, rect.top + rect.height, screenW, screenH, dim);
            cv.drawRect(0, rect.top, rect.left, rect.top + rect.height, dim);
            cv.drawRect(rect.left + rect.width, rect.top, screenW, rect.top + rect.height, dim);
            cv.drawRect(rect.left, rect.top, rect.left + rect.width, rect.top + rect.height, line);
            int s = Ui.dp(getContext(), HANDLE_DP);
            cv.drawRect(rect.left, rect.top, rect.left + s, rect.top + s, handle);
            cv.drawRect(rect.left + rect.width - s, rect.top, rect.left + rect.width, rect.top + s, handle);
            cv.drawRect(rect.left, rect.top + rect.height - s, rect.left + s,
                    rect.top + rect.height, handle);
            cv.drawRect(rect.left + rect.width - s, rect.top + rect.height - s,
                    rect.left + rect.width, rect.top + rect.height, handle);
            cv.drawText(rect.describe(), rect.left + Ui.dp(getContext(), 8),
                    rect.top - Ui.dp(getContext(), 10), text);
            Rect b = barRect();
            cv.drawRoundRect(b.left, b.top, b.right, b.bottom, Ui.dp(getContext(), 14),
                    Ui.dp(getContext(), 14), bar);
            cv.drawText("إلغاء", cancelRect().left + Ui.dp(getContext(), 30),
                    cancelRect().centerY() + Ui.dp(getContext(), 6), text);
            cv.drawText("تم · " + rect.describe(), okRect().left + Ui.dp(getContext(), 10),
                    okRect().centerY() + Ui.dp(getContext(), 6), text);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int g = Ui.dp(getContext(), GRAB_DP);
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (okRect().contains((int) x, (int) y)) {
                        ((RectPickerService) getContext()).done();
                        return true;
                    }
                    if (cancelRect().contains((int) x, (int) y)) {
                        ((RectPickerService) getContext()).cancel();
                        return true;
                    }
                    downX = x;
                    downY = y;
                    start = new RectSpec(rect.left, rect.top, rect.width, rect.height);
                    mode = 0;
                    if (Math.abs(x - rect.left) < g && Math.abs(y - rect.top) < g) mode = 2;
                    else if (Math.abs(x - (rect.left + rect.width)) < g
                            && Math.abs(y - rect.top) < g) mode = 3;
                    else if (Math.abs(x - rect.left) < g
                            && Math.abs(y - (rect.top + rect.height)) < g) mode = 4;
                    else if (Math.abs(x - (rect.left + rect.width)) < g
                            && Math.abs(y - (rect.top + rect.height)) < g) mode = 5;
                    else if (x > rect.left && x < rect.left + rect.width
                            && y > rect.top && y < rect.top + rect.height) mode = 1;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int dx = (int) (x - downX), dy = (int) (y - downY);
                    if (mode == 1) {
                        rect = RectSpec.normalize(start.left + dx, start.top + dy,
                                start.width, start.height, screenW, screenH);
                    } else if (mode >= 2) {
                        int l = start.left, t = start.top, r = start.left + start.width,
                                b = start.top + start.height;
                        if (mode == 2) { l += dx; t += dy; }
                        if (mode == 3) { r += dx; t += dy; }
                        if (mode == 4) { l += dx; b += dy; }
                        if (mode == 5) { r += dx; b += dy; }
                        rect = RectSpec.normalize(Math.min(l, r), Math.min(t, b),
                                Math.abs(r - l), Math.abs(b - t), screenW, screenH);
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    mode = 0;
                    invalidate();
                    return true;
            }
            return true;
        }
    }
}



