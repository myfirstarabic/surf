package com.vidgrab.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The tabs screen: a full page (not a dialog) with a grid of cards. Each card has a preview of
 * the page, its title and its own × button. Tapping the card opens that tab; tapping × closes
 * only that tab and the grid refreshes at once.
 *
 * The card itself is the clickable view and the × is a separate clickable child with a real
 * touch target, so the two never fight over the same touch.
 */
final class TabsPage {

    private final MainActivity host;
    private final LinearLayout page;
    private final TextView count;
    private final GridView grid;
    private final CardAdapter adapter = new CardAdapter();
    private List<MainActivity.Tab> items = new ArrayList<MainActivity.Tab>();

    TabsPage(final MainActivity host) {
        this.host = host;
        page = new LinearLayout(host);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.BG);

        // ---------- top bar: back · count · + · ⋮ ----------
        LinearLayout bar = new LinearLayout(host);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.BAR);
        int bp = Ui.dp(host, 6);
        bar.setPadding(bp, bp, bp, bp);

        ImageView back = new ImageView(host);
        back.setImageResource(R.drawable.ic_back);
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setContentDescription(T.t("رجوع"));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.hideOverlay();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(host, 48), Ui.dp(host, 48)));

        count = Ui.label(host, "", 17, Ui.TEXT, true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(host, 4);
        bar.addView(count, clp);

        TextView plus = Ui.label(host, "+", 26, Ui.ACCENT, true);
        plus.setGravity(Gravity.CENTER);
        plus.setContentDescription(T.t("تاب جديد"));
        plus.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.newTab(MainActivity.HOME_URL, true);
                host.hideOverlay();
            }
        });
        bar.addView(plus, new LinearLayout.LayoutParams(Ui.dp(host, 48), Ui.dp(host, 48)));

        TextView more = Ui.label(host, "\u22EE", 24, Ui.TEXT, true);
        more.setGravity(Gravity.CENTER);
        more.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showOverflow();    // the same browser menu as the main screen
            }
        });
        bar.addView(more, new LinearLayout.LayoutParams(Ui.dp(host, 48), Ui.dp(host, 48)));
        page.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        View line = new View(host);
        line.setBackgroundColor(Ui.LINE);
        page.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        // ---------- the grid ----------
        grid = new GridView(host);
        grid.setNumColumns(2);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        int gp = Ui.dp(host, 8);
        grid.setPadding(gp, gp, gp, gp);
        grid.setClipToPadding(false);
        grid.setHorizontalSpacing(Ui.dp(host, 8));
        grid.setVerticalSpacing(Ui.dp(host, 8));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        grid.setAdapter(adapter);
        page.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        refresh();
    }

    View view() {
        return page;
    }

    /** Re-reads the tab list; call after any change (close, open, new title). */
    void refresh() {
        items = host.tabsSnapshot();
        count.setText(T.t("التابات") + " \u00B7 " + items.size());
        adapter.notifyDataSetChanged();
    }

    // ------------------------------------------------------------------ preview view

    /** The page preview: top part of the saved bitmap, or the host's first letter. */
    private static final class Thumb extends View {
        private Bitmap bmp;
        private String letter = "";
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Rect src = new Rect();
        private final Rect dst = new Rect();

        Thumb(android.content.Context c) {
            super(c);
            setBackgroundColor(Ui.CARD2);
            setClipToOutline(true);
            final float r = Ui.dp(c, 10);
            setOutlineProvider(new ViewOutlineProvider() {
                public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
                }
            });
        }

        void bind(Bitmap b, String text) {
            bmp = b;
            letter = text == null ? "" : text;
            invalidate();
        }

        @Override
        protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            setMeasuredDimension(width, Math.round(width * 1.15f));
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            Bitmap b = bmp;
            // A tab that was closed may have recycled its bitmap: never draw it.
            if (b != null && !b.isRecycled() && b.getWidth() > 0 && b.getHeight() > 0) {
                int sh = Math.min(b.getHeight(), Math.round(b.getWidth() * (h / (float) w)));
                src.set(0, 0, b.getWidth(), Math.max(1, sh));
                dst.set(0, 0, w, Math.round(w * (src.height() / (float) b.getWidth())));
                c.drawBitmap(b, src, dst, paint);
                return;
            }
            if (letter.length() > 0) {
                paint.setColor(Ui.MUTED);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setTextSize(Ui.dp(getContext(), 40));
                paint.setTextAlign(Paint.Align.CENTER);
                c.drawText(letter, w / 2f, h / 2f + Ui.dp(getContext(), 14), paint);
            }
        }
    }

    // ------------------------------------------------------------------ adapter

    private final class CardAdapter extends BaseAdapter {
        public int getCount() {
            return items.size();
        }

        public Object getItem(int position) {
            return items.get(position);
        }

        public long getItemId(int position) {
            return position;
        }

        public View getView(int position, View convert, ViewGroup parent) {
            final MainActivity.Tab t = items.get(position);
            LinearLayout card = new LinearLayout(host);
            card.setOrientation(LinearLayout.VERTICAL);
            boolean active = t == host.currentTab();
            card.setBackground(t.incognito ? Ui.roundStroke(0xFFF3EEFF, 0xFF6D4AFF, 14, host)
                    : active ? Ui.roundStroke(Ui.CARD, Ui.ACCENT, 14, host)
                    : Ui.roundStroke(Ui.CARD, Ui.LINE, 14, host));
            int cp = Ui.dp(host, 8);
            card.setPadding(cp, cp, cp, cp);
            card.setMinimumHeight(Ui.dp(host, 140));
            card.setClickable(true);
            card.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    host.selectTab(t);
                    host.hideOverlay();
                }
            });

            // header: title + the × of THIS tab only
            LinearLayout head = new LinearLayout(host);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = Ui.label(host, (t.incognito ? "\uD83D\uDD76 " : "") + t.label(), 12,
                    Ui.TEXT, active);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            head.addView(name, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            ImageView x = new ImageView(host);
            x.setImageResource(R.drawable.ic_close);
            x.setScaleType(ImageView.ScaleType.CENTER);
            x.setAlpha(0.75f);
            x.setContentDescription(T.t("إغلاق التاب"));
            x.setFocusable(false);
            x.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    host.closeTab(t);
                    refresh();
                }
            });
            head.addView(x, new LinearLayout.LayoutParams(Ui.dp(host, 36), Ui.dp(host, 36)));
            card.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            Thumb thumb = new Thumb(host);
            String host0 = Naming.hostOf(t.url);
            String letter = t.incognito ? "\uD83D\uDD76"
                    : (host0.length() > 0 ? host0.substring(0, 1).toUpperCase() : "+");
            thumb.bind(t.incognito ? null : t.thumb, letter);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(host, 4);
            card.addView(thumb, tlp);
            return card;
        }
    }
}
