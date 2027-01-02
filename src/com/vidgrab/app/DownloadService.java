package com.vidgrab.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.Map;

/** Runs downloads one at a time in the foreground so they survive the app going away. */
public class DownloadService extends Service {

    public static final String CHANNEL = "downloads";
    public static final int NOTIF_ID = 4101;
    public static final String ACTION_START = "com.vidgrab.app.action.START";
    public static final String ACTION_PAUSE = "com.vidgrab.app.action.PAUSE";
    public static final String ACTION_RESUME = "com.vidgrab.app.action.RESUME";
    public static final String ACTION_CANCEL = "com.vidgrab.app.action.CANCEL";

    private final Map<Long, Control> controls = new HashMap<Long, Control>();
    private Thread worker;
    private PowerManager.WakeLock wake;
    private long lastNotifyAt;

    public static void start(Context c, String url, String referer, String cookie,
                             String baseName, int kind, String quality, String ua) {
        start(c, url, referer, cookie, baseName, kind, quality, ua, "", "");
    }

    public static void start(Context c, String url, String referer, String cookie,
                             String baseName, int kind, String quality, String ua,
                             String dispName, String mime) {
        Intent i = new Intent(c, DownloadService.class);
        i.setAction(ACTION_START);
        i.putExtra("url", url);
        i.putExtra("referer", referer);
        i.putExtra("cookie", cookie);
        i.putExtra("title", baseName);
        i.putExtra("kind", kind);
        i.putExtra("quality", quality);
        i.putExtra("ua", ua);
        i.putExtra("dispName", dispName == null ? "" : dispName);
        i.putExtra("mime", mime == null ? "" : mime);
        launch(c, i);
    }

    public static void pause(Context c, long id) {
        launch(c, command(c, ACTION_PAUSE, id));
    }

    public static void resume(Context c, long id) {
        launch(c, command(c, ACTION_RESUME, id));
    }

    public static void cancel(Context c, long id) {
        launch(c, command(c, ACTION_CANCEL, id));
    }

    private static Intent command(Context c, String action, long id) {
        Intent i = new Intent(c, DownloadService.class);
        i.setAction(action);
        i.putExtra("id", id);
        return i;
    }

    private static void launch(Context c, Intent i) {
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) { }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        T.load(this);
        ensureChannel();
        // A record left RUNNING by a killed process is not running now: it is paused, and it says
        // so, so the row offers "resume" instead of a dead pause button.
        try {
            boolean stale = false;
            for (DownloadRecord r : Downloads.get(this).all()) {
                if (r.state == DownloadRecord.RUNNING || r.state == DownloadRecord.QUEUED) {
                    r.state = DownloadRecord.PAUSED;
                    r.speed = 0;
                    r.speedAt = 0;
                    stale = true;
                }
            }
            if (stale) Downloads.get(this).changed();
        } catch (Throwable ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForegroundCompat();
        if (intent != null && intent.getAction() != null) {
            String action = intent.getAction();
            long id = intent.getLongExtra("id", 0L);
            try {
                if (ACTION_START.equals(action)) {
                    enqueue(intent);
                } else if (ACTION_PAUSE.equals(action)) {
                    onPauseRequested(id);
                } else if (ACTION_RESUME.equals(action)) {
                    onResumeRequested(id);
                } else if (ACTION_CANCEL.equals(action)) {
                    onCancelRequested(id);
                }
            } catch (Exception ignored) { }
        }
        ensureWorker();
        return START_NOT_STICKY;
    }

    private void enqueue(Intent intent) {
        String url = intent.getStringExtra("url");
        if (url == null || url.length() == 0) return;
        DownloadRecord r = new DownloadRecord();
        r.url = url;
        r.referer = nz(intent.getStringExtra("referer"));
        r.cookie = nz(intent.getStringExtra("cookie"));
        r.title = nz(intent.getStringExtra("title"));
        r.quality = nz(intent.getStringExtra("quality"));
        r.kind = intent.getIntExtra("kind", M3u8.KIND_FILE);
        r.ua = nz(intent.getStringExtra("ua"));
        r.dispName = nz(intent.getStringExtra("dispName"));
        r.mime = nz(intent.getStringExtra("mime"));
        r.fileName = Naming.sanitize(r.title.length() > 0 ? r.title : Naming.fromUrl(url));
        Downloads.get(this).add(r);
        controls.put(r.id, new Control());
    }

    private void onPauseRequested(long id) {
        Control c = controls.get(id);
        if (c != null) c.pause();
        DownloadRecord r = Downloads.get(this).byId(id);
        if (r != null && r.state == DownloadRecord.QUEUED) {
            r.state = DownloadRecord.PAUSED;
            Downloads.get(this).changed();
        }
    }

    private void onResumeRequested(long id) {
        DownloadRecord r = Downloads.get(this).byId(id);
        if (r == null) return;
        if (r.state != DownloadRecord.PAUSED && r.state != DownloadRecord.ERROR) return;
        r.state = DownloadRecord.QUEUED;
        r.error = "";
        Downloads.get(this).changed();
        Control c = controls.get(id);
        if (c == null) {
            c = new Control();
            controls.put(id, c);
        }
        c.resume();
    }

    private void onCancelRequested(long id) {
        Control c = controls.get(id);
        if (c != null) c.cancel();
        DownloadRecord r = Downloads.get(this).byId(id);
        if (r == null) return;
        if (r.state == DownloadRecord.QUEUED || r.state == DownloadRecord.PAUSED || r.state == DownloadRecord.ERROR) {
            deleteTemp(r);
            r.state = DownloadRecord.CANCELLED;
            Downloads.get(this).changed();
        }
    }

    private File tempFile(DownloadRecord r) {
        return new File(getCacheDir(), "dl_" + r.id + ".part");
    }

    private File hlsDir(DownloadRecord r) {
        return new File(getCacheDir(), "hls_" + r.id);
    }

    private void deleteTemp(DownloadRecord r) {
        File t = tempFile(r);
        if (t.exists()) t.delete();
        File side = new File(t.getPath() + ".parts");
        if (side.exists()) side.delete();
        File hls = hlsDir(r);
        if (hls.exists()) deleteTree(hls);
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                if (k.isDirectory()) deleteTree(k);
                else k.delete();
            }
        }
        f.delete();
    }

    private synchronized void ensureWorker() {
        if (worker != null && worker.isAlive()) return;
        worker = new Thread(new Runnable() {
            public void run() {
                loop();
            }
        }, "vidgrab-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private void loop() {
        while (true) {
            DownloadRecord rec;
            synchronized (this) {
                rec = Downloads.get(this).nextQueued();
                if (rec == null) {
                    worker = null;
                    break;
                }
                rec.state = DownloadRecord.RUNNING;
            }
            runOne(rec);
        }
        finishUp();
    }

    private void finishUp() {
        if (Downloads.get(this).activeCount() > 0) return;
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
        } catch (Exception ignored) { }
        stopSelf();
    }

    private void runOne(DownloadRecord rec) {
        Control c = controls.get(rec.id);
        if (c == null) {
            c = new Control();
            controls.put(rec.id, c);
        }
        rec.error = "";
        rec.note = "";
        Downloads.get(this).changed();
        acquireWake();
        File tmp = tempFile(rec);
        if (!tmp.exists()) rec.done = 0;
        Map<String, String> headers = Http.headers(rec.cookie, rec.referer);
        if (rec.ua != null && rec.ua.length() > 0) headers.put("User-Agent", rec.ua);
        try {
            String ext = null;
            // A manifest is text: if a "file" link turns out to be a playlist, redo it as HLS.
            for (int pass = 0; pass < 2 && ext == null; pass++) {
                if (rec.kind == M3u8.KIND_HLS) {
                    M3u8 pl = HlsDownloader.load(rec.url, headers);
                    if (pl.master) {
                        if (pl.variants.isEmpty()) throw new IOException(T.t("قائمة الجودات فاضية"));
                        rec.quality = pl.variants.get(0).label();
                        pl = HlsDownloader.load(pl.variants.get(0).url, headers);
                    }
                    if (pl.segments.isEmpty()) throw new IOException(T.t("مفيش مقاطع في القائمة"));
                    rec.segTotal = pl.segments.size();
                    File partDir = hlsDir(rec);
                    rec.segDone = HlsDownloader.countDone(partDir, rec.segTotal);
                    rec.done = HlsDownloader.bytesDone(partDir, rec.segTotal);
                    HlsDownloader hd = new HlsDownloader(headers)
                            .refreshFrom(rec.kind == M3u8.KIND_HLS ? rec.url : "");
                    hd.download(tmp, pl, partDir, Settings.hlsConnections(this), progress(rec), c);
                    rec.segDone = rec.segTotal;
                    ext = pl.mapUri != null ? "mp4" : "ts";
                } else {
                    Http.FileResult r = ParallelDownloader.download(rec.url, headers, tmp,
                            Settings.threads(this), progress(rec), c);
                    if (isHtmlPage(rec, r.contentType, tmp)) {
                        deleteTemp(rec);
                        rec.state = DownloadRecord.ERROR;
                        rec.error = T.t("الرابط ده صفحة ويب مش ملف، فمش هينفع يتنزّل");
                        return;
                    }
                    if (FileGate.looksPlaylist(headOf(tmp))) {
                        deleteTemp(rec);
                        rec.kind = M3u8.KIND_HLS;
                        rec.dispName = "";
                        rec.done = 0;
                        rec.segDone = 0;
                        rec.segTotal = 0;
                        continue;
                    }
                    ext = FileGate.extFor(r.contentType, rec.dispName, rec.url, r.finalUrl);
                }
            }
            if (ext == null) {
                deleteTemp(rec);
                throw new IOException(T.t("الرابط ده قائمة بلاي‌ليست مش ملف، ومعرفتش أطلع منه فيديو"));
            }
            if (rec.kind == M3u8.KIND_HLS) {
                MediaGuard.checkFinished(tmp);
                // An init-only capture (ftyp+moov, no samples) must never be called a success.
                String bad = OutputCheck.problem(tmp);
                if (bad != null) {
                    String sniff = OutputCheck.sniff(tmp);
                    deleteTemp(rec);
                    rec.state = DownloadRecord.ERROR;
                    rec.error = bad + " · " + OutputCheck.tracks(tmp);
                    rec.diagStatus = sniff;
                    rec.diagManifest = rec.url;
                    rec.diagSource = "output";
                    Downloads.get(this).changed();
                    return;
                }
            }
            String name = displayName(rec, ext);
            Publish.Saved saved = Publish.save(this, tmp, name);
            if (!saved.ok) {
                rec.state = DownloadRecord.ERROR;
                rec.error = T.t("الملف نزل بس مش اتخزّن: ") + saved.error;
                rec.note = T.t("المؤقت: ") + tmp.getAbsolutePath();
                Downloads.get(this).changed();
                return;
            }
            deleteTemp(rec);
            rec.path = saved.uri;
            rec.localPath = saved.path;
            rec.fileName = new java.io.File(saved.path).getName();
            rec.total = saved.size > 0 ? saved.size : rec.done;
            rec.state = DownloadRecord.DONE;
            rec.note = "";
        } catch (StopException se) {
            if (se.cancelled) {
                deleteTemp(rec);
                rec.state = DownloadRecord.CANCELLED;
            } else {
                rec.state = DownloadRecord.PAUSED;
            }
        } catch (IOException e) {
            rec.state = DownloadRecord.ERROR;
            rec.error = friendly(e);
        } catch (Throwable t) {
            rec.state = DownloadRecord.ERROR;
            rec.error = t.getClass().getSimpleName() + (t.getMessage() != null ? ": " + t.getMessage() : "");
        } finally {
            rec.speed = 0;
            rec.speedAt = 0;
            releaseWake();
            Downloads.get(this).changed();
            if (rec.state == DownloadRecord.DONE) notifyDone(rec);
            updateNotification(null);
        }
    }

    private String displayName(DownloadRecord rec, String ext) {
        String base = rec.dispName != null && rec.dispName.length() > 0 ? rec.dispName
                : (rec.fileName != null && rec.fileName.length() > 0
                        ? rec.fileName : Naming.fromUrl(rec.url));
        base = Naming.sanitize(base);
        // A manifest name never becomes the output name: page title, then a timestamp.
        if (rec.kind == M3u8.KIND_HLS || Naming.isPlaylistName(base)) {
            String clean = Naming.cleanBase(base);
            if (clean.length() == 0) clean = Naming.cleanBase(Naming.fromUrl(rec.url));
            if (clean.length() == 0) clean = Naming.cleanBase(rec.title);
            if (clean.length() == 0) clean = T.t("فيديو-") + Naming.stamp();
            base = clean;
        }
        if (base.length() > 70) base = base.substring(0, 70);
        if (rec.kind == M3u8.KIND_HLS) return Naming.withExtension(base, ext);
        return Naming.ensureExt(base, ext);
    }

    private boolean isHtmlPage(DownloadRecord rec, String contentType, File tmp) {
        return FileGate.isHtmlPage(rec.dispName, contentType, headOf(tmp),
                rec.fileName == null ? "" : rec.fileName);
    }

    private static byte[] headOf(File f) {
        byte[] head = new byte[512];
        int n = 0;
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            try {
                n = in.read(head);
            } finally {
                in.close();
            }
        } catch (Exception ignored) { }
        byte[] slice = new byte[n < 0 ? 0 : n];
        System.arraycopy(head, 0, slice, 0, slice.length);
        return slice;
    }

    private Progress progress(final DownloadRecord rec) {
        return new Progress() {
            long lastUi;
            long lastNotif;

            @Override
            public void onProgress(long done, long total, String note) {
                rec.done = done;
                if (total > 0) rec.total = total;
                if (rec.kind == M3u8.KIND_HLS) rec.note = note == null ? "" : note;
                long now = SystemClock.elapsedRealtime();
                if (now - lastUi > 500) {
                    lastUi = now;
                    Downloads.get(DownloadService.this).tick();
                }
                if (now - lastNotif > 1000) {
                    lastNotif = now;
                    updateNotification(rec);
                }
            }

            @Override
            public void onSpeed(long bytesPerSecond) {
                rec.speed = bytesPerSecond;
                rec.speedAt = System.currentTimeMillis();
            }

            @Override
            public void onSegments(int done, int total) {
                rec.segDone = done;
                rec.segTotal = total;
                if (done % 10 == 0) Downloads.get(DownloadService.this).changed();
            }
        };
    }

    private static String friendly(IOException e) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        if (m.contains("HTTP 403")) {
            return T.t("الموقع رفض الطلب (403). اللينك ده موقّع ومربوط بالجهاز وقت التشغيل — ")
                    + T.t("شغّل الفيديو تاني ونزّله على طول من نفس الموبايل، ومتنقلش اللينك لجهاز تاني.");
        }
        if (m.contains("HTTP 404")) return T.t("الرابط مش موجود (404)");
        if (m.contains("HTTP 401")) return T.t("محتاج تسجيل دخول (401)");
        if (m.contains("HTTP 429")) return T.t("الموقع حدّد الطلبات (429) — جرّب بعد شوية");
        if (e instanceof UnknownHostException) return T.t("مفيش اتصال نت");
        if (e instanceof SocketTimeoutException) return T.t("الاتصال بطيء وقطع");
        if (m.contains("space")) return T.t("مفيش مساحة كفاية");
        if (m.length() > 90) m = m.substring(0, 90);
        return m.length() == 0 ? T.t("خطأ في التحميل") : m;
    }

    private void acquireWake() {
        try {
            if (wake == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vidgrab:download");
                    wake.setReferenceCounted(false);
                }
            }
            if (wake != null && !wake.isHeld()) wake.acquire(60 * 60 * 1000L);
        } catch (Exception ignored) { }
    }

    private void releaseWake() {
        try {
            if (wake != null && wake.isHeld()) wake.release();
        } catch (Exception ignored) { }
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, T.t("التنزيلات"),
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(this, 0, i, flags);
    }

    private void startForegroundCompat() {
        Notification n = buildNotification(null);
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

    private Notification buildNotification(DownloadRecord rec) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_download);
        b.setOnlyAlertOnce(true);
        b.setOngoing(true);
        b.setContentIntent(openApp());
        String title;
        String text;
        int pct = -1;
        boolean indeterminate = true;
        if (rec == null) {
            int active = Downloads.get(this).activeCount();
            title = active > 0 ? T.t("بينزّل ") + active + T.t(" ملف") : T.t("التنزيلات");
            text = active > 0 ? T.t("شغّال في الخلفية") : T.t("جاهز");
        } else {
            title = rec.fileName.isEmpty() ? T.t("تنزيل") : rec.fileName;
            text = rec.statusLine();
            if (rec.kind == M3u8.KIND_HLS && rec.segTotal > 0) {
                pct = rec.percent();
                indeterminate = false;
            } else if (rec.total > 0) {
                pct = rec.percent();
                indeterminate = false;
            }
        }
        b.setContentTitle(title);
        b.setContentText(text);
        if (indeterminate) b.setProgress(0, 0, true);
        else b.setProgress(100, pct, false);
        if (rec != null) {
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            int code = (int) (rec.id % 100000);
            // Stop and go on without opening the app: the same two actions the row has.
            boolean paused = rec.state == DownloadRecord.PAUSED || rec.state == DownloadRecord.ERROR;
            if (paused) {
                Intent resume = command(this, ACTION_RESUME, rec.id);
                PendingIntent pr = PendingIntent.getService(this, code + 200000, resume, flags);
                b.addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_play, T.t("استكمال"), pr).build());
            } else if (rec.isActive()) {
                Intent pause = command(this, ACTION_PAUSE, rec.id);
                PendingIntent pp = PendingIntent.getService(this, code + 100000, pause, flags);
                b.addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_pause, T.t("إيقاف مؤقت"), pp).build());
            }
            Intent cancel = command(this, ACTION_CANCEL, rec.id);
            PendingIntent pi = PendingIntent.getService(this, code, cancel, flags);
            b.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel, T.t("إلغاء"), pi).build());
        }
        return b.build();
    }

    private void updateNotification(DownloadRecord rec) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        long now = SystemClock.elapsedRealtime();
        if (rec != null && now - lastNotifyAt < 900) return;
        lastNotifyAt = now;
        try {
            nm.notify(NOTIF_ID, buildNotification(rec));
        } catch (Exception ignored) { }
    }

    private void notifyDone(DownloadRecord rec) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_check);
        b.setContentTitle(T.t("خلص التحميل"));
        b.setContentText(rec.fileName + " · " + Naming.prettySize(rec.total));
        b.setContentIntent(openApp());
        b.setAutoCancel(true);
        try {
            nm.notify((int) (100000 + (rec.id % 100000)), b.build());
        } catch (Exception ignored) { }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}



