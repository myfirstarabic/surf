package com.vidgrab.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** Shows running and finished downloads with pause / resume / cancel / open. */
public class DownloadsDialog {

    public static void show(final Activity act) {
        final Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.round(Ui.CARD, 18, act));
        int p = Ui.dp(act, 16);
        root.setPadding(p, p, p, Ui.dp(act, 10));

        TextView title = Ui.label(act, T.t("التنزيلات"), 17, Ui.TEXT, true);
        root.addView(title);

        final ScrollView sc = new ScrollView(act);
        final LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        sc.addView(list, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scLp.topMargin = Ui.dp(act, 10);
        root.addView(sc, scLp);

        TextView close = Ui.label(act, T.t("إغلاق"), 14, Ui.MUTED, false);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, Ui.dp(act, 12), 0, Ui.dp(act, 4));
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
            int width = (int) (act.getResources().getDisplayMetrics().widthPixels * 0.93);
            int height = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.72);
            w.setLayout(width, height);
        }

        final Handler h = new Handler(Looper.getMainLooper());
        // Same rule as the downloads screen: never rebuild the list under a finger, or the tap
        // that started on an icon never gets its ACTION_UP and the button looks dead.
        final boolean[] touching = new boolean[1];
        final boolean[] pending = new boolean[1];
        list.setOnTouchListener(new android.view.View.OnTouchListener() {
            public boolean onTouch(android.view.View v, android.view.MotionEvent e) {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    touching[0] = true;
                } else if (a == android.view.MotionEvent.ACTION_UP
                        || a == android.view.MotionEvent.ACTION_CANCEL) {
                    touching[0] = false;
                    if (pending[0]) {
                        pending[0] = false;
                        h.postDelayed(new Runnable() {
                            public void run() {
                                list.setTag(signature(act));
                                fill(act, list, d);
                            }
                        }, 60);
                    }
                }
                return false;
            }
        });
        final Runnable refresh = new Runnable() {
            public void run() {
                String sig = signature(act);
                if (!sig.equals(list.getTag())) {
                    if (touching[0]) {
                        pending[0] = true;
                    } else {
                        list.setTag(sig);
                        fill(act, list, d);
                    }
                }
                h.postDelayed(this, 700);
            }
        };
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface di) {
                h.removeCallbacks(refresh);
            }
        });
        list.setTag(signature(act));
        fill(act, list, d);
        h.postDelayed(refresh, 700);
        d.show();
    }

    private static String signature(Activity act) {
        StringBuilder sb = new StringBuilder();
        for (DownloadRecord r : Downloads.get(act).all()) {
            sb.append(r.id).append(':').append(r.state).append(':').append(r.percent())
              .append(':').append(r.done).append(':').append(r.note).append('|');
        }
        return sb.toString();
    }

    private static void fill(final Activity act, LinearLayout list, final Dialog d) {
        list.removeAllViews();
        List<DownloadRecord> items = Downloads.get(act).all();
        if (items.isEmpty()) {
            TextView empty = Ui.label(act, T.t("مفيش تنزيلات لسه."), 13, Ui.MUTED, false);
            empty.setPadding(0, Ui.dp(act, 18), 0, Ui.dp(act, 18));
            list.addView(empty);
            return;
        }
        for (final DownloadRecord r : items) {
            list.addView(card(act, r, list, d));
        }
    }

    private static View card(final Activity act, final DownloadRecord r, final LinearLayout list,
                             final Dialog d) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.roundStroke(Ui.CARD2, Ui.LINE, 12, act));
        int p = Ui.dp(act, 12);
        box.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(act, 8);
        box.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView name = Ui.label(act, r.fileName == null || r.fileName.isEmpty()
                ? Naming.fromUrl(r.url) : r.fileName, 13, Ui.TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(name);
        int color = Ui.MUTED;
        if (r.state == DownloadRecord.DONE) color = Ui.OK;
        else if (r.state == DownloadRecord.ERROR) color = Ui.ERR;
        else if (r.state == DownloadRecord.RUNNING) color = Ui.ACCENT;
        TextView status = Ui.label(act, r.statusLine(), 11, color, false);
        status.setPadding(0, Ui.dp(act, 3), 0, 0);
        col.addView(status);
        top.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (r.state == DownloadRecord.RUNNING || r.state == DownloadRecord.QUEUED) {
            ImageButton pause = iconBtn(act, R.drawable.ic_pause, Ui.ACCENT);
            pause.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    r.state = DownloadRecord.PAUSED;   // the icon flips on the tap itself
                    r.speed = 0;
                    Downloads.get(act).changed();
                    fill(act, list, d);
                    DownloadService.pause(act, r.id);
                }
            });
            top.addView(pause, new LinearLayout.LayoutParams(Ui.dp(act, 44), Ui.dp(act, 44)));
        } else if (r.state == DownloadRecord.PAUSED || r.state == DownloadRecord.ERROR) {
            ImageButton resume = iconBtn(act, R.drawable.ic_play, Ui.ACCENT);
            resume.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    r.state = DownloadRecord.QUEUED;
                    r.error = "";
                    Downloads.get(act).changed();
                    fill(act, list, d);
                    DownloadService.resume(act, r.id);
                }
            });
            top.addView(resume, new LinearLayout.LayoutParams(Ui.dp(act, 44), Ui.dp(act, 44)));
        } else if (r.state == DownloadRecord.DONE) {
            ImageButton open = iconBtn(act, R.drawable.ic_folder, Ui.TEXT);
            open.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    openFile(act, r);
                }
            });
            top.addView(open, new LinearLayout.LayoutParams(Ui.dp(act, 44), Ui.dp(act, 44)));
        }

        if (r.isActive() || r.state == DownloadRecord.PAUSED) {
            ImageButton cancel = iconBtn(act, R.drawable.ic_close, Ui.ERR);
            cancel.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    DownloadService.cancel(act, r.id);
                    Downloads.get(act).remove(r.id);
                    fill(act, list, d);
                }
            });
            top.addView(cancel, new LinearLayout.LayoutParams(Ui.dp(act, 44), Ui.dp(act, 44)));
        } else {
            ImageButton del = iconBtn(act, R.drawable.ic_delete, Ui.ERR);
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Downloads.get(act).remove(r.id);
                    fill(act, list, d);
                }
            });
            top.addView(del, new LinearLayout.LayoutParams(Ui.dp(act, 44), Ui.dp(act, 44)));
        }

        box.addView(top);

        if (r.state == DownloadRecord.RUNNING || r.state == DownloadRecord.PAUSED
                || r.state == DownloadRecord.QUEUED) {
            ProgressBar pb = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress(r.percent());
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 4));
            plp.topMargin = Ui.dp(act, 8);
            box.addView(pb, plp);
        }
        return box;
    }

    private static ImageButton iconBtn(Activity act, int res) {
        return iconBtn(act, res, Ui.TEXT);
    }

    private static ImageButton iconBtn(Activity act, int res, int color) {
        ImageButton b = new ImageButton(act);
        b.setImageResource(res);
        b.setBackgroundColor(0x00000000);
        b.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
        b.setPadding(Ui.dp(act, 9), Ui.dp(act, 9), Ui.dp(act, 9), Ui.dp(act, 9));
        b.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        return b;
    }

    private static void openFile(Activity act, DownloadRecord r) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse(r.path), Publish.mimeFor(r.fileName));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(act, T.t("مفيش تطبيق يفتح النوع ده"), Toast.LENGTH_SHORT).show();
        }
    }
}



