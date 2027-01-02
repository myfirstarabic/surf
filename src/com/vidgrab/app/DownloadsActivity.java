package com.vidgrab.app;

import android.app.Activity;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.graphics.Outline;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The downloader half of the app: detections on top, then active / done / failed downloads. */
public class DownloadsActivity extends Activity {

    private LinearLayout list;
    private TextView summary;
    private TextView screenBtn;
    private TextView rectBtn;

    /** T.t(" · مساحة 720×1280") so the size is visible before starting. */
    private String rectSizeNote() {
        RectSpec r = RectSpec.parse(Settings.savedRect(this), 4000, 4000);
        return r == null ? "" : T.t(" · مساحة ") + r.describe();
    }

    /** The saved area, or a call to action when none is set. */
    private String rectLabel() {
        RectSpec r = RectSpec.parse(Settings.savedRect(this), 4000, 4000);
        if (r == null) return T.t("✂️  حدد المساحة اللي تتسجل (اختياري)");
        return T.t("✂️  المساحة المحددة: ") + r.describe() + T.t(" — دوس لتغييرها");
    }
    private TextView teeBtn;
    private TextView teeHint;
    private TextView bubbleBtn;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean showAllTabs;
    private String lastSig = "";
    private final ExecutorService probes = Executors.newFixedThreadPool(2);

    private final Runnable refresh = new Runnable() {
        public void run() {
            String sig = signature();
            if (!sig.equals(lastSig)) {
                lastSig = sig;
                render();
            }
            ui.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.load(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Ui.CARD);
        int p = Ui.dp(this, 12);
        top.setPadding(p, p, p, p);

        TextView title = Ui.label(this, T.t("التنزيلات"), 18, Ui.TEXT, true);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        summary = Ui.label(this, "", 12, Ui.MUTED, false);
        summary.setPadding(0, 0, Ui.dp(this, 8), 0);
        top.addView(summary);

        ImageButton close = new ImageButton(this);
        close.setImageResource(R.drawable.ic_close);
        close.setBackgroundColor(0x00000000);
        close.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(close, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView sc = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 24));
        // Watch the touches without taking them: children still get their clicks.
        list.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, android.view.MotionEvent e) {
                int act = e.getActionMasked();
                if (act == android.view.MotionEvent.ACTION_DOWN) {
                    touching = true;
                } else if (act == android.view.MotionEvent.ACTION_UP
                        || act == android.view.MotionEvent.ACTION_CANCEL) {
                    touching = false;
                    if (renderPending) {
                        renderPending = false;
                        v.postDelayed(new Runnable() {
                            public void run() {
                                lastSig = "";
                                render();
                            }
                        }, 60);
                    }
                }
                return false;
            }
        });
        sc.addView(list);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        updateScreenButton();
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!waitingForOverlay && Settings.bubbleEnabled(this)
                && Settings.canDrawOverlays(this) && !BubbleService.running()) {
            // The update kept the wish but Android dropped the permission: restore it silently
            // once it is granted again.
            BubbleService.show(this);
        }
        if (waitingForOverlay) {
            waitingForOverlay = false;
            if (android.provider.Settings.canDrawOverlays(this)) {
                startBubble();
            } else {
                Toast.makeText(this, T.t("لسه مفيش إذن «الظهور فوق التطبيقات» — من غيره البابل مش هيظهر"),
                        Toast.LENGTH_LONG).show();
            }
        }
        lastSig = "";
        ui.removeCallbacks(refresh);
        ui.post(refresh);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(refresh);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        probes.shutdownNow();
        super.onDestroy();
    }

    private String signature() {
        StringBuilder sb = new StringBuilder();
        for (Sniffer.Found f : Sniffer.shared().listNewestFirst()) {
            MediaProbe p = ProbeCache.get(f.url);
            sb.append(f.url).append('#').append(p == null ? "-" : p.metaLine()).append('|');
        }
        for (DownloadRecord r : Downloads.get(this).all()) {
            sb.append(r.id).append(':').append(r.state).append(':').append(r.percent())
                    .append(':').append(r.done).append(':').append(r.liveSpeed())
                    .append(':').append(r.etaText()).append('|');
        }
        return sb.toString();
    }

    /**
     * A row is rebuilt from scratch on every progress tick. Rebuilding under a finger loses the
     * click: the view that took ACTION_DOWN is gone before ACTION_UP arrives, which is why pause
     * and cancel looked dead. Nothing is rebuilt while the list is being touched.
     */
    private boolean touching;
    private boolean renderPending;

    /**
     * A row is rebuilt from scratch on every progress tick, so a rebuild between ACTION_DOWN and
     * ACTION_UP destroys the button that was pressed and the click never completes. The activity
     * sees every touch before any view does, so nothing is rebuilt while a finger is down.
     */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        int a = ev.getActionMasked();
        if (a == android.view.MotionEvent.ACTION_DOWN) {
            touching = true;
        } else if (a == android.view.MotionEvent.ACTION_UP
                || a == android.view.MotionEvent.ACTION_CANCEL) {
            touching = false;
            if (renderPending) {
                renderPending = false;
                lastSig = "";
                ui.postDelayed(new Runnable() {
                    public void run() {
                        render();
                    }
                }, 80);
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void render() {
        if (touching) {
            renderPending = true;
            return;
        }
        updateScreenButton();
        if (teeBtn != null) {
            if (TeeSession.armed()) {
                teeBtn.setText(T.t("⏹  إيقاف وحفظ تسجيل المتصفح"));
                teeBtn.setBackground(Ui.roundStroke(Ui.CARD2, Ui.WARN, 14, this));
            } else {
                teeBtn.setText(T.t("🎬  تسجيل من داخل المتصفح (tee)"));
                teeBtn.setBackground(Ui.roundStroke(Ui.CARD2, Ui.ACCENT, 14, this));
            }
        }
        if (bubbleBtn != null) {
            boolean on = BubbleService.running();
            if (on) {
                bubbleBtn.setText(T.t("🎈  البابل العائم شغال — دوس لإخفائه"));
            } else if (Settings.bubbleEnabled(this) && !Settings.canDrawOverlays(this)) {
                bubbleBtn.setText(T.t("🎈  البابل متوقف — دوس لتفعيل إذن الظهور فوق التطبيقات"));
            } else {
                bubbleBtn.setText(T.t("🎈  البابل العائم فوق أي تطبيق"));
            }
            bubbleBtn.setBackground(Ui.roundStroke(Ui.CARD2, on ? Ui.OK : Ui.MUTED, 14, this));
        }
        if (teeHint != null) {
            String hint;
            if (TeeSession.armed()) {
                hint = TeeSession.note();
            } else if (Settings.teeSuggested(this)) {
                hint = T.t("الموقع رفض المانيفست قبل كده — جرّب التسجيل من داخل المتصفح.");
            } else {
                hint = T.t("بيسجل من طلبات المشغل نفسه: طلب واحد لكل مقطع، ونفس التوكن.");
            }
            teeHint.setText(hint == null ? "" : hint);
        }
        if (list == null) return;
        list.removeAllViews();

        String activeTab = Sniffer.activeTab;
        List<Sniffer.Found> found = new ArrayList<Sniffer.Found>();
        List<Sniffer.Found> otherTabs = new ArrayList<Sniffer.Found>();
        for (Sniffer.Found f : Sniffer.shared().listNewestFirst()) {
            boolean mine = activeTab.length() == 0 || f.tabId.length() == 0 || activeTab.equals(f.tabId);
            if (mine || showAllTabs) found.add(f);
            else otherTabs.add(f);
        }
        List<DownloadRecord> all = Downloads.get(this).all();
        List<DownloadRecord> active = new ArrayList<DownloadRecord>();
        List<DownloadRecord> done = new ArrayList<DownloadRecord>();
        List<DownloadRecord> failed = new ArrayList<DownloadRecord>();
        for (DownloadRecord r : all) {
            if (r.state == DownloadRecord.CANCELLED) continue;   // cancelled means gone
            if (r.state == DownloadRecord.RUNNING || r.state == DownloadRecord.QUEUED
                    || r.state == DownloadRecord.PAUSED) active.add(r);
            else if (r.state == DownloadRecord.DONE) done.add(r);
            else failed.add(r);
        }

        summary.setText(active.size() + T.t(" شغال · ") + done.size() + T.t(" خلص"));

        if (!active.isEmpty()) {
            section(T.t("شغال دلوقتي · ") + active.size(), Ui.ACCENT);
            for (DownloadRecord r : active) list.addView(downloadCard(r));
        }
        if (!done.isEmpty()) {
            section(T.t("محفوظة · ") + done.size(), Ui.OK);
            TextView folder = Ui.label(this, T.t("فتح مجلد الحفظ"), 12, Ui.ACCENT, false);
            folder.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 8));
            folder.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    openSaveFolder();
                }
            });
            list.addView(folder);
            for (DownloadRecord r : done) list.addView(downloadCard(r));
        }
        if (!failed.isEmpty()) {
            section(T.t("فشل · ") + failed.size(), Ui.ERR);
            for (DownloadRecord r : failed) list.addView(downloadCard(r));
        }
        if (all.isEmpty()) {
            TextView empty = Ui.label(this, T.t("مفيش تنزيلات لسه."), 13, Ui.MUTED, false);
            empty.setPadding(0, Ui.dp(this, 30), 0, 0);
            list.addView(empty);
        }
    }

    private void section(String text, int color) {
        TextView t = Ui.label(this, text, 13, color, true);
        t.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 6));
        list.addView(t);
    }

    private void probeIfNeeded(final Sniffer.Found f) {
        if (ProbeCache.get(f.url) != null) return;
        probes.submit(new Runnable() {
            public void run() {
                MediaProbe p = MediaProbe.probe(f.url, f.kind,
                        MediaSheet.headersFor(f.url, f.pageUrl, f));
                ProbeCache.put(f.url, p);
                ui.post(new Runnable() {
                    public void run() {
                        lastSig = "";
                    }
                });
            }
        });
    }

    private View mediaRow(final Sniffer.Found f) {
        final MediaProbe p = ProbeCache.get(f.url);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.roundStroke(Ui.CARD2, Ui.LINE, 12, this));
        int pad = Ui.dp(this, 10);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 8);
        row.setLayoutParams(lp);

        FrameLayout thumbWrap = new FrameLayout(this);
        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackgroundColor(0xFF000000);
        if (p != null && p.thumb != null) thumb.setImageBitmap(p.thumb);
        else {
            thumb.setImageResource(R.drawable.ic_media);
            thumb.setColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        }
        thumbWrap.addView(thumb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (Build.VERSION.SDK_INT >= 21) {
            thumbWrap.setClipToOutline(true);
            thumbWrap.setOutlineProvider(new ViewOutlineProvider() {
                public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(DownloadsActivity.this, 8));
                }
            });
        }
        row.addView(thumbWrap, new LinearLayout.LayoutParams(Ui.dp(this, 88), Ui.dp(this, 50)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 8), 0);
        String host = Naming.hostOf(f.url);
        TextView name = Ui.label(this, host.length() > 0 ? host : Naming.fromUrl(f.url), 13, Ui.TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);
        TextView meta = Ui.label(this, p == null ? T.t("بجيب المعاينة…") : p.metaLine(), 11, Ui.MUTED, false);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        meta.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(meta);
        if (f.tag != null && f.tag.length() > 0) {
            TextView tag = Ui.label(this, T.t("تاب: ") + f.tag, 9, Ui.ACCENT, false);
            tag.setSingleLine(true);
            col.addView(tag);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton dl = new ImageButton(this);
        dl.setImageResource(R.drawable.ic_download);
        dl.setBackgroundColor(0x00000000);
        dl.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        dl.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                MediaSheet.pick(DownloadsActivity.this, f, f.pageUrl, new MediaSheet.Listener() {
                    public void onPick(String url, int kind, String qualityLabel, String referer, String ua) {
                        startDownload(url, kind, qualityLabel, referer, ua);
                    }
                });
            }
        });
        row.addView(dl, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));

        if (p != null && p.live) {
            ImageButton rec = new ImageButton(this);
            rec.setImageResource(R.drawable.ic_record);
            rec.setBackgroundColor(0x00000000);
            rec.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
            rec.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (RecordService.isRecording()) {
                        RecordService.stop(DownloadsActivity.this);
                        Toast.makeText(DownloadsActivity.this, T.t("وقف التسجيل"), Toast.LENGTH_SHORT).show();
                    } else {
                        String cookie = "";
                        try {
                            cookie = android.webkit.CookieManager.getInstance().getCookie(f.url);
                        } catch (Exception ignored) { }
                        RecordService.start(DownloadsActivity.this, f.url, f.referer,
                                cookie == null ? "" : cookie, f.ua, Naming.fromUrl(f.url));
                        Toast.makeText(DownloadsActivity.this, T.t("بدأ التسجيل الحي"), Toast.LENGTH_SHORT).show();
                        lastSig = "";
                    }
                }
            });
            row.addView(rec, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        }
        return row;
    }

    void startDownload(String url, int kind, String qualityLabel, String referer, String ua) {
        String base = Naming.fromUrl(url);
        DownloadService.start(this, url, referer, "", base, kind,
                qualityLabel == null ? "" : qualityLabel, ua);
        Toast.makeText(this, T.t("بدأ التحميل"), Toast.LENGTH_SHORT).show();
        lastSig = "";
    }

    /** Long-press on any row, success or failure, gives the diagnostic and the media report. */
    private void showRowSheet(final DownloadRecord r) {
        final String report = mediaReport(r);
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("التشخيص"))
                .setMessage(report)
                .setPositiveButton(T.t("نسخ التشخيص"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        copyDiagnostics(r);
                    }
                })
                .setNeutralButton(T.t("نسخ التقرير"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        try {
                            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                    getSystemService(CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(android.content.ClipData.newPlainText("report", report));
                                Toast.makeText(DownloadsActivity.this, T.t("اتنسخ التقرير"),
                                        Toast.LENGTH_SHORT).show();
                            }
                        } catch (Exception ignored) { }
                    }
                })
                .setNegativeButton(T.t("إغلاق"), null)
                .show();
    }

    /** Size, duration, resolution, track counts and frames read, straight from the file. */
    private String mediaReport(DownloadRecord r) {
        StringBuilder sb = new StringBuilder();
        sb.append(r.fileName == null || r.fileName.length() == 0 ? T.t("(بدون اسم)") : r.fileName);
        sb.append("\n");
        sb.append(T.t("الحالة: ")).append(r.state == DownloadRecord.DONE ? T.t("تم") : T.t("فشل")).append("\n");
        if (r.error != null && r.error.length() > 0) sb.append(T.t("السبب: ")).append(r.error).append("\n");
        String p = r.localPath;
        if (p != null && p.length() > 0) {
            java.io.File f = new java.io.File(p);
            sb.append(OutputCheck.report(f)).append("\n");
            sb.append(T.t("فريمات مقروءة: ")).append(OutputCheck.videoFrames(f)).append("\n");
            sb.append(OutputCheck.sniff(f)).append("\n");
        } else {
            sb.append(T.t("مفيش ملف محفوظ على الجهاز\n"));
        }
        if (r.diagStatus != null && r.diagStatus.length() > 0) {
            sb.append(T.t("تشخيص: ")).append(r.diagStatus).append("\n");
        }
        return sb.toString();
    }

    /** Retry a failed or paused row: queue it locally at once, then let the service take over. */
    private void retryDownload(final DownloadRecord r) {
        r.state = DownloadRecord.QUEUED;
        r.error = "";
        r.speed = 0;
        Downloads.get(this).changed();
        lastSig = "";
        render();
        DownloadService.resume(this, r.id);
    }

    private void toast(String msg) {
        try {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) { }
    }

    private View downloadCard(final DownloadRecord r) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.roundStroke(Ui.CARD2, Ui.LINE, 12, this));
        int pad = Ui.dp(this, 12);
        box.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 8);
        box.setLayoutParams(lp);
        box.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                showRowSheet(r);
                return true;
            }
        });

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView name = Ui.label(this, r.fileName == null || r.fileName.isEmpty()
                ? Naming.fromUrl(r.url) : r.fileName, 13, Ui.TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(name);
        int color = Ui.MUTED;
        if (r.state == DownloadRecord.DONE) color = Ui.OK;
        else if (r.state == DownloadRecord.ERROR) color = Ui.ERR;
        else if (r.state == DownloadRecord.RUNNING) color = Ui.ACCENT;
        TextView status = Ui.label(this, r.statusLine(), 11, color, false);
        status.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(status);
        top.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (r.state == DownloadRecord.RUNNING || r.state == DownloadRecord.QUEUED) {
            top.addView(iconBtn(R.drawable.ic_pause, Ui.ACCENT, new View.OnClickListener() {
                public void onClick(View v) {
                    // Local first: the tap must show a play icon immediately, then the service
                    // confirms and the next render reads its state.
                    r.state = DownloadRecord.PAUSED;
                    r.speed = 0;
                    Downloads.get(DownloadsActivity.this).changed();
                    lastSig = "";
                    render();
                    DownloadService.pause(DownloadsActivity.this, r.id);
                }
            }));
        } else if (r.state == DownloadRecord.PAUSED || r.state == DownloadRecord.ERROR) {
            if (r.state == DownloadRecord.ERROR) {
                // A failed row says «إعادة المحاولة» in words: a play glyph on a failure is a guess.
                TextView retry = Ui.label(this, T.t("إعادة المحاولة"), 12, Ui.ACCENT, true);
                retry.setGravity(Gravity.CENTER);
                retry.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
                retry.setBackground(Ui.roundStroke(Ui.CARD, Ui.ACCENT, 12, this));
                retry.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        retryDownload(r);
                    }
                });
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 40));
                rlp.setMarginStart(Ui.dp(this, 4));
                top.addView(retry, rlp);
            } else {
                top.addView(iconBtn(R.drawable.ic_play, Ui.ACCENT, new View.OnClickListener() {
                    public void onClick(View v) {
                        retryDownload(r);
                    }
                }));
            }
        }
        if (r.state == DownloadRecord.DONE) {
            box.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    openFile(r);
                }
            });
            top.addView(iconBtn(R.drawable.ic_play, Ui.ACCENT, new View.OnClickListener() {
                public void onClick(View v) {
                    openFile(r);
                }
            }));
            top.addView(iconBtn(R.drawable.ic_share, Ui.TEXT, new View.OnClickListener() {
                public void onClick(View v) {
                    shareFile(r);
                }
            }));
            if (r.fileName != null && r.fileName.toLowerCase().endsWith(".ts")) {
                top.addView(iconBtn(R.drawable.ic_refresh, Ui.ACCENT, new View.OnClickListener() {
                    public void onClick(View v) {
                        convertToMp4(r);
                    }
                }));
            }
            top.addView(iconBtn(R.drawable.ic_remove_row, Ui.TEXT, new View.OnClickListener() {
                public void onClick(View v) {
                    Downloads.get(DownloadsActivity.this).remove(r.id);
                    lastSig = "";
                    render();
                }
            }));
            top.addView(iconBtn(R.drawable.ic_delete, Ui.ERR, new View.OnClickListener() {
                public void onClick(View v) {
                    confirmDeleteFile(r);
                }
            }));
        }
        if (r.isActive() || r.state == DownloadRecord.PAUSED) {
            top.addView(iconBtn(R.drawable.ic_close, Ui.ERR, new View.OnClickListener() {
                public void onClick(View v) {
                    // Tell the service first (it needs the record's id for its temp files), then
                    // take the row away in the same tap.
                    DownloadService.cancel(DownloadsActivity.this, r.id);
                    Downloads.get(DownloadsActivity.this).remove(r.id);
                    lastSig = "";
                    render();
                }
            }));
        } else {
            top.addView(iconBtn(R.drawable.ic_delete, Ui.ERR, new View.OnClickListener() {
                public void onClick(View v) {
                    // Any row: failed, cancelled or done. Remove, then repaint right here instead
                    // of waiting for the next tick.
                    Downloads.get(DownloadsActivity.this).remove(r.id);
                    lastSig = "";
                    render();
                    toast(T.t("اتشال من القايمة"));
                }
            }));
        }
        box.addView(top);

        // How far the download got: a bar, a percentage, and the bytes/segments so far.
        if (r.isActive() || r.state == DownloadRecord.PAUSED) {
            int pct = r.percent();
            LinearLayout bar = new LinearLayout(this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(0, Ui.dp(this, 9), 0, 0);
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress(pct);
            try {
                pb.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
                pb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.LINE));
            } catch (Throwable ignored) { }
            bar.addView(pb, new LinearLayout.LayoutParams(0, Ui.dp(this, 7), 1f));
            TextView pctText = Ui.label(this, pct + "%", 11, Ui.ACCENT, true);
            pctText.setPadding(Ui.dp(this, 8), 0, 0, 0);
            bar.addView(pctText);
            box.addView(bar);

            String where;
            if (r.kind == M3u8.KIND_HLS && r.segTotal > 0) {
                where = T.isEn()
                        ? r.segDone + " of " + r.segTotal + " segments"
                        + (r.total > 0 ? " · " + Naming.prettySize(r.done) + " of "
                        + Naming.prettySize(r.total) : "")
                        : T.t("مقطع ") + r.segDone + T.t(" من ") + r.segTotal
                        + (r.total > 0 ? " · " + Naming.prettySize(r.done) + T.t(" من ")
                        + Naming.prettySize(r.total) : "");
            } else if (r.total > 0) {
                where = T.isEn()
                        ? Naming.prettySize(r.done) + " of " + Naming.prettySize(r.total)
                        + " · " + Naming.prettySize(Math.max(0, r.total - r.done)) + " left"
                        : Naming.prettySize(r.done) + T.t(" من ") + Naming.prettySize(r.total)
                        + " · " + T.t("فاضل ") + Naming.prettySize(Math.max(0, r.total - r.done));
            } else {
                where = T.isEn()
                        ? Naming.prettySize(r.done) + " downloaded so far"
                        : Naming.prettySize(r.done) + T.t(" نزل لحد دلوقتي");
            }
            TextView whereLine = Ui.label(this, where, 10, Ui.MUTED, false);
            whereLine.setPadding(0, Ui.dp(this, 4), 0, 0);
            box.addView(whereLine);
        }

        if (r.state == DownloadRecord.ERROR) {
            TextView diag = Ui.label(this, T.t("نسخ التشخيص"), 12, Ui.WARN, true);
            diag.setPadding(0, Ui.dp(this, 8), 0, 0);
            diag.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    copyDiagnostics(r);
                }
            });
            box.addView(diag);

        }

        if (r.state == DownloadRecord.DONE) {
            String where = r.localPath == null || r.localPath.length() == 0
                    ? T.t("المسار مش متسجل — افتح مجلد الحفظ") : r.localPath;
            TextView pathLine = Ui.label(this, "📁 " + where, 10, Ui.MUTED, false);
            pathLine.setSingleLine(true);
            pathLine.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            pathLine.setPadding(0, Ui.dp(this, 6), 0, 0);
            box.addView(pathLine);

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(0, Ui.dp(this, 6), 0, 0);
            TextView open = Ui.label(this, T.t("فتح"), 12, Ui.ACCENT, true);
            open.setPadding(0, Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4));
            open.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    openFile(r);
                }
            });
            actions.addView(open);
            TextView copy = Ui.label(this, T.t("نسخ المسار"), 12, Ui.MUTED, false);
            copy.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
            copy.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    copyPath(r);
                }
            });
            actions.addView(copy);
            box.addView(actions);
        }

        if (r.state == DownloadRecord.RUNNING || r.state == DownloadRecord.PAUSED
                || r.state == DownloadRecord.QUEUED) {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress(r.percent());
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 4));
            plp.topMargin = Ui.dp(this, 8);
            box.addView(pb, plp);
        }
        return box;
    }

    private ImageButton iconBtn(int res, View.OnClickListener l) {
        return iconBtn(res, Ui.TEXT, l);
    }

    /**
     * A row action. The icons ship as dark silhouettes now, and the colour here decides what the
     * eye sees: teal for play/pause, red for cancel/delete, ink for everything else. 44dp is a
     * real touch target, not a 36dp one.
     */
    private ImageButton iconBtn(int res, int color, View.OnClickListener l) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(res);
        b.setBackgroundColor(0x00000000);
        b.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
        b.setPadding(Ui.dp(this, 9), Ui.dp(this, 9), Ui.dp(this, 9), Ui.dp(this, 9));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        return b;
    }

    /** A failed tee attempt must leave a row, so its diagnostic can be copied and sent. */
    private void addTeeFailureRow(String error) {
        DownloadRecord r = new DownloadRecord();
        r.url = TeeSession.lastUrl();
        r.referer = TeeSession.pageUrl();
        r.kind = M3u8.KIND_HLS;
        r.state = DownloadRecord.ERROR;
        r.error = error == null ? T.t("التسجيل من المتصفح فشل") : error;
        r.diagPage = TeeSession.pageUrl();
        r.diagManifest = TeeSession.lastUrl();
        r.diagStatus = TeeSession.refStatus();
        r.diagHeaders = TeeSession.refHeaders();
        r.diagSource = "network";
        r.fileName = T.t("تسجيل من المتصفح ") + Naming.stamp();
        Downloads.get(this).add(r);
        render();
    }

    /** The floating control over other apps: the one-time overlay permission, then show/hide. */
    private boolean waitingForOverlay;

    /** Proves the encoder/muxer without the projection: a moving pattern for 3 seconds. */
    private void runSelfTest() {
        final java.io.File out = new java.io.File(getCacheDir(),
                "selftest-" + System.currentTimeMillis() + ".mp4");
        Toast.makeText(this, T.t("بيختبر المسجل 3 ثواني…"), Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            public void run() {
                final String bad = RecorderSelfTest.run(DownloadsActivity.this, out, 1280, 720);
                final String report = bad == null
                        ? T.t("المسجل سليم · MediaCodec+Muxer · ") + OutputCheck.report(out)
                        : bad;
                if (bad != null && out.exists()) out.delete();
                ui.post(new Runnable() {
                    public void run() {
                        DownloadRecord r = new DownloadRecord();
                        r.kind = M3u8.KIND_FILE;
                        r.fileName = T.t("اختبار المسجل 1 (GL)");
                        if (bad == null) {
                            r.state = DownloadRecord.DONE;
                            r.note = report;
                            r.localPath = out.getAbsolutePath();
                        } else {
                            r.state = DownloadRecord.ERROR;
                            r.error = T.t("اختبار 1 فشل: ") + report;
                        }
                        Downloads.get(DownloadsActivity.this).add(r);
                        render();
                    }
                });
            }
        }, "self-test").start();
    }

    /** ColorOS/Realme UI kill background work: send the user to the two switches that matter. */
    private void showOemHelp() {
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("عشان التسجيل يفضل شغال (Realme/ColorOS)"))
                .setMessage(T.t("Realme UI بيقفل خدمات الخلفية بسرعة. محتاج حاجتين:\n")
                        + T.t("1) استثناء التطبيق من توفير الطاقة.\n")
                        + T.t("2) السماح بالتشغيل التلقائي / النشاط في الخلفية من إعدادات الجهاز."))
                .setPositiveButton(T.t("توفير الطاقة"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        // No battery-optimization permission: open the system list and let the
                        // user pick Surf themselves.
                        try {
                            startActivity(new Intent(
                                    android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                        } catch (Exception ignored) { }
                    }
                })
                .setNeutralButton(T.t("إعدادات التطبيق"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        try {
                            startActivity(new Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse("package:" + getPackageName())));
                        } catch (Exception ignored) { }
                    }
                })
                .setNegativeButton(T.t("إغلاق"), null)
                .show();
    }

    /** Second self-test: MediaCodec + MediaMuxer only, no GL and no projection. */
    private void runMuxerSelfTest() {
        final java.io.File out = new java.io.File(getCacheDir(),
                "muxertest-" + System.currentTimeMillis() + ".mp4");
        Toast.makeText(this, T.t("بيختبر الماكسّر 2 ثانية…"), Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            public void run() {
                final String bad = MuxerSelfTest.run(out);
                final String report = bad == null ? T.t("الماكسّر سليم · ") + OutputCheck.report(out) : bad;
                if (bad != null && out.exists()) out.delete();
                ui.post(new Runnable() {
                    public void run() {
                        DownloadRecord r = new DownloadRecord();
                        r.kind = M3u8.KIND_FILE;
                        r.fileName = T.t("اختبار المسجل 2 (بدون GL)");
                        if (bad == null) {
                            r.state = DownloadRecord.DONE;
                            r.note = report;
                            r.localPath = out.getAbsolutePath();
                        } else {
                            r.state = DownloadRecord.ERROR;
                            r.error = T.t("اختبار 2 فشل: ") + report;
                        }
                        Downloads.get(DownloadsActivity.this).add(r);
                        render();
                    }
                });
            }
        }, "muxer-test").start();
    }

    private void startBubble() {
        BubbleService.lastError = "";
        try {
            BubbleService.show(this);
        } catch (Throwable e) {
            BubbleService.lastError = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
        }
        ui.postDelayed(new Runnable() {
            public void run() {
                if (BubbleService.running()) {
                    Toast.makeText(DownloadsActivity.this,
                            T.t("البابل اشتغل — افتح كروم وهتلاقيه فوق الشاشة"), Toast.LENGTH_LONG).show();
                } else {
                    String e = BubbleService.lastError;
                    Toast.makeText(DownloadsActivity.this,
                            T.t("البابل مشتغلش") + (e.length() > 0 ? ": " + e : T.t(" — جرّب تفتح الإذن تاني"))
                                    + "\n" + BubbleService.status(),
                            Toast.LENGTH_LONG).show();
                }
                render();
            }
        }, 700);
    }

    private void toggleBubble() {
        if (!android.provider.Settings.canDrawOverlays(this)) {
            waitingForOverlay = true;
            Toast.makeText(this, T.t("محتاج إذن «الظهور فوق التطبيقات» مرة واحدة عشان البابل يشتغل مع المتصفح"),
                    Toast.LENGTH_LONG).show();
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, T.t("مش قادر أفتح شاشة الإذن"), Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (BubbleService.running()) {
            BubbleService.hide(this);
            Toast.makeText(this, T.t("البابل اتقفل"), Toast.LENGTH_SHORT).show();
            render();
        } else {
            startBubble();
        }
    }

    /** Same output check for a browser tee recording before it is called saved. */
    private void checkTeeOutput(File f) throws Exception {
        String bad = OutputCheck.problem(f);
        if (bad != null) {
            String sniff = OutputCheck.sniff(f);
            f.delete();
            throw new Exception(bad + " · " + sniff);
        }
    }

    private void toggleTee() {
        if (TeeSession.armed()) {
            try {
                File f = TeeSession.finish();
                checkTeeOutput(f);
                String name = SavePlan.recordingName(T.t("تسجيل من المتصفح ") + Naming.stamp(), true);
                Publish.Saved saved = Publish.save(this, f, name);
                if (saved.ok) {
                    Toast.makeText(this, T.t("اتحفظ: ") + name, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, T.t("مش اتخزّن: ") + saved.error, Toast.LENGTH_LONG).show();
                }
            } catch (Exception e) {
                String m = e.getMessage() == null ? T.t("مفيش تسجيل") : e.getMessage();
                if (TeeSession.playerRefused()) {
                    m = T.t("المتصفح نفسه اترفض من السيرفر — الموقع رافض الجهاز أو المنطقة");
                }
                addTeeFailureRow(m);
                Toast.makeText(this, m + T.t(" · من صف الفشل: نسخ التشخيص"), Toast.LENGTH_LONG).show();
            }
            render();
            return;
        }
        try {
            File tmp = new File(getCacheDir(), "tee-" + System.currentTimeMillis() + ".ts");
            TeeSession.arm(tmp, "", "");
            Toast.makeText(this, T.t("افتح البث في المتصفح وشغّله — هيسجل من طلبات المشغل نفسه. اضغط الزر تاني للإيقاف."),
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, T.t("مش قادر أبدأ: ") + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        render();
    }

    private void updateScreenButton() {
        if (screenBtn == null) return;
        if (ScreenRecordService.recording) {
            long secs = Math.max(0, System.currentTimeMillis() - ScreenRecordService.startedAtMs) / 1000;
            screenBtn.setText(T.t("⏹  إيقاف التسجيل · ") + Naming.prettyDuration(secs * 1000));
            screenBtn.setBackground(Ui.round(Ui.WARN, 14, this));
        } else {
            screenBtn.setText(T.t("⏺  تسجيل الشاشة") + (rectSizeNote()));
            screenBtn.setBackground(Ui.round(Ui.ACCENT, 14, this));
        }
    }

    private static final int REQ_PROJECTION = 91;
    private static final int REQ_MIC = 92;
    private int pendingAudioMode = Settings.AUDIO_APP;

    /** Ask for the audio choice, then for the one-time screen capture consent. */
    private void startScreenRecording() {
        if (ScreenRecordService.recording) {
            ScreenRecordService.stop(this);
            return;
        }
        final int[] modes = {Settings.AUDIO_APP, Settings.AUDIO_MIC, Settings.AUDIO_NONE};
        String[] labels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) labels[i] = Settings.screenAudioLabel(modes[i]);
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("تسجيل الشاشة — الصوت"))
                .setItems(labels, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        pendingAudioMode = modes[which];
                        Settings.setScreenAudio(DownloadsActivity.this, pendingAudioMode);
                        if (pendingAudioMode == Settings.AUDIO_MIC
                                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                                        != PackageManager.PERMISSION_GRANTED) {
                            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                                    REQ_MIC);
                            return;
                        }
                        askProjection();
                    }
                })
                .setNegativeButton(T.t("إلغاء"), null)
                .show();
    }

    private void askProjection() {
        try {
            new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                    .setTitle(T.t("قبل الموافقة"))
                    .setMessage(T.t("في شاشة الموافقة الجاية اختار «الشاشة بالكامل» (Entire screen). ")
                            + T.t("لو اخترت تطبيق واحد بس، التسجيل مش هيلقط أي حاجة."))
                    .setPositiveButton(T.t("تمام"), new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface d, int w) {
                            launchProjection();
                        }
                    })
                    .setNegativeButton(T.t("إلغاء"), null)
                    .show();
        } catch (Exception e) {
            launchProjection();
        }
    }

    private void launchProjection() {
        try {
            MediaProjectionManager mgr = (MediaProjectionManager)
                    getSystemService(MEDIA_PROJECTION_SERVICE);
            if (mgr == null) {
                Toast.makeText(this, T.t("الجهاز ده مش بيدعم تسجيل الشاشة"), Toast.LENGTH_LONG).show();
                return;
            }
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                try {
                    startActivityForResult(mgr.createScreenCaptureIntent(
                            android.media.projection.MediaProjectionConfig
                                    .createConfigForDefaultDisplay()), REQ_PROJECTION);
                    return;
                } catch (Throwable ignored) {
                    // Fall back to the normal picker below.
                }
            }
            startActivityForResult(mgr.createScreenCaptureIntent(), REQ_PROJECTION);
        } catch (Exception e) {
            Toast.makeText(this, T.t("مش قادر أطلب موافقة تسجيل الشاشة"), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_MIC) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                askProjection();
            } else {
                pendingAudioMode = Settings.AUDIO_NONE;
                Settings.setScreenAudio(this, pendingAudioMode);
                Toast.makeText(this, T.t("من غير إذن المايك هنسجل بصوت ساكت"), Toast.LENGTH_LONG).show();
                askProjection();
            }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PROJECTION) {
            if (res == RESULT_OK && data != null) {
                Intent hop = new Intent(this, StartRecorderActivity.class);
                hop.putExtra("consent", data);
                hop.putExtra("audio", pendingAudioMode);
                startActivity(hop);
                lastSig = "";
                Toast.makeText(this, T.t("بدأ تسجيل الشاشة"), Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, T.t("لازم توافق على تسجيل الشاشة عشان يبدأ"),
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    /** One tap gives a block he can paste, with no personal data beyond the URLs involved. */
    private void copyDiagnostics(DownloadRecord r) {
        String version = "";
        String androidVer = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) { }
        try {
            androidVer = android.os.Build.VERSION.RELEASE + " (API "
                    + android.os.Build.VERSION.SDK_INT + ")";
        } catch (Exception ignored) { }
        String block = Diagnostics.build(r.diagPage, r.diagManifest, r.diagStatus,
                r.diagHeaders, Diagnostics.source(r.diagSource), version, androidVer,
                r.error == null ? "" : r.error);
        try {
            int own = AdBlocker.get(this).blockedFirstParty();
            block = block + BubbleService.status() + "\n"
                    + PageScripts.summary() + "\n"
                    + "blocked_own_site: " + own + " (لازم تكون صفر)\n"
                    + "page_site: " + AdBlocker.get(this).pageSite() + "\n";
        } catch (Exception ignored) { }
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("vidgrab-diag", block));
                Toast.makeText(this, T.t("اتنسخ التشخيص — ابعته زي ما هو (فيه روابط الصفحة والبث بس)"),
                        Toast.LENGTH_LONG).show();
                return;
            }
        } catch (Exception ignored) { }
        Toast.makeText(this, block, Toast.LENGTH_LONG).show();
    }

    private void copyPath(DownloadRecord r) {
        String where = r.localPath == null || r.localPath.length() == 0 ? r.path : r.localPath;
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("path", where));
                Toast.makeText(this, T.t("اتنسخ المسار"), Toast.LENGTH_SHORT).show();
                return;
            }
        } catch (Exception ignored) { }
        Toast.makeText(this, where, Toast.LENGTH_LONG).show();
    }

    /** Delete the downloaded file from the phone, and its row with it. */
    private void confirmDeleteFile(final DownloadRecord r) {
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("امسح الملف من الجهاز؟"))
                .setMessage(T.t("الملف هيتشال من التليفون، ومش هيرجع."))
                .setPositiveButton(T.t("امسح"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        deleteFile(r);
                    }
                })
                .setNegativeButton(T.t("إلغاء"), null)
                .show();
    }

    private void deleteFile(final DownloadRecord r) {
        boolean gone = false;
        try {
            if (r.localPath != null && r.localPath.length() > 0) {
                File f = new File(r.localPath);
                if (f.exists()) gone = f.delete();
            }
            if (!gone && r.path != null && r.path.length() > 0) {
                File f = new File(r.path);
                if (f.exists()) gone = f.delete();
            }
        } catch (Throwable ignored) { }
        Downloads.get(this).remove(r.id);
        lastSig = "";
        render();
        Toast.makeText(this, gone ? T.t("الملف اتمسح") : T.t("مش لاقي الملف — اتمسح السجل بس"),
                Toast.LENGTH_SHORT).show();
    }

    private void openSaveFolder() {
        String[] dirs = {SavePlan.VIDEO_DIR, SavePlan.AUDIO_DIR, SavePlan.FILE_DIR};
        for (String dir : dirs) {
            try {
                String doc = "content://com.android.externalstorage.documents/document/primary%3A"
                        + dir.replace("/", "%2F");
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(Uri.parse(doc), "vnd.android.document/directory");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            } catch (Exception ignored) { }
        }
        Toast.makeText(this, T.t("افتح مدير الملفات وشوف مجلد ") + SavePlan.VIDEO_DIR,
                Toast.LENGTH_LONG).show();
    }

    private void openFile(final DownloadRecord r) {
        String name = r.fileName == null ? "" : r.fileName;
        // An installer is the one file we never open on a single tap.
        if (name.toLowerCase(java.util.Locale.US).endsWith(".apk")) {
            new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                    .setTitle(T.t("ملف تثبيت تطبيق"))
                    .setMessage(T.t("الملف ده هيثبّت تطبيق على تليفونك. Surf مش بيفحص الملفات ")
                            + "ومش بيضمن إنها آمنة — افتحه بس لو واثق في المصدر.\n\n"
                            + name)
                    .setPositiveButton(T.t("افتح على مسؤوليتي"), new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface d, int w) {
                            openFileNow(r);
                        }
                    })
                    .setNegativeButton(T.t("إلغاء"), null)
                    .show();
            return;
        }
        openFileNow(r);
    }

    private void openFileNow(DownloadRecord r) {
        String name = r.fileName == null ? "" : r.fileName;
        if (r.localPath != null && r.localPath.length() > 0) name = r.localPath;
        String mime = Publish.mimeFor(name);
        String uri = r.path == null ? "" : r.path;
        if (uri.length() == 0 && r.localPath != null && r.localPath.length() > 0) {
            try {
                uri = FileShareProvider.uriFor(new File(r.localPath)).toString();
            } catch (Exception ignored) { }
        }
        if (uri.length() > 0) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(Uri.parse(uri), mime);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            } catch (Exception ignored) { }
            try {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(Uri.parse(uri), "*/*");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            } catch (Exception ignored) { }
        }
        String where = r.localPath == null || r.localPath.length() == 0 ? T.t("المسار مش متسجل") : r.localPath;
        Toast.makeText(this, T.t("مفيش تطبيق يفتح النوع ده · ") + where, Toast.LENGTH_LONG).show();
    }

    /** Copies the saved .ts out of MediaStore, remuxes it to MP4, publishes the MP4, keeps the .ts. */
    private void convertToMp4(final DownloadRecord r) {
        final DownloadRecord job = new DownloadRecord();
        job.kind = M3u8.KIND_FILE;
        job.state = DownloadRecord.RUNNING;
        job.fileName = Naming.withExtension(Naming.stripExt(r.fileName), "mp4");
        job.note = T.t("تحويل 0%");
        Downloads.get(this).add(job);
        lastSig = "";

        new Thread(new Runnable() {
            public void run() {
                File ts = new File(getCacheDir(), "conv_" + job.id + ".ts");
                File mp4 = new File(getCacheDir(), "conv_" + job.id + ".mp4");
                String error = null;
                try {
                    InputStream in = getContentResolver().openInputStream(Uri.parse(r.path));
                    if (in == null) throw new Exception(T.t("مش قادر أقرا الملف"));
                    OutputStream os = new FileOutputStream(ts);
                    byte[] buf = new byte[131072];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    in.close();
                    os.close();

                    Remuxer.Result res = Remuxer.remux(ts, mp4, new Remuxer.Progress() {
                        public void onProgress(int percent) {
                            job.note = T.t("تحويل ") + percent + "%";
                            Downloads.get(DownloadsActivity.this).tick();
                        }
                    });
                    if (!res.ok) {
                        error = res.message;
                    } else {
                        Publish.Saved saved = Publish.save(DownloadsActivity.this, mp4, job.fileName);
                        if (!saved.ok) throw new Exception(saved.error);
                        job.path = saved.uri;
                        job.localPath = saved.path;
                        job.fileName = new File(saved.path).getName();
                        job.state = DownloadRecord.DONE;
                        job.total = saved.size > 0 ? saved.size : mp4.length();
                        job.note = T.t("MP4 · من ") + r.fileName;
                    }
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                } finally {
                    if (ts.exists()) ts.delete();
                    if (mp4.exists()) mp4.delete();
                }
                if (error != null) {
                    job.state = DownloadRecord.ERROR;
                    job.error = T.t("التحويل فشل: ") + error + T.t(" — ملف الـTS زي ما هو");
                }
                Downloads.get(DownloadsActivity.this).changed();
                final String msg = error == null ? T.t("اتحوّل لـMP4") : T.t("التحويل فشل، ملف الـTS محفوظ");
                ui.post(new Runnable() {
                    public void run() {
                        Toast.makeText(DownloadsActivity.this, msg, Toast.LENGTH_SHORT).show();
                        lastSig = "";
                    }
                });
            }
        }).start();
    }

    private void shareFile(DownloadRecord r) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(Publish.mimeFor(r.fileName));
            i.putExtra(Intent.EXTRA_STREAM, Uri.parse(r.path));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, T.t("ابعت الملف")));
        } catch (Exception e) {
            Toast.makeText(this, T.t("مش قادر أشارك الملف"), Toast.LENGTH_SHORT).show();
        }
    }
}



