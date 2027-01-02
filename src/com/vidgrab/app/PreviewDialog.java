package com.vidgrab.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.VideoView;

import java.util.Map;

/** Plays a candidate stream before the user commits to downloading it. */
public class PreviewDialog {

    public static void show(final Activity act, final String url, final int kind, final MediaProbe p,
                            final Map<String, String> headers, final Runnable onDownload) {
        final Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.round(Ui.CARD, 16, act));
        int pad = Ui.dp(act, 12);
        root.setPadding(pad, pad, pad, pad);

        TextView title = Ui.label(act, T.t("معاينة"), 15, Ui.TEXT, true);
        root.addView(title);

        TextView host = Ui.label(act, Naming.hostOf(url) + " · " + Naming.fromUrl(url), 11, Ui.MUTED, false);
        host.setSingleLine(true);
        host.setPadding(0, Ui.dp(act, 2), 0, Ui.dp(act, 8));
        root.addView(host);

        int width = (int) (act.getResources().getDisplayMetrics().widthPixels * 0.93);
        final VideoView vv = new VideoView(act);
        vv.setBackgroundColor(Color.BLACK);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (width * 9 / 16.0));
        root.addView(vv, vlp);

        final TextView meta = Ui.label(act, p == null ? "" : p.metaLine(), 12, Ui.MUTED, false);
        meta.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 8));
        root.addView(meta);

        LinearLayout buttons = new LinearLayout(act);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);

        TextView close = Ui.label(act, T.t("إغلاق"), 14, Ui.MUTED, false);
        close.setPadding(Ui.dp(act, 14), Ui.dp(act, 10), Ui.dp(act, 14), Ui.dp(act, 10));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                d.dismiss();
            }
        });
        buttons.addView(close);

        TextView dl = Ui.label(act, T.t("نزّل ده"), 14, Ui.ACCENT, true);
        dl.setPadding(Ui.dp(act, 14), Ui.dp(act, 10), Ui.dp(act, 14), Ui.dp(act, 10));
        dl.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                d.dismiss();
                onDownload.run();
            }
        });
        buttons.addView(dl);
        root.addView(buttons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        d.setContentView(root);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface di) {
                try {
                    vv.stopPlayback();
                } catch (Exception ignored) { }
            }
        });

        try {
            MediaController mc = new MediaController(act);
            vv.setMediaController(mc);
            vv.setVideoURI(Uri.parse(url), headers);
            vv.setOnPreparedListener(new android.media.MediaPlayer.OnPreparedListener() {
                public void onPrepared(android.media.MediaPlayer mp) {
                    try {
                        mp.setLooping(true);
                    } catch (Exception ignored) { }
                    vv.start();
                }
            });
            vv.setOnErrorListener(new android.media.MediaPlayer.OnErrorListener() {
                public boolean onError(android.media.MediaPlayer mp, int what, int extra) {
                    meta.setText(T.t("مش قادر أشغّل المعاينة هنا — التنزيل شغال عادي. جرّب تنزّله وتشوفه."));
                    return true;
                }
            });
        } catch (Exception e) {
            meta.setText(T.t("المعاينة مش متاحة للنوع ده"));
        }

        d.show();
        try {
            vv.start();
        } catch (Exception ignored) { }
    }
}



