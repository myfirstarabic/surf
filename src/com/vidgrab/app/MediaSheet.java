package com.vidgrab.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lists detected media with a thumbnail, duration, size and resolution, sorted by
 * length/size, and previews a candidate before downloading it.
 */
public class MediaSheet {

    public interface Listener {
        void onPick(String url, int kind, String qualityLabel, String referer, String ua);
    }

    public static void show(final Activity act, final Sniffer sniffer, final String pageUrl,
                            final Listener l) {
        final Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.round(Ui.CARD, 18, act));
        int pad = Ui.dp(act, 16);
        root.setPadding(pad, pad, pad, Ui.dp(act, 10));

        root.addView(Ui.label(act, T.t("الفيديوهات في الصفحة"), 17, Ui.TEXT, true));
        final TextView status = Ui.label(act, T.t("بجيب المعاينات…"), 12, Ui.MUTED, false);
        status.setPadding(0, Ui.dp(act, 4), 0, Ui.dp(act, 8));
        root.addView(status);

        final ScrollView sc = new ScrollView(act);
        final LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        sc.addView(list, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView close = Ui.label(act, T.t("إغلاق"), 14, Ui.MUTED, false);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, Ui.dp(act, 10), 0, Ui.dp(act, 4));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                d.dismiss();
            }
        });
        root.addView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        d.setContentView(root);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (act.getResources().getDisplayMetrics().widthPixels * 0.94);
            int height = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.78);
            w.setLayout(width, height);
        }

        String activeTab = Sniffer.activeTab;
        final List<Sniffer.Found> items = activeTab.length() == 0
                ? sniffer.listNewestFirst() : sniffer.forTab(activeTab);
        final List<Sniffer.Found> fallback = items.isEmpty() ? sniffer.listNewestFirst() : items;
        final Map<String, MediaProbe> results =
                Collections.synchronizedMap(new LinkedHashMap<String, MediaProbe>());
        final Handler ui = new Handler(Looper.getMainLooper());
        final boolean[] rendered = new boolean[]{false};
        final int[] remaining = new int[]{items.size()};

        final Runnable paint = new Runnable() {
            public void run() {
                if (rendered[0]) return;
                rendered[0] = true;
                renderList(act, list, items, results, pageUrl, l, d);
                if (items.isEmpty()) {
                    status.setText(T.t("مفيش فيديو اتكشف لسه"));
                } else {
                    status.setText(items.size() + T.t(" نتيجة · مرتبة بالأطول/الأكبر الأول · دوس على الصورة تعاين"));
                }
            }
        };

        // First paint straight away with placeholders, then again when probes land.
        renderList(act, list, items, results, pageUrl, l, d);
        ui.postDelayed(new Runnable() {
            public void run() {
                rendered[0] = false;
                paint.run();
            }
        }, 12000);

        ExecutorService pool = Executors.newFixedThreadPool(3);
        for (final Sniffer.Found f : items) {
            pool.submit(new Runnable() {
                public void run() {
                    MediaProbe cached = ProbeCache.get(f.url);
                    final MediaProbe p = cached != null ? cached
                            : MediaProbe.probe(f.url, f.kind, headersFor(f.url, pageUrl));
                    ProbeCache.put(f.url, p);
                    results.put(f.url, p);
                    ui.post(new Runnable() {
                        public void run() {
                            remaining[0]--;
                            int done = items.size() - remaining[0];
                            if (!rendered[0]) {
                                status.setText(T.t("بجيب المعاينات… ") + done + "/" + items.size());
                            }
                            if (remaining[0] <= 0) paint.run();
                        }
                    });
                }
            });
        }
        pool.shutdown();

        d.show();
    }

    static Map<String, String> headersFor(String url, String pageUrl) {
        return headersFor(url, pageUrl, null);
    }

    /** Uses the headers the page actually sent for this URL, falling back to the page itself. */
    static Map<String, String> headersFor(String url, String pageUrl, Sniffer.Found f) {
        String cookie = "";
        try {
            cookie = CookieManager.getInstance().getCookie(url);
        } catch (Exception ignored) { }
        String referer = f != null && f.referer.length() > 0 ? f.referer
                : (pageUrl == null || pageUrl.length() == 0 ? url : pageUrl);
        Map<String, String> h = Http.headers(cookie == null ? "" : cookie, referer);
        if (f != null && f.ua.length() > 0) h.put("User-Agent", f.ua);
        return h;
    }

    private static void renderList(final Activity act, LinearLayout list, List<Sniffer.Found> items,
                                   Map<String, MediaProbe> results, final String pageUrl,
                                   final Listener l, final Dialog d) {
        list.removeAllViews();
        if (items.isEmpty()) {
            TextView empty = Ui.label(act, T.t("مفيش حاجة اتكشفت لسه.\nشغّل الفيديو في الصفحة واستنى ثانيتين."),
                    13, Ui.MUTED, false);
            empty.setPadding(0, Ui.dp(act, 20), 0, Ui.dp(act, 20));
            list.addView(empty);
            return;
        }
        List<Sniffer.Found> sorted = new ArrayList<Sniffer.Found>(items);
        Collections.sort(sorted, new Comparator<Sniffer.Found>() {
            public int compare(Sniffer.Found a, Sniffer.Found b) {
                MediaProbe pa = results.get(a.url);
                MediaProbe pb = results.get(b.url);
                long da = pa == null ? -1 : pa.durationMs;
                long db = pb == null ? -1 : pb.durationMs;
                if (da != db) return da < db ? 1 : -1;
                long sa = pa == null ? -1 : pa.sizeBytes;
                long sb = pb == null ? -1 : pb.sizeBytes;
                if (sa != sb) return sa < sb ? 1 : -1;
                return 0;
            }
        });

        String biggest = null;
        long biggestSize = -1;
        for (Sniffer.Found f : sorted) {
            MediaProbe p = results.get(f.url);
            if (p != null && p.sizeBytes > biggestSize) {
                biggestSize = p.sizeBytes;
                biggest = f.url;
            }
        }

        for (final Sniffer.Found f : sorted) {
            final MediaProbe p = results.get(f.url);
            final boolean largest = f.url.equals(biggest) && sorted.size() > 1;
            list.addView(row(act, f, p, pageUrl, l, d, largest));
        }
    }

    private static View row(final Activity act, final Sniffer.Found f, final MediaProbe p,
                            final String pageUrl, final Listener l, final Dialog d,
                            boolean largest) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.roundStroke(Ui.CARD2, Ui.LINE, 12, act));
        int pad = Ui.dp(act, 10);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(act, 8);
        row.setLayoutParams(lp);

        // ---- thumbnail ----
        FrameLayout thumbWrap = new FrameLayout(act);
        ImageView thumb = new ImageView(act);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackgroundColor(0xFF000000);
        if (p != null && p.thumb != null) {
            thumb.setImageBitmap(p.thumb);
        } else {
            thumb.setImageResource(R.drawable.ic_media);
            // The thumbnail is black: this icon has to stay light whatever the palette says.
            thumb.setColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        }
        thumbWrap.addView(thumb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ImageView play = new ImageView(act);
        play.setImageResource(R.drawable.ic_play);
        play.setColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        play.setAlpha(0.9f);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(Ui.dp(act, 26), Ui.dp(act, 26));
        plp.gravity = Gravity.CENTER;
        thumbWrap.addView(play, plp);
        if (Build.VERSION.SDK_INT >= 21) {
            thumbWrap.setClipToOutline(true);
            thumbWrap.setOutlineProvider(new ViewOutlineProvider() {
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                            Ui.dp(act, 8));
                }
            });
        }
        row.addView(thumbWrap, new LinearLayout.LayoutParams(Ui.dp(act, 104), Ui.dp(act, 58)));

        // ---- text ----
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(act, 10), 0, Ui.dp(act, 8), 0);

        String host = Naming.hostOf(f.url);
        String name = Naming.fromUrl(f.url);
        TextView title = Ui.label(act, host.length() > 0 ? host : name, 13, Ui.TEXT, false);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);

        TextView meta = Ui.label(act, p == null ? "…" : p.metaLine(), 11,
                largest ? Ui.ACCENT : Ui.MUTED, false);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        meta.setPadding(0, Ui.dp(act, 3), 0, 0);
        col.addView(meta);

        TextView sub = Ui.label(act, name, 10, Ui.MUTED, false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        sub.setPadding(0, Ui.dp(act, 2), 0, 0);
        col.addView(sub);

        if (f.tag != null && f.tag.length() > 0) {
            TextView tag = Ui.label(act, T.t("تاب: ") + f.tag, 9, Ui.ACCENT, false);
            tag.setSingleLine(true);
            tag.setEllipsize(TextUtils.TruncateAt.END);
            tag.setPadding(0, Ui.dp(act, 2), 0, 0);
            col.addView(tag);
        }

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton dl = new ImageButton(act);
        dl.setImageResource(R.drawable.ic_download);
        dl.setBackgroundColor(0x00000000);
        dl.setPadding(Ui.dp(act, 6), Ui.dp(act, 6), Ui.dp(act, 6), Ui.dp(act, 6));
        dl.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                d.dismiss();
                pick(act, f, pageUrl, l);
            }
        });
        row.addView(dl, new LinearLayout.LayoutParams(Ui.dp(act, 40), Ui.dp(act, 40)));

        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                PreviewDialog.show(act, f.url, f.kind, p, headersFor(f.url, pageUrl, f),
                        new Runnable() {
                            public void run() {
                                d.dismiss();
                                pick(act, f, pageUrl, l);
                            }
                        });
            }
        });
        return row;
    }

    static void pick(final Activity act, final Sniffer.Found f, final String pageUrl,
                     final Listener l) {
        if (f.kind == M3u8.KIND_DASH) {
            Toast.makeText(act, T.t("DASH لسه مش مدعوم"), Toast.LENGTH_SHORT).show();
            return;
        }
        if (f.kind != M3u8.KIND_HLS) {
            l.onPick(f.url, f.kind, "", f.referer, f.ua);
            return;
        }
        final Dialog pd = busy(act, T.t("بجيب جودات الفيديو…"));
        pd.show();
        new Thread(new Runnable() {
            public void run() {
                final M3u8[] holder = new M3u8[1];
                try {
                    holder[0] = HlsDownloader.load(f.url, headersFor(f.url, pageUrl, f));
                } catch (Exception ignored) { }
                act.runOnUiThread(new Runnable() {
                    public void run() {
                        pd.dismiss();
                        final M3u8 pl = holder[0];
                        if (pl == null) {
                            Toast.makeText(act, T.t("مش قادر أقرا القائمة، هنزّل زي ما هو"), Toast.LENGTH_SHORT).show();
                            l.onPick(f.url, M3u8.KIND_HLS, "", f.referer, f.ua);
                            return;
                        }
                        if (pl.master && pl.variants.size() > 1) {
                            String[] labels = new String[pl.variants.size()];
                            for (int i = 0; i < pl.variants.size(); i++) {
                                labels[i] = pl.variants.get(i).label();
                            }
                            new AlertDialog.Builder(act, R.style.SurfDialog)
                                    .setTitle(T.t("اختار الجودة"))
                                    .setItems(labels, new DialogInterface.OnClickListener() {
                                        public void onClick(DialogInterface dlg, int which) {
                                            M3u8.Variant v = pl.variants.get(which);
                                            l.onPick(v.url, M3u8.KIND_HLS, v.label(), f.referer, f.ua);
                                        }
                                    })
                                    .show();
                        } else {
                            l.onPick(f.url, M3u8.KIND_HLS, pl.variants.size() == 1
                                    ? pl.variants.get(0).label() : "", f.referer, f.ua);
                        }
                    }
                });
            }
        }).start();
    }

    static Dialog busy(Activity act, String text) {
        Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(Ui.round(Ui.CARD, 14, act));
        int pad = Ui.dp(act, 16);
        box.setPadding(pad, pad, pad, pad);
        ProgressBar pb = new ProgressBar(act);
        box.addView(pb, new LinearLayout.LayoutParams(Ui.dp(act, 22), Ui.dp(act, 22)));
        TextView t = Ui.label(act, text, 13, Ui.TEXT, false);
        t.setPadding(Ui.dp(act, 12), 0, 0, 0);
        box.addView(t);
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        d.setCancelable(false);
        return d;
    }
}



