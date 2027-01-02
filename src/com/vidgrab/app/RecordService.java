package com.vidgrab.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.io.File;
import java.util.Map;

/** Records a live HLS stream. Runs on its own, outside the download queue. */
public class RecordService extends Service {

    public static final String CHANNEL = "record";
    public static final int NOTIF_ID = 4301;
    public static final String ACTION_START = "com.vidgrab.app.action.RECORD_START";
    public static final String ACTION_STOP = "com.vidgrab.app.action.RECORD_STOP";

    private static volatile boolean recording;
    public static volatile long startedAtMs;
    public static volatile int liveSegments;
    public static volatile long liveBytes;
    /** The page element (video src) this recording belongs to, so its button can show stop. */
    public static volatile String recordSrc = "";
    /** True while the recorder is fetching a fresh signed manifest. */
    public static volatile boolean renewing;
    public static volatile String liveQuality = "";
    public static volatile long liveCapBytes = 0;
    /** Reads the live cookie jar; set by the browser screen. */
    public interface Cookies {
        String forUrl(String url);
    }

    public static Cookies cookies;

    private Thread worker;
    private Control control;
    private LiveRecorder recorder;
    private File outFile;
    private String title = "";
    private long startedAt;
    private int segments;
    private long bytes;
    private PowerManager.WakeLock wake;
    private volatile boolean capReached;
    private String diagPage = "";
    private String diagManifest = "";
    private String diagStatus = "";
    private String diagHeaders = "";
    private String diagSource = "";
    private final Handler ui = new Handler(Looper.getMainLooper());

    public static boolean isRecording() {
        return recording;
    }

    public static void start(Context c, String url, String referer, String cookie, String ua, String name) {
        start(c, url, referer, cookie, ua, name, "");
    }

    public static void start(Context c, String url, String referer, String cookie, String ua,
                             String name, String tabId) {
        start(c, url, referer, cookie, ua, name, tabId, "");
    }

    public static void start(Context c, String url, String referer, String cookie, String ua,
                             String name, String tabId, String pageUrl) {
        Intent i = new Intent(c, RecordService.class);
        i.setAction(ACTION_START);
        i.putExtra("url", url);
        i.putExtra("referer", referer);
        i.putExtra("cookie", cookie);
        i.putExtra("ua", ua);
        i.putExtra("title", name);
        i.putExtra("tabId", tabId == null ? "" : tabId);
        i.putExtra("pageUrl", pageUrl == null ? "" : pageUrl);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    public static void stop(Context c) {
        Intent i = new Intent(c, RecordService.class);
        i.setAction(ACTION_STOP);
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
        T.load(this);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, T.t("التسجيل"),
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForegroundCompat();
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            if (control != null) control.cancel();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_START.equals(intent.getAction()) && !recording) {
            begin(intent);
        }
        return START_NOT_STICKY;
    }

    private void begin(Intent intent) {
        final String url = intent.getStringExtra("url");
        final String referer = nz(intent.getStringExtra("referer"));
        final String cookie = nz(intent.getStringExtra("cookie"));
        final String ua = nz(intent.getStringExtra("ua"));
        title = nz(intent.getStringExtra("title"));
        final String tabId = nz(intent.getStringExtra("tabId"));
        final String pageUrl = nz(intent.getStringExtra("pageUrl"));
        final int targetHeight = Settings.recHeight(this);
        final long capBytes = Settings.sizeCapMb(this) * 1024L * 1024L;
        liveCapBytes = capBytes;
        if (url == null) {
            stopSelf();
            return;
        }
        recording = true;
        startedAt = System.currentTimeMillis();
        startedAtMs = startedAt;
        segments = 0;
        bytes = 0;
        outFile = new File(getCacheDir(), "rec_" + System.currentTimeMillis() + ".ts");
        control = new Control();
        acquireWake();

        final Map<String, String> headers = buildHeaders(cookie, referer, pageUrl, url, ua);

        worker = new Thread(new Runnable() {
            public void run() {
                LiveCheck.Result check = LiveCheck.inspect(url, headers, targetHeight);
                String chosen = check.quality == null ? "" : check.quality;
                if (!check.ok() && pageUrl.length() > 0) {
                    PageResolver.Result fresh = PageResolver.resolve(pageUrl, headers, targetHeight);
                    if (fresh.ok) {
                        check = LiveCheck.inspect(fresh.url, headers, targetHeight);
                        if (fresh.quality.length() > 0) chosen = fresh.quality;
                    }
                }
                liveQuality = chosen;
                if (check.status == LiveCheck.VOD) {
                    DownloadService.start(RecordService.this, check.mediaUrl, referer, cookie,
                            title, M3u8.KIND_HLS, check.quality, ua, "", "");
                    notifySimple(T.t("ده مش بث حي"), T.t("نزّلته كملف عادي في شاشة التنزيلات"));
                    recording = false;
                    recordSrc = "";
                    releaseWake();
                    stopForegroundCompat();
                    stopSelf();
                    return;
                }
                diagPage = pageUrl;
                diagManifest = url;
                diagStatus = check.httpStatus > 0 ? String.valueOf(check.httpStatus) : "";
                diagHeaders = Diagnostics.headerSummary(check.cookieSent, check.refererSent,
                        check.originSent, check.uaSent);
                diagSource = check.viaPage ? "page" : "network";
                if (check.status == LiveCheck.FAILED) {
                    finish(check.reason);
                    return;
                }
                recorder = new LiveRecorder(headers);
                recorder.setNoSegmentTimeoutMs(25000);
                recorder.setByteFetcher(new LiveRecorder.ByteFetcher() {
                    public byte[] fetch(String u) {
                        PageFetch.Result r = PageFetch.fetchBinary(u, 12000);
                        if (!r.ok) return null;
                        return PageFetch.decodeBase64(r.body);
                    }
                });
                recorder.setUrlProvider(new LiveRecorder.UrlProvider() {
                    public String fresh() {
                        if (recorder != null) {
                            recorder.setHeaders(buildHeaders(cookie, referer, pageUrl, url, ua));
                        }
                        if (pageUrl.length() > 0) {
                            PageResolver.Result again = PageResolver.resolve(pageUrl, headers, targetHeight);
                            if (again.ok) return again.url;
                        }
                        Sniffer.Found best = null;
                        for (Sniffer.Found f : Sniffer.shared().listNewestFirst()) {
                            if (tabId.length() > 0 && f.tabId.length() > 0 && !f.tabId.equals(tabId)) continue;
                            if (f.kind != M3u8.KIND_HLS) continue;
                            if (best == null) best = f;
                        }
                        return best == null ? "" : best.url;
                    }
                });
                String error = null;
                try {
                    recorder.record(outFile, check.mediaUrl, 10, new LiveRecorder.Listener() {
                        public void onTick(long elapsedMs, int segs, long b) {
                            renewing = false;
                            segments = segs;
                            bytes = b;
                            if (capBytes > 0 && b >= capBytes && !capReached) {
                                capReached = true;
                                if (control != null) control.cancel();
                            }
                            liveSegments = segs;
                            liveBytes = b;
                        }

                        public void onGap(int missed) { }

                        public void onDiscontinuity() { }

                        public void onNote(String note) {
                            if (note != null && note.contains(T.t("بيجدد"))) renewing = true;
                        }
                    }, control);
                } catch (StopException se) {
                    // user stopped: zero segments still needs a reason
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    if (recorder != null && recorder.reason().length() > 0) error = recorder.reason();
                }
                finish(error);
            }
        }, "hls-recorder");
        worker.setDaemon(true);
        worker.start();
        ui.post(update);
    }

    private final Runnable update = new Runnable() {
        public void run() {
            if (!recording) return;
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                try {
                    nm.notify(NOTIF_ID, buildNotification(System.currentTimeMillis() - startedAt,
                            segments, bytes));
                } catch (Exception ignored) { }
            }
            ui.postDelayed(this, 1000);
        }
    };

    private void finish(String error) {
        if (error != null && error.contains("403")) {
            Settings.setTeeSuggested(this, true);
            error = error + T.t(" · جرّب «تسجيل من داخل المتصفح»");
        }
        recording = false;
        recordSrc = "";
        ui.removeCallbacks(update);
        releaseWake();
        long elapsed = System.currentTimeMillis() - startedAt;
        boolean hasData = outFile != null && outFile.exists() && outFile.length() > 0;
        if (capReached) {
            error = T.t("وصل سقف الحجم (") + Settings.sizeCapMb(this) + T.t(" ميجا) — اتحفظ اللي اتسجل");
        }
        boolean partial = error != null && hasData;
        if (error == null && !hasData) {
            if (segments == 0) {
                error = T.t("اتوقف قبل وصول أول مقطع (") + (elapsed / 1000)
                        + T.t(" ث) — مفيش حاجة اتسجلت");
            } else {
                error = T.t("المقاطع وصلت (") + segments + T.t(") بس مفيش بايتات اتكتبت");
            }
        }
        boolean ok = hasData;
        renewing = false;
        // A capture that holds only an init segment is not a recording: check the bytes.
        if (ok) {
            String bad = OutputCheck.problem(outFile);
            if (bad != null) {
                ok = false;
                error = bad + " · " + OutputCheck.tracks(outFile) + " · " + OutputCheck.sniff(outFile);
                outFile.delete();
            }
        }

        String publishedName = null;
        String path = null;
        String savedUri = "";
        long savedSize = 0;
        boolean remuxed = false;
        boolean fmp4 = recorder != null && recorder.isFmp4();
        if (ok) {
            File mp4 = new File(outFile.getPath().replace(".ts", ".mp4"));
            Remuxer.Result r = Remuxer.remux(outFile, mp4, null);
            File source = outFile;
            if (r.ok && mp4.exists() && mp4.length() > 0) {
                source = mp4;
                remuxed = true;
                outFile.delete();
            } else if (mp4.exists()) {
                mp4.delete();
            }
            // A fragmented-MP4 capture is already an MP4 container, so keep that extension.
            publishedName = SavePlan.recordingName(title, remuxed || fmp4);
            // Check the published copy as well, exactly as the user will open it.
            String bad = OutputCheck.problem(source);
            if (bad != null) {
                ok = false;
                error = T.t("النسخة اللي هتتحفظ مش سليمة: ") + bad + " · " + OutputCheck.sniff(source);
                if (source.exists()) source.delete();
            }
            Publish.Saved saved = ok ? Publish.save(this, source, publishedName) : null;
            if (saved != null && saved.ok) {
                path = saved.path;
                publishedName = new File(saved.path).getName();
                savedUri = saved.uri;
                savedSize = saved.size;
                source.delete();
            } else {
                ok = false;
                if (saved != null) {
                    error = T.t("التسجيل اتعمل بس مش اتخزّن: ") + saved.error;
                }
            }
        }

        if (!ok) {
            DownloadRecord bad = new DownloadRecord();
            bad.url = "";
            bad.fileName = publishedName == null ? T.t("تسجيل") : publishedName;
            bad.kind = M3u8.KIND_FILE;
            bad.state = DownloadRecord.ERROR;
            bad.error = error == null ? T.t("التسجيل فشل من غير سبب واضح") : error;
            bad.diagPage = diagPage;
            bad.diagManifest = diagManifest;
            bad.diagStatus = diagStatus;
            bad.diagHeaders = diagHeaders;
            bad.diagSource = diagSource;
            Downloads.get(this).add(bad);
        }
        if (ok) {
            DownloadRecord rec = new DownloadRecord();
            rec.url = "";
            rec.fileName = publishedName;
            rec.kind = M3u8.KIND_FILE;
            rec.state = DownloadRecord.DONE;
            rec.path = savedUri;
            rec.localPath = path;
            rec.total = savedSize;
            long savedSeconds = recorder != null && recorder.recordedSeconds() > 0
                    ? (long) recorder.recordedSeconds() : elapsed / 1000;
            rec.note = T.t("تسجيل حي · ") + Naming.prettyDuration(savedSeconds * 1000) + " · "
                    + segments + T.t(" مقطع") + (remuxed ? " · MP4" : " · TS")
                    + (partial ? T.t(" · اتوقف قبل النهاية: ") + error : "");
            Downloads.get(this).add(rec);
        }

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
            b.setSmallIcon(ok ? R.drawable.ic_check : R.drawable.ic_close);
            b.setContentTitle(ok ? (partial ? T.t("التسجيل وقف — الملف اتحفظ") : T.t("خلص التسجيل"))
                    : T.t("التسجيل فشل"));
            String text = ok
                    ? Naming.prettyDuration((recorder != null && recorder.recordedSeconds() > 0
                            ? (long) recorder.recordedSeconds() * 1000 : elapsed))
                    + " · " + segments + T.t(" مقطع · ") + (remuxed ? "MP4" : T.t("TS (التحويل فشل، الملف سليم)"))
                    + (partial ? T.t(" · السبب: ") + error : "")
                    : (error == null ? T.t("مفيش بيانات") : error);
            b.setContentText(text);
            b.setStyle(new Notification.BigTextStyle().bigText(text));
            b.setAutoCancel(true);
            try {
                nm.notify(NOTIF_ID + 1, b.build());
            } catch (Exception ignored) { }
        }
        stopForegroundCompat();
        stopSelf();
    }

    private void notifySimple(String title, String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        try {
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
            b.setSmallIcon(R.drawable.ic_check);
            b.setContentTitle(title);
            b.setContentText(text);
            b.setStyle(new Notification.BigTextStyle().bigText(text));
            b.setAutoCancel(true);
            nm.notify(NOTIF_ID + 2, b.build());
        } catch (Exception ignored) { }
    }

    private Notification buildNotification(long elapsedMs, int segs, long b) {
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        nb.setSmallIcon(R.drawable.ic_stat_download);
        nb.setContentTitle(T.t("بيسجّل") + (title.length() > 0 ? ": " + title : ""));
        String bps = "";
        if (elapsedMs > 1500 && b > 0) {
            double mbps = (b * 8.0 / 1000000.0) / (elapsedMs / 1000.0);
            bps = String.format(java.util.Locale.US, " · %.1f Mbps", mbps);
        }
        String cap = liveCapBytes > 0 ? T.t(" · من ") + Naming.prettySize(liveCapBytes) : "";
        nb.setContentText(Naming.prettyDuration(elapsedMs) + " · " + segs + T.t(" مقطع · ")
                + Naming.prettySize(b) + bps + (liveQuality.length() > 0 ? " · " + liveQuality : "")
                + cap);
        nb.setOngoing(true);
        nb.setOnlyAlertOnce(true);
        Intent stop = new Intent(this, RecordService.class);
        stop.setAction(ACTION_STOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getService(this, 1, stop, flags);
        nb.addAction(new Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel, T.t("إيقاف"), pi).build());
        return nb.build();
    }

    private void startForegroundCompat() {
        Notification n = buildNotification(0, 0, 0);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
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

    private void acquireWake() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vidgrab:record");
                wake.setReferenceCounted(false);
                wake.acquire(3 * 60 * 60 * 1000L);
            }
        } catch (Exception ignored) { }
    }

    private void releaseWake() {
        try {
            if (wake != null && wake.isHeld()) wake.release();
        } catch (Exception ignored) { }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String originOf(String url) {
        try {
            java.net.URL u = new java.net.URL(url);
            String scheme = u.getProtocol();
            int port = u.getPort();
            String host = u.getHost();
            if (host == null || host.length() == 0) return "";
            return scheme + "://" + host + (port > 0 && port != 80 && port != 443 ? ":" + port : "");
        } catch (Exception e) {
            return "";
        }
    }

    /** Cookie jar + page referer + origin + UA: everything the player itself would send. */
    private Map<String, String> buildHeaders(String baseCookie, String referer,
                                             String pageUrl, String manifestUrl, String ua) {
        StringBuilder ck = new StringBuilder(nz(baseCookie));
        Cookies source = cookies;
        if (source != null) {
            addCookie(ck, source.forUrl(manifestUrl));
            if (pageUrl.length() > 0) addCookie(ck, source.forUrl(pageUrl));
        }
        String ref = pageUrl.length() > 0 ? pageUrl : referer;
        Map<String, String> h = Http.headers(ck.toString(), ref, originOf(ref));
        if (ua.length() > 0) h.put("User-Agent", ua);
        return h;
    }

    private static void addCookie(StringBuilder sb, String extra) {
        if (extra == null || extra.length() == 0) return;
        if (sb.indexOf(extra) >= 0) return;
        if (sb.length() > 0) sb.append("; ");
        sb.append(extra);
    }
}



