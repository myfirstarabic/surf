package com.vidgrab.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The long-press menu, the way a browser does it: a small card pinned to the finger instead of a
 * sheet that covers the screen. Rows are icon + label, the card flips above the finger when there
 * is no room below, and it goes away on an outside tap or Back.
 */
public final class AnchorMenu {

    private static AnchorMenu current;

    private final Activity act;
    /** The activity's main looper: a dismissed popup's row views are detached, and a detached
     *  View.post() only queues until the view is attached again, which never happens. */
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LinearLayout card;
    private final LinearLayout rows;
    private PopupWindow pop;
    private TextView header;
    private int width;

    public AnchorMenu(Activity act) {
        this.act = act;
        width = Ui.dp(act, 320);   // a ceiling, not a size: the card takes the width it needs
        card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        // The app is Arabic-first; the card must not mirror itself just because the phone's locale
        // is English.
        card.setLayoutDirection("ar".equals(Settings.language(act))
                ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        card.setBackground(Ui.roundStroke(Ui.CARD, Ui.LINE, 14, act));
        card.setPadding(Ui.dp(act, 6), Ui.dp(act, 6), Ui.dp(act, 6), Ui.dp(act, 6));
        header = Ui.label(act, "", 11, Ui.MUTED, true);
        header.setPadding(Ui.dp(act, 10), Ui.dp(act, 4), Ui.dp(act, 10), Ui.dp(act, 6));
        header.setSingleLine(true);
        header.setVisibility(View.GONE);
        card.addView(header);
        rows = new LinearLayout(act);
        rows.setOrientation(LinearLayout.VERTICAL);
        card.addView(rows);
    }

    /** A one-line caption: the site, or "صورة" for a bare image. */
    public AnchorMenu header(String text) {
        if (text == null || text.length() == 0) return this;
        header.setText(text);
        header.setVisibility(View.VISIBLE);
        return this;
    }

    public AnchorMenu add(int icon, String label, int color, final Runnable action) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(0x00000000);
        int p = Ui.dp(act, 9);
        row.setPadding(p, p, p, p);
        row.setMinimumHeight(Ui.dp(act, 44));

        ImageView ic = new ImageView(act);
        ic.setImageResource(icon);
        ic.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
        row.addView(ic, new LinearLayout.LayoutParams(Ui.dp(act, 20), Ui.dp(act, 20)));

        TextView tv = Ui.label(act, label, 14, color, color == Ui.ACCENT);
        tv.setSingleLine(true);                      // the card sizes itself to the longest label
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        // WRAP_CONTENT, no weight: a weighted child (width 0, weight 1) is measured against the
        // whole AT_MOST width, which stretched every row, and the card with it, to the ceiling.
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMarginStart(Ui.dp(act, 10));
        row.addView(tv, tlp);

        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dismiss();
                // Post on the activity's handler, never on the row: the row is detached the moment
                // the popup closes, and a detached view's post never runs.
                if (action != null) ui.postDelayed(action, 40);
            }
        });
        rows.addView(row);
        return this;
    }

    public AnchorMenu separator() {
        View line = new View(act);
        line.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(act, 0.7f)));
        lp.topMargin = Ui.dp(act, 4);
        lp.bottomMargin = Ui.dp(act, 4);
        rows.addView(line, lp);
        return this;
    }

    public boolean isShowing() {
        return pop != null && pop.isShowing();
    }

    public void dismiss() {
        try {
            if (pop != null && pop.isShowing()) pop.dismiss();
        } catch (Throwable ignored) { }
        pop = null;
        if (current == this) current = null;
    }

    /** Show near the finger, flipping above it when the card would run off the bottom. */
    public void showAt(float screenX, float screenY) {
        if (current != null && current != this) current.dismiss();
        View anchor = act.getWindow() == null ? null : act.getWindow().getDecorView();
        if (anchor == null) return;

        int margin = Ui.dp(act, 8);
        int screenWpx = act.getResources().getDisplayMetrics().widthPixels;
        int screenHpx = act.getResources().getDisplayMetrics().heightPixels;
        int maxW = Math.min(width, screenWpx - margin * 2);
        int maxH = (int) (screenHpx * 0.62f);

        // Measure first: the card is as wide as its longest row, up to the ceiling.
        card.measure(View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST));
        int w = Math.min(Math.max(card.getMeasuredWidth(), Ui.dp(act, 168)), maxW);
        int h = Math.min(card.getMeasuredHeight(), maxH);

        ScrollView sc = new ScrollView(act);
        sc.setVerticalScrollBarEnabled(false);
        sc.addView(card);
        pop = new PopupWindow(sc, w, h, true);   // the measured height: tall menus scroll, never overflow
        pop.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pop.setOutsideTouchable(true);
        pop.setElevation(Ui.dp(act, 10));
        pop.setOnDismissListener(new PopupWindow.OnDismissListener() {
            public void onDismiss() {
                if (current == AnchorMenu.this) current = null;
            }
        });

        if (h <= 0) h = Ui.dp(act, 220);

        // showAtLocation takes window coordinates, the finger arrives in screen coordinates; the
        // difference is the window's own offset (status bar and any insets).
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        screenX -= loc[0];
        screenY -= loc[1];

        int screenW = screenWpx;
        int screenH = screenHpx;
        if (screenX <= 0f && screenY <= 0f) {           // no press recorded: drop it mid-screen
            screenX = screenW / 2f;
            screenY = screenH / 2f;
        }
        int x = Math.round(screenX) - Ui.dp(act, 16);
        if (x + w > screenW - margin) x = screenW - margin - w;
        if (x < margin) x = margin;
        int y = Math.round(screenY) + Ui.dp(act, 10);
        if (y + h > screenH - margin) {
            int above = Math.round(screenY) - h - Ui.dp(act, 10);
            y = above >= margin ? above : Math.max(margin, screenH - margin - h);
        }
        current = this;
        try {
            pop.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y);
        } catch (Throwable t) {
            pop = null;
            if (current == this) current = null;
        }
    }

    /** Dismiss whatever long-press menu is up (tab switch, navigation, Back). */
    public static void close() {
        AnchorMenu m = current;
        current = null;
        if (m != null) m.dismiss();
    }

    public static boolean showing() {
        return current != null && current.isShowing();
    }
}
