package com.vidgrab.app;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebViewDatabase;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.BaseAdapter;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    static final String HOME_URL = "surf://home";

    private final List<Tab> tabs = new ArrayList<Tab>();
    private Tab current;
    private FrameLayout webHost;
    private View homeView;
    private LinearLayout urlRow;
    private LinearLayout rootView;
    private View bottomBar;
    private FrameLayout contentBox;
    private boolean themePrivate;
    private TextView tabCountBtn;
    private HorizontalScrollView stripScroll;
    private LinearLayout tabStrip;
    private EditText bar;
    private ProgressBar progress;
    private TextView mediaBtn;
    private TextView dlBtn;
    private TextView fireBtn;
    private final Sniffer sniffer = Sniffer.shared();
    private TextView dlBadge;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean polling;
    private long intensiveUntil;
    private long lastPopupAt;
    private int tabSeq = 1;

    /** One tab: its own WebView, history and detection tag. */
    class Tab {
        WebView web;
        String id;
        String videoSrc = "";
        boolean videoLive;
        boolean videoDrm;
        String url = "";
        String title = "";
        long intensiveUntil;
        boolean loaded;
        long loadedAt;
        boolean incognito;
        /** Every base domain this tab has already been on: a redirect back to one is not an ad. */
        final java.util.Set<String> hostsSeen = new java.util.HashSet<String>();
        /** Small preview of the page for the tabs screen; null until it was captured. */
        Bitmap thumb;

        String label() {
            if (!TextUtils.isEmpty(title)) return title;
            String host = Naming.hostOf(url);
            return host.length() > 0 ? host : T.t("تاب جديد");
        }
    }

    private final Runnable refreshCounts = new Runnable() {
        public void run() {
            updateCounts();
        }
    };

    private final Runnable pollJs = new Runnable() {
        public void run() {
            if (!polling) return;
            scanPage(current);
            long delay = System.currentTimeMillis() < intensiveUntil ? 2000 : 4000;
            ui.postDelayed(this, delay);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.load(this);
        live = this;
        buildUi();
        Downloads.get(this).addListener(refreshCounts);

        if (savedInstanceState != null) {
            ArrayList<String> urls = savedInstanceState.getStringArrayList("tab_urls");
            int idx = savedInstanceState.getInt("tab_index", 0);
            if (urls != null && !urls.isEmpty()) {
                for (String u : urls) newTab(u, false);
                selectTab(tabs.get(Math.max(0, Math.min(idx, tabs.size() - 1))));
            }
        }
        if (tabs.isEmpty()) {
            String shared = sharedUrl(getIntent());
            if (shared != null) openShared(shared);
            else newTab(HOME_URL, true);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        ArrayList<String> urls = new ArrayList<String>();
        for (Tab t : tabs) urls.add(t.url);
        out.putStringArrayList("tab_urls", urls);
        out.putInt("tab_index", tabs.indexOf(current));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String shared = sharedUrl(intent);
        if (shared != null) openShared(shared);
    }

    @Override
    protected void onResume() {
        if (!RecordService.isRecording()) {
            for (Tab t : tabs) {
                if (t.videoSrc != null && t.videoSrc.length() > 0) {
                    PageButton.setLabel(t.web, t.videoSrc, t.videoLive ? T.t("تسجيل") : T.t("تحميل"), "idle");
                }
            }
        }
        super.onResume();
        // The bubble is the user's choice: keep it on across updates, and restore it as soon as
        // the overlay permission is granted again (a reinstall revokes it).
        try {
            if (Settings.bubbleEnabled(this) && Settings.canDrawOverlays(this)
                    && !BubbleService.running()) {
                BubbleService.show(this);
            }
        } catch (Throwable ignored) { }
        Downloads.get(this).addListener(refreshCounts);
        polling = true;
        ui.removeCallbacks(pollJs);
        ui.postDelayed(pollJs, 1500);
        updateCounts();
    }

    @Override
    protected void onPause() {
        polling = false;
        ui.removeCallbacks(pollJs);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (live == this) live = null;
        Downloads.get(this).removeListener(refreshCounts);
        hideSuggest();
        for (Tab t : tabs) {
            freeThumb(t);
            try {
                t.web.loadUrl("about:blank");
                t.web.destroy();
            } catch (Exception ignored) { }
        }
        tabs.clear();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (activeMenu != null) {
            dismissMenu();
            return;
        }
        if (overlay != null) {
            hideOverlay();
            return;
        }
        if (current != null && current.web.canGoBack()) {
            current.web.goBack();
            return;
        }
        if (tabs.size() > 1) {
            closeTab(current);
            return;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- UI

    private void buildUi() {
        final int p6 = Ui.dp(this, 6);
        LinearLayout root = new LinearLayout(this);
        rootView = root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // ---------- top bar: privacy mark · wordmark · Flush · overflow ----------
        FrameLayout top = new FrameLayout(this);
        topBar = top;
        top.setBackgroundColor(Ui.BAR);
        shieldMark = new ShieldMark(this);
        top.addView(shieldMark, frameLp(Gravity.START | Gravity.CENTER_VERTICAL,
                Ui.dp(this, 24), Ui.dp(this, 24), Ui.dp(this, 14), 0, 0, 0));

        LinearLayout logo = new LinearLayout(this);
        logo.setOrientation(LinearLayout.HORIZONTAL);
        logo.setGravity(Gravity.CENTER_VERTICAL);
        ImageView wave = new ImageView(this);
        wave.setImageResource(R.drawable.logo_wave);
        wave.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.addView(wave, new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 19)));
        ImageView word = new ImageView(this);
        word.setImageResource(R.drawable.logo_word);
        word.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 20));
        wlp.leftMargin = Ui.dp(this, 2);
        logo.addView(word, wlp);
        top.addView(logo, frameLp(Gravity.CENTER, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));

        // A private tab says so, in the bar itself.
        privateChip = Ui.label(this, "\uD83D\uDD76 " + T.t("خاص"), 11, 0xFF6D4AFF, true);
        privateChip.setGravity(Gravity.CENTER);
        privateChip.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        privateChip.setBackground(Ui.roundStroke(0xFFF3EEFF, 0xFF6D4AFF, 12, this));
        privateChip.setVisibility(View.GONE);
        top.addView(privateChip, frameLp(Gravity.START | Gravity.CENTER_VERTICAL,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Ui.dp(this, 42), 0, 0, 0));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.HORIZONTAL);
        right.setGravity(Gravity.CENTER_VERTICAL);

        fireBtn = new TextView(this);
        fireBtn.setText("Flush");
        fireBtn.setTextSize(13);
        fireBtn.setTextColor(Ui.TEXT);
        fireBtn.setGravity(Gravity.CENTER);
        fireBtn.setPadding(Ui.dp(this, 11), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        fireBtn.setBackground(Ui.roundStroke(0x00000000, Ui.LINE, 17, this));
        fireBtn.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_flush, 0, 0, 0);
        fireBtn.setCompoundDrawablePadding(Ui.dp(this, 6));
        right.addView(fireBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        fireBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showFireMenu();
            }
        });

        TextView overflow = new TextView(this);
        overflow.setText("\u22EE");
        overflow.setTextSize(19);
        overflow.setTextColor(Ui.TEXT);
        overflow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36));
        olp.leftMargin = Ui.dp(this, 2);
        right.addView(overflow, olp);
        overflow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showOverflow();
            }
        });

        top.addView(right, frameLp(Gravity.END | Gravity.CENTER_VERTICAL,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, 0, Ui.dp(this, 8), 0));
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 54)));

        privateLine = new View(this);
        privateLine.setBackgroundColor(0xFF6D4AFF);
        privateLine.setVisibility(View.GONE);
        root.addView(privateLine, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 2)));

        // ---------- address row (only while a page is open) ----------
        urlRow = new LinearLayout(this);
        urlRow.setOrientation(LinearLayout.HORIZONTAL);
        urlRow.setGravity(Gravity.CENTER_VERTICAL);
        urlRow.setBackgroundColor(Ui.BAR);
        urlRow.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 8), Ui.dp(this, 8));

        bar = new EditText(this);
        bar.setSingleLine(true);
        bar.setTextColor(Ui.TEXT);
        bar.setHintTextColor(Ui.MUTED);
        bar.setHint(T.t("اكتب لينك أو دور"));
        bar.setTextSize(13);
        bar.setBackground(Ui.round(Ui.CARD2, 18, this));
        bar.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        bar.setInputType(InputType.TYPE_CLASS_TEXT);   // plain text: URI variations turn swipe typing off
        bar.setImeOptions(EditorInfo.IME_ACTION_GO);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(0, Ui.dp(this, 38), 1f);
        barLp.setMargins(0, 0, Ui.dp(this, 6), 0);
        urlRow.addView(bar, barLp);
        bar.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO) {
                    go(bar.getText().toString());
                    return true;
                }
                return false;
            }
        });

        ImageButton reload = iconBtn(R.drawable.ic_refresh);
        reload.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (current != null) current.web.reload();
            }
        });
        urlRow.addView(reload, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));

        FrameLayout dlWrap = new FrameLayout(this);
        ImageButton dlIcon = iconBtn(R.drawable.ic_download);
        dlIcon.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openDownloads();
            }
        });
        dlWrap.addView(dlIcon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dlBadge = Ui.label(this, "", 9, 0xFFFFFFFF, true);
        dlBadge.setGravity(Gravity.CENTER);
        dlBadge.setBackground(Ui.round(Ui.ERR, 9, this));
        dlBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(Ui.dp(this, 16), Ui.dp(this, 16));
        badgeLp.gravity = Gravity.TOP | Gravity.END;
        dlWrap.addView(dlBadge, badgeLp);
        urlRow.addView(dlWrap, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));
        root.addView(urlRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- suggestions: local only, nothing the user types leaves the device ----
        // Shown in a PopupWindow: it takes no space in the layout and never touches the field.
        bar.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }

            public void onTextChanged(CharSequence s, int a, int b, int c) { }

            public void afterTextChanged(android.text.Editable e) {
                // Read-only here: no setText, no selection, no focus. Only schedule.
                if (e.toString().equals(lastSuggestQ)) return;   // nothing really changed
                scheduleSuggest(0);
            }
        });
        bar.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) lastSuggestQ = null;
                else hideSuggest();
            }
        });

        // ---- tab strip (hidden until the tab counter is tapped) ----
        stripScroll = new HorizontalScrollView(this);
        stripScroll.setHorizontalScrollBarEnabled(false);
        stripScroll.setBackgroundColor(Ui.BAR);
        stripScroll.setVisibility(View.GONE);
        tabStrip = new LinearLayout(this);
        tabStrip.setOrientation(LinearLayout.HORIZONTAL);
        tabStrip.setPadding(p6, 0, p6, Ui.dp(this, 6));
        stripScroll.addView(tabStrip);
        root.addView(stripScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 2)));

        FrameLayout content = new FrameLayout(this);
        contentBox = content;
        webHost = new FrameLayout(this);
        content.addView(webHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        try {
            homeView = buildHome();
        } catch (Throwable t) {
            // A start page that fails to build must never take the browser down with it.
            homeView = new View(this);
        }
        content.addView(homeView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---------- bottom bar: back · forward · home · tabs ----------
        FrameLayout bottom = new FrameLayout(this);
        bottomBar = bottom;
        bottom.setBackgroundColor(Ui.BAR);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton back = iconBtn(R.drawable.ic_back);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (current != null && current.web.canGoBack()) current.web.goBack();
            }
        });
        nav.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        ImageButton fwd = iconBtn(R.drawable.ic_forward);
        fwd.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (current != null && current.web.canGoForward()) current.web.goForward();
            }
        });
        nav.addView(fwd, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        bottom.addView(nav, frameLp(Gravity.START | Gravity.CENTER_VERTICAL,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Ui.dp(this, 14), 0, 0, 0));

        FrameLayout home = new FrameLayout(this);
        home.setBackground(Ui.round(0xFFDDEBEE, 21, this));
        ImageView homeWave = new ImageView(this);
        homeWave.setImageResource(R.drawable.logo_wave);
        homeWave.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams hwLp = new FrameLayout.LayoutParams(Ui.dp(this, 26), Ui.dp(this, 16));
        hwLp.gravity = Gravity.CENTER;
        home.addView(homeWave, hwLp);
        home.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (current != null) {
                    current.url = "";
                    current.web.loadUrl("about:blank");
                }
                syncHome();
            }
        });
        bottom.addView(home, frameLp(Gravity.CENTER, Ui.dp(this, 42), Ui.dp(this, 42), 0, 0, 0, 0));

        tabCountBtn = Ui.label(this, "1", 12, Ui.TEXT, true);
        tabCountBtn.setGravity(Gravity.CENTER);
        tabCountBtn.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_tabs, 0, 0, 0);
        tabCountBtn.setCompoundDrawablePadding(Ui.dp(this, 6));
        tabCountBtn.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        tabCountBtn.setBackground(Ui.roundStroke(0x00000000, Ui.LINE, 12, this));
        tabCountBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showTabSwitcher();
            }
        });
        bottom.addView(tabCountBtn, frameLp(Gravity.END | Gravity.CENTER_VERTICAL,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, 0, Ui.dp(this, 16), 0));
        root.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 56)));

        setContentView(root);
        syncHome();
    }

    /** Local suggestions: what the user typed, their own history, and the built-in shortcuts. */
    // ---------------------------------------------------------------- suggestions

    private PopupWindow suggestPop;
    private ListView suggestList;
    private String lastSuggestQ;
    private final List<String[]> suggestItems = new ArrayList<String[]>();   // {label, target, "1" = search}

    private final BaseAdapter suggestAdapter = new BaseAdapter() {
        public int getCount() {
            return suggestItems.size();
        }

        public Object getItem(int i) {
            return suggestItems.get(i);
        }

        public long getItemId(int i) {
            return i;
        }

        public View getView(int i, View convert, ViewGroup parent) {
            LinearLayout row;
            ImageView icon;
            TextView text;
            if (convert instanceof LinearLayout && convert.getTag() instanceof View[]) {
                row = (LinearLayout) convert;
                View[] tag = (View[]) convert.getTag();
                icon = (ImageView) tag[0];
                text = (TextView) tag[1];
            } else {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(MainActivity.this, 16), Ui.dp(MainActivity.this, 12),
                        Ui.dp(MainActivity.this, 16), Ui.dp(MainActivity.this, 12));
                icon = new ImageView(MainActivity.this);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 16), Ui.dp(MainActivity.this, 16));
                ilp.rightMargin = Ui.dp(MainActivity.this, 10);
                row.addView(icon, ilp);
                text = Ui.label(MainActivity.this, "", 13, Ui.TEXT, false);
                text.setSingleLine(true);
                text.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(text, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.setTag(new View[]{icon, text});
            }
            String[] it = suggestItems.get(i);
            icon.setImageResource("1".equals(it[2]) ? R.drawable.ic_search : R.drawable.ic_globe);
            text.setText(it[0]);
            return row;
        }
    };

    /** Waits for a pause in typing; never while the IME is still composing a word. */
    private void scheduleSuggest(final int waited) {
        if (suggestTick != null) ui.removeCallbacks(suggestTick);
        suggestTick = new Runnable() {
            public void run() {
                if (bar == null || !bar.hasFocus()) return;
                android.text.Editable ed = bar.getText();
                String q = ed == null ? "" : ed.toString();
                if (q.equals(lastSuggestQ)) return;
                boolean composing = ed != null
                        && android.view.inputmethod.BaseInputConnection.getComposingSpanStart(ed) >= 0;
                if (composing && waited < 1200) {
                    scheduleSuggest(waited + 300);   // swipe / word still being built: wait
                    return;
                }
                lastSuggestQ = q;
                refreshSuggest(q);
            }
        };
        ui.postDelayed(suggestTick, 260);
    }

    private void ensureSuggestPopup() {
        if (suggestPop != null) return;
        suggestList = new ListView(this);
        suggestList.setAdapter(suggestAdapter);
        suggestList.setBackgroundColor(Ui.CARD);
        suggestList.setDivider(new android.graphics.drawable.ColorDrawable(Ui.LINE));
        suggestList.setDividerHeight(Math.max(1, Ui.dp(this, 0.7f)));
        suggestList.setItemsCanFocus(false);
        suggestList.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (pos < 0 || pos >= suggestItems.size()) return;
                String target = suggestItems.get(pos)[1];
                hideSuggest();
                if (bar != null) {
                    bar.clearFocus();
                    bar.setText(target);
                }
                go(target);
            }
        });
        PopupWindow pw = new PopupWindow(suggestList, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        pw.setFocusable(false);                                   // never steals the keyboard
        pw.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        pw.setOutsideTouchable(false);
        pw.setTouchable(true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Ui.CARD));
        pw.setElevation(Ui.dp(this, 6));
        suggestPop = pw;
    }

    /** Fills the list from local sources only (history + a few sites) and shows or hides it. */
    private void refreshSuggest(String raw) {
        if (bar == null || urlRow == null) return;
        String q = raw == null ? "" : raw.trim();
        if (q.length() == 0 || !bar.hasFocus()) {
            hideSuggest();
            return;
        }
        String lower = q.toLowerCase(java.util.Locale.US);
        List<String[]> next = new ArrayList<String[]>();
        next.add(new String[]{T.t("ابحث عن ") + "«" + q + "»", q, "1"});

        int hits = 0;
        try {
            for (History.Entry e : History.list(this)) {
                String title = e.title == null ? "" : e.title;
                if (title.toLowerCase(java.util.Locale.US).contains(lower)
                        || e.url.toLowerCase(java.util.Locale.US).contains(lower)) {
                    next.add(new String[]{title.length() > 0 ? title : e.url, e.url, "0"});
                    if (++hits >= 4) break;
                }
            }
        } catch (Throwable ignored) { }

        String[][] sites = {{"DuckDuckGo", "https://duckduckgo.com"},
                {"Wikipedia", "https://en.wikipedia.org"}, {"GitHub", "https://github.com"},
                {"Reddit", "https://www.reddit.com"}, {"YouTube", "https://m.youtube.com"},
                {"News", "https://news.google.com"}, {"Weather", "https://weather.com"}};
        for (String[] site : sites) {
            if (next.size() >= 6) break;
            if (site[0].toLowerCase(java.util.Locale.US).contains(lower)
                    || site[1].toLowerCase(java.util.Locale.US).contains(lower)) {
                next.add(new String[]{site[0], site[1], "0"});
            }
        }
        if (next.size() <= 1) {
            hideSuggest();
            return;
        }

        boolean sameSize = next.size() == suggestItems.size();
        suggestItems.clear();
        suggestItems.addAll(next);
        suggestAdapter.notifyDataSetChanged();
        ensureSuggestPopup();
        try {
            int w = urlRow.getWidth() > 0 ? urlRow.getWidth() : ViewGroup.LayoutParams.MATCH_PARENT;
            if (!suggestPop.isShowing()) {
                suggestPop.setWidth(w);
                suggestPop.showAsDropDown(urlRow, 0, 0);
            } else if (!sameSize) {
                suggestPop.update(urlRow, 0, 0, w, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        } catch (Throwable ignored) {
            // The window is not attached yet (or already gone): skip this round.
        }
    }

    private void hideSuggest() {
        if (suggestTick != null) ui.removeCallbacks(suggestTick);
        try {
            if (suggestPop != null && suggestPop.isShowing()) suggestPop.dismiss();
        } catch (Throwable ignored) { }
    }

    private FrameLayout.LayoutParams frameLp(int gravity, int w, int h, int l, int t, int r, int b) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.gravity = gravity;
        lp.setMargins(l, t, r, b);
        return lp;
    }

    /** The little outline shield with a green dot: privacy state, not the app logo. */
    class ShieldMark extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private boolean priv;

        ShieldMark(Context c) {
            super(c);
        }

        /** In a private tab the mark turns purple, so the state reads at a glance. */
        void setPrivate(boolean v) {
            if (priv == v) return;
            priv = v;
            invalidate();
        }

        protected void onDraw(android.graphics.Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (priv) {
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(0xFFF3EEFF);
                cv.drawCircle(w / 2f, h / 2f, w * 0.48f, p);
            }
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dp(MainActivity.this, priv ? 2.0f : 1.5f));
            p.setColor(priv ? 0xFF6D4AFF : Ui.TEXT);
            android.graphics.Path path = new android.graphics.Path();
            float l = w * 0.16f, r = w * 0.84f, t = h * 0.10f, b = h * 0.84f;
            path.moveTo((l + r) / 2f, t);
            path.lineTo(r, t + h * 0.12f);
            path.lineTo(r, b - h * 0.26f);
            path.quadTo((l + r) / 2f, b, l, b - h * 0.26f);
            path.lineTo(l, t + h * 0.12f);
            path.close();
            cv.drawPath(path, p);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(priv ? 0xFF6D4AFF : 0xFF34C759);
            cv.drawCircle(w * 0.82f, h * 0.80f, w * 0.15f, p);
        }
    }

    /** The start page: wave mark, private search, and the shortcut grid. */
    private View buildHome() {
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setBackgroundColor(Ui.BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, Ui.dp(this, 26), 0, Ui.dp(this, 18));

        ImageView wave = new ImageView(this);
        wave.setImageResource(R.drawable.logo_wave);
        wave.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 60));
        box.addView(wave, wlp);

        ImageView word = new ImageView(this);
        word.setImageResource(R.drawable.logo_word);
        word.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 104), Ui.dp(this, 50));
        dlp.topMargin = Ui.dp(this, 4);
        box.addView(word, dlp);

        TextView tag = Ui.label(this, T.t("خاص وسريع"), 14, Ui.MUTED, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 6);
        box.addView(tag, tlp);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(Ui.round(Ui.CARD, 27, this));
        pill.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 6), 0);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54));
        plp.setMargins(Ui.dp(this, 20), Ui.dp(this, 22), Ui.dp(this, 20), 0);
        pill.setElevation(Ui.dp(this, 2));

        ImageView mag = new ImageView(this);
        mag.setImageResource(R.drawable.ic_search);
        pill.addView(mag, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));

        final EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.MUTED);
        search.setHint(T.t("ابحث بخصوصية مع Surf"));
        search.setTextSize(14);
        search.setBackgroundColor(0x00000000);
        search.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setImeOptions(EditorInfo.IME_ACTION_GO);
        pill.addView(search, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO) {
                    go(search.getText().toString());
                    return true;
                }
                return false;
            }
        });

        ImageButton goBtn = iconBtn(R.drawable.ic_arrow);
        goBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                go(search.getText().toString());
            }
        });
        pill.addView(goBtn, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));
        box.addView(pill, plp);

        String[][] sites = {
                {"DuckDuckGo", "https://duckduckgo.com"},
                {"Wikipedia", T.isEn() ? "https://en.wikipedia.org" : "https://ar.wikipedia.org"},
                {"GitHub", "https://github.com"},
                {"Reddit", "https://www.reddit.com"},
                {"YouTube", "https://m.youtube.com"},
                {"News", "https://news.google.com"},
                {"Weather", "https://weather.com"},
                {T.t("السجل"), ""},
        };
        android.widget.GridLayout grid = new android.widget.GridLayout(this);
        grid.setColumnCount(4);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = Ui.dp(this, 24);
        for (final String[] s : sites) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView dot = Ui.label(this, s[0].substring(0, 1), 17, Ui.TEXT, true);
            dot.setGravity(Gravity.CENTER);
            dot.setBackground(Ui.round(Ui.CARD2, 24, this));
            cell.addView(dot, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
            TextView name = Ui.label(this, s[0], 10, Ui.TEXT, false);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine(true);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 78), ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Ui.dp(this, 6);
            cell.addView(name, nlp);
            android.widget.GridLayout.LayoutParams cellLp =
                    new android.widget.GridLayout.LayoutParams(
                            android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f),
                            android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f));
            cellLp.setMargins(0, 0, 0, Ui.dp(this, 14));
            grid.addView(cell, cellLp);
            cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (s[1].length() == 0) showHistory();
                    else go(s[1]);
                }
            });
        }
        box.addView(grid, glp);
        sc.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return sc;
    }

    /** The start page shows only while the tab has no page loaded. */
    private void syncHome() {
        boolean home = current == null || TextUtils.isEmpty(current.url)
                || HOME_URL.equals(current.url) || "about:blank".equals(current.url);
        boolean priv = current != null && current.incognito;
        boolean flipped = priv != themePrivate;
        themePrivate = priv;
        Ui.setPrivate(priv);            // every sheet, dialog and chip built from now on is violet
        if (flipped) applyChromeTheme();
        if (homeView != null) homeView.setVisibility(home ? View.VISIBLE : View.GONE);
        if (tabCountBtn != null) tabCountBtn.setText(String.valueOf(Math.max(1, tabs.size())));
        if (topBar != null) topBar.setBackgroundColor(priv ? 0xFFF3EEFF : Ui.BAR);
        if (privateChip != null) {
            privateChip.setVisibility(priv ? View.VISIBLE : View.GONE);
        }
        if (privateLine != null) privateLine.setVisibility(priv ? View.VISIBLE : View.GONE);
        if (shieldMark != null) shieldMark.setPrivate(priv);
    }

    /**
     * Repaints the surfaces that were built before the palette flipped: the page area, the address
     * row, the bottom bar, the tab strip and the home page. Called only when private mode changes.
     */
    private void applyChromeTheme() {
        try {
            if (rootView != null) rootView.setBackgroundColor(Ui.BG);
            if (urlRow != null) urlRow.setBackgroundColor(Ui.BAR);
            if (bottomBar != null) bottomBar.setBackgroundColor(Ui.BAR);
            if (stripScroll != null) stripScroll.setBackgroundColor(Ui.BAR);
            if (contentBox != null) {
                View old = homeView;
                if (old != null) {
                    try { contentBox.removeView(old); } catch (Throwable ignored) { }
                }
                try {
                    homeView = buildHome();
                } catch (Throwable t) {
                    homeView = new View(this);
                }
                contentBox.addView(homeView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            updateTabStrip();
        } catch (Throwable ignored) { }
    }

    private ImageButton iconBtn(int res) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(res);
        b.setBackgroundColor(0x00000000);
        b.setPadding(Ui.dp(this, 7), Ui.dp(this, 7), Ui.dp(this, 7), Ui.dp(this, 7));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return b;
    }

    // ---------------------------------------------------------------- tabs

    /**
     * A tab opened from a private page is private too: "open in a new tab" must never drop the
     * user into the normal profile. From a normal page it is a normal tab.
     */
    Tab newTab(String url, boolean select) {
        boolean inherit = current != null && current.incognito;
        return newTab(url, select, inherit, false);
    }

    /** A private tab: its site's cookies and storage are cleared now and again when it closes. */
    Tab newTab(String url, boolean select, boolean incognito) {
        return newTab(url, select, incognito, incognito);
    }

    Tab newTab(String url, boolean select, boolean incognito, boolean wipeHost) {
        final Tab tab = new Tab();
        tab.incognito = incognito;
        if (incognito && wipeHost) {
            // Start logged out: whatever that host had is gone before the first request.
            Fire.clearHostCookies(url);
        }
        tab.id = "t" + (tabSeq++);
        tab.url = url == null ? "" : url;
        tab.web = createWebView(tab);
        // Every tab is its own WebView: the page scripts have to go in per instance, not once.
        NetHookScript.inject(tab.web);
        PageScanScript.inject(tab.web);
        LongPressScript.inject(tab.web);
        CaptureScript.inject(tab.web);
        TapScript.inject(tab.web);
        PageButton.inject(tab.web);
        webHost.addView(tab.web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // A background tab must not sit on top of the page the user is looking at: it is added
        // to the host but stays hidden until selectTab() shows it.
        tab.web.setVisibility(select ? View.VISIBLE : View.GONE);
        tabs.add(tab);
        updateTabStrip();
        if (select) {
            selectTab(tab);
            if (!inClose && tabsPage != null) hideOverlay();
        }
        if (!TextUtils.isEmpty(url) && !HOME_URL.equals(url)) tab.web.loadUrl(url, requestHeaders());
        return tab;
    }

    private WebView createWebView(Tab tab) {
        WebView w = new WebView(this);
        w.setBackgroundColor(Ui.BG);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        // target=_blank and window.open become tabs of our own instead of loading in place.
        s.setSupportMultipleWindows(true);
        if (Build.VERSION.SDK_INT >= 21) {
            // HTTPS-only promise: no insecure subresources on a secure page.
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }
        try {
            s.setGeolocationEnabled(false);   // asked for explicitly, per site, per time
        } catch (Throwable ignored) { }
        try {
            if (Build.VERSION.SDK_INT >= 26) s.setSafeBrowsingEnabled(true);
        } catch (Throwable ignored) { }
        String ua = Settings.desktopMode(this)
                ? UserAgent.desktop(null, UserAgent.CHROME_VERSION)
                : UserAgent.mobile(Build.VERSION.RELEASE, Build.MODEL, UserAgent.CHROME_VERSION);
        s.setUserAgentString(ua);
        try {
            CookieManager.getInstance().setAcceptCookie(true);
            if (Build.VERSION.SDK_INT >= 21) {
                CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
            }
        } catch (Exception ignored) { }

        new Thread(new Runnable() {
            public void run() {
                try {
                    PendingRecording.reconcile(getApplicationContext());
                } catch (Throwable ignored) { }
            }
        }, "pending-reconcile").start();

        PageFetch.setHost(new PageFetch.Host() {
            public boolean start(final String id, final String url) {
                final Tab t = current;
                if (t == null || t.web == null) return false;
                ui.post(new Runnable() {
                    public void run() {
                        try {
                            String js = id.startsWith("pb")
                                    ? PageFetch.scriptBase64(id, url)
                                    : PageFetch.script(id, url);
                            t.web.evaluateJavascript(js, null);
                        } catch (Exception e) {
                            PageFetch.complete(id, 0, "", e.toString());
                        }
                    }
                });
                return true;
            }
        });
        RecordService.cookies = new RecordService.Cookies() {
            public String forUrl(String url) {
                try {
                    return CookieManager.getInstance().getCookie(url);
                } catch (Exception e) {
                    return "";
                }
            }
        };
        try {
            // The app is light: never let the system repaint pages in dark mode.
            if (Build.VERSION.SDK_INT >= 33) w.getSettings().setAlgorithmicDarkeningAllowed(false);
            else if (Build.VERSION.SDK_INT >= 29) w.getSettings().setForceDark(0);
        } catch (Throwable ignored) { }
        w.setWebViewClient(new Client(tab));
        w.setWebChromeClient(new Chrome(tab));
        w.addJavascriptInterface(new Bridge(tab), "Android");
        w.setDownloadListener(new DownloadListener() {
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimeType, long contentLength) {
                onDownloadRequest(url, userAgent, contentDisposition, mimeType, contentLength);
            }
        });
        // Our long press is the primary path: it lives in the app, so a page cannot block it.
        // The WebView's own long click is always consumed, so the default menu never shows.
        w.setLongClickable(true);
        w.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                // Only consume: the touch watcher is the one path that opens the sheet, so the
                // WebView's own long click can never open a second one (or the default menu).
                return true;
            }
        });
        w.setOnTouchListener(longPressWatcher(w));
        return w;
    }

    void selectTab(Tab tab) {
        if (tab == null) return;
        Tab previous = current;
        if (previous != null && previous != tab && tabs.contains(previous)) captureThumb(previous);
        current = tab;
        resetGestureForTabChange();
        for (Tab t : tabs) t.web.setVisibility(t == tab ? View.VISIBLE : View.GONE);
        if (bar != null) bar.setText(HOME_URL.equals(tab.url) ? "" : tab.url);
        updateTabStrip();
        updateCounts();
        syncHome();
        Sniffer.activeTab = tab.id;
        dismissMenu();
        // Re-arm everything on the tab the user just switched to.
        NetHookScript.inject(tab.web);
        PageScanScript.inject(tab.web);
        LongPressScript.inject(tab.web);
        CaptureScript.inject(tab.web);
        TapScript.inject(tab.web);
        PageButton.inject(tab.web);
        if (blockerActive(tab.url)) OverlayScript.inject(tab.web);
        try { VideoRect.clear(); } catch (Throwable ignored) { }
    }

    void closeTab(Tab tab) {
        if (tab == null) return;
        if (tab.incognito) {
            try {
                Fire.tab(this, tab.web, tab.url, null);
            } catch (Throwable ignored) { }
        }
        int idx = tabs.indexOf(tab);
        tabs.remove(tab);
        boolean lastOne = tabs.isEmpty();
        freeThumb(tab);
        try {
            webHost.removeView(tab.web);
            tab.web.loadUrl("about:blank");
            tab.web.destroy();
        } catch (Exception ignored) { }
        inClose = true;       // closing from the tabs screen must not close that screen
        try {
            if (lastOne) {
                current = null;                       // nothing to inherit from a closed tab
                newTab(HOME_URL, true, false, false);
            } else if (current == tab) {
                selectTab(tabs.get(Math.max(0, Math.min(idx, tabs.size() - 1))));
            } else {
                updateTabStrip();
            }
        } finally {
            inClose = false;
        }
        // The last tab is gone: the tabs screen has nothing left to show, so it closes itself and
        // the user lands on the home page of the fresh tab, not on an empty grid.
        if (lastOne) {
            hideOverlay();
            syncHome();
        }
        updateCounts();
        if (tabsPage != null) tabsPage.refresh();
    }

    private void updateTabStrip() {
        if (tabCountBtn != null) tabCountBtn.setText(String.valueOf(Math.max(1, tabs.size())));
        if (tabsPage != null) tabsPage.refresh();
        if (tabStrip == null) return;
        tabStrip.removeAllViews();
        TextView add = Ui.label(this, "＋", 15, Ui.ACCENT, true);
        add.setGravity(Gravity.CENTER);
        add.setBackground(Ui.roundStroke(0x00000000, Ui.LINE, 10, this));
        add.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                newTab(HOME_URL, true);
            }
        });
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 28));
        addLp.setMargins(Ui.dp(this, 4), 0, 0, 0);
        tabStrip.addView(add, addLp);
        for (final Tab t : tabs) {
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            boolean active = t == current;
            chip.setBackground(active ? Ui.round(Ui.CARD2, 10, this)
                    : Ui.roundStroke(0x00000000, Ui.LINE, 10, this));
            chip.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 4), Ui.dp(this, 5));

            TextView label = Ui.label(this, (t.incognito ? "🕶 " : "") + shorten(t.label()), 12,
                    active ? Ui.TEXT : Ui.MUTED, active);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.dp(this, 92),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            chip.addView(label, llp);

            ImageView close = new ImageView(this);
            close.setImageResource(R.drawable.ic_close);
            close.setAlpha(active ? 0.9f : 0.5f);
            chip.addView(close, new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
            close.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    closeTab(t);
                }
            });

            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    selectTab(t);
                }
            });

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMargins(0, 0, Ui.dp(this, 6), 0);
            tabStrip.addView(chip, clp);
        }

        TextView plus = Ui.label(this, "+", 18, Ui.ACCENT, true);
        plus.setGravity(Gravity.CENTER);
        plus.setBackground(Ui.roundStroke(0x00000000, Ui.LINE, 10, this));
        plus.setPadding(Ui.dp(this, 12), Ui.dp(this, 2), Ui.dp(this, 12), Ui.dp(this, 2));
        plus.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                newTab(HOME_URL, true);
            }
        });
        tabStrip.addView(plus);
    }

    static String shorten(String s) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > 18 ? t.substring(0, 18) + "…" : t;
    }

    // ---------------------------------------------------------------- actions

    void go(String input) {
        String q = input == null ? "" : input.trim();
        if (q.length() == 0) return;
        boolean looksUrl = q.contains(".") && !q.contains(" ");
        String url;
        if (q.startsWith("http://") || q.startsWith("https://")) {
            url = q;
        } else if (looksUrl) {
            url = "https://" + q;
        } else {
            url = "https://www.google.com/search?q=" + Uri.encode(q);
        }
        int kind = M3u8.kindOf(url);
        if (kind == M3u8.KIND_FILE || kind == M3u8.KIND_HLS) {
            confirmDirectDownload(url, kind);
            return;
        }
        loadInApp(url);
        bar.clearFocus();
        android.view.inputmethod.InputMethodManager im =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(bar.getWindowToken(), 0);
    }

    private void confirmDirectDownload(final String url, final int kind) {
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("لينك فيديو"))
                .setMessage(T.t("تحب تنزّله على طول، ولا تفتحه في المتصفح؟"))
                .setPositiveButton(T.t("تنزيل"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        startDownload(url, kind, "");
                    }
                })
                .setNegativeButton(T.t("فتح"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        loadInApp(url);
                    }
                })
                .show();
    }

    void loadInApp(String url) {
        if (url == null || url.length() == 0) return;
        String low = url.toLowerCase();
        if (low.startsWith("http://") || low.startsWith("https://")) {
            if (current != null) {
                current.web.loadUrl(url, requestHeaders());
                if (bar != null) bar.setText(url);
            }
            return;
        }
        openExternal(url);
    }

    void openInNewTab(String url) {
        if (url == null || url.length() == 0) return;
        String low = url.toLowerCase();
        if (low.startsWith("http://") || low.startsWith("https://")) {
            newTab(url, true);
            return;
        }
        openExternal(url);
    }

    void openExternal(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast(T.t("مش قادر أفتح الرابط ده"));
        }
    }

    java.util.Map<String, String> requestHeaders() {
        java.util.Map<String, String> h = new java.util.HashMap<String, String>();
        h.put("Accept-Language", UserAgent.acceptLanguage(java.util.Locale.getDefault()));
        return h;
    }

    void applyUserAgent() {
        String ua = Settings.desktopMode(this)
                ? UserAgent.desktop(null, UserAgent.CHROME_VERSION)
                : UserAgent.mobile(Build.VERSION.RELEASE, Build.MODEL, UserAgent.CHROME_VERSION);
        for (Tab t : tabs) {
            try {
                t.web.getSettings().setUserAgentString(ua);
            } catch (Exception ignored) { }
        }
        android.util.Log.i("VidGrab", "user agent applied: " + ua
                + " | webview markers=" + UserAgent.hasWebViewMarkers(ua)
                + " | accept-language=" + UserAgent.acceptLanguage(java.util.Locale.getDefault()));
    }

    void startDownload(String url, int kind, String qualityLabel) {
        startDownload(url, kind, qualityLabel, "", "");
    }

    void startDownload(String url, int kind, String qualityLabel, String referer, String uaIn) {
        startDownload(url, kind, qualityLabel, referer, uaIn, "", "");
    }

    void startDownload(String url, int kind, String qualityLabel, String referer, String uaIn,
                       String dispName, String mime) {
        if (url == null || url.length() == 0) return;
        // A blob lives inside the page: the page has to hand it over.
        if (url.startsWith("blob:")) {
            startBlobDownload(url);
            return;
        }
        if (url.startsWith("data:")) {
            saveDataUrl(url, mime);
            return;
        }
        // A numbered part is one short-lived chunk of a stream: download the playlist instead.
        if (Sniffer.looksLikeSegment(url)) {
            Sniffer.Found pl = Sniffer.shared().playlistFor(url);
            if (pl != null) {
                toast(T.t("ده جزء من بث — هنزّل البث كامل"));
                url = pl.url;
                kind = M3u8.KIND_HLS;
                qualityLabel = "";
            }
        }
        String cookie = "";
        try {
            cookie = CookieManager.getInstance().getCookie(url);
        } catch (Exception ignored) { }
        String ref = referer != null && referer.length() > 0 ? referer
                : (current != null && current.url.length() > 0 ? current.url : url);
        String base = Naming.fromUrl(url);
        if (!Naming.hasMediaExt(base)) {
            String t = current == null ? "" : current.title.trim();
            if (t.length() > 0) base = t;
        }
        String ua = uaIn != null && uaIn.length() > 0 ? uaIn : "";
        if (ua.length() == 0) {
            try {
                ua = current.web.getSettings().getUserAgentString();
            } catch (Exception ignored) { }
        }
        DownloadService.start(this, url, ref, cookie == null ? "" : cookie, base, kind,
                qualityLabel == null ? "" : qualityLabel, ua,
                dispName == null ? "" : dispName, mime == null ? "" : mime);
        askNotificationPermission();
        toast(T.t("بدأ التحميل"));
        ui.postDelayed(refreshCounts, 300);
    }

    /** Messages from the floating button: "found" sets its label, "action" downloads or records. */
    private void onVideoEvent(String json, Tab tab) throws Exception {
        JSONObject o = new JSONObject(json);
        String type = o.optString("type");
        String src = o.optString("src");
        double duration = o.optDouble("duration", -1);
        boolean live = duration < 0;
        tab.videoSrc = src;
        tab.videoLive = live;

        if ("manifest".equals(type)) {
            if (src != null && src.length() > 0) {
                sniffer.add(src, tab.url, tab.label(), "", "", tab.id);
                ui.post(refreshCounts);
            }
            return;
        }
        if ("found".equals(type)) {
            tab.videoDrm = o.optBoolean("drm", false);
            if (tab.videoDrm) {
                PageButton.setLabel(tab.web, src, T.t("محمي DRM"), "drm");
            } else {
                PageButton.setLabel(tab.web, src, live ? T.t("تسجيل") : T.t("تحميل"), "idle");
            }
            return;
        }
        if (!"action".equals(type)) return;
        if (tab.videoDrm) {
            toast(T.t("المحتوى ده محمي بـDRM، ومش بينفع يتسجل ولا يتنزّل"));
            return;
        }

        boolean recordingThis = RecordService.isRecording()
                && src != null && src.equals(RecordService.recordSrc);
        if (recordingThis) {
            RecordService.stop(this);
            PageButton.setLabel(tab.web, src, live ? T.t("تسجيل") : T.t("تحميل"), "idle");
            toast(T.t("بيوقف التسجيل ويحفظ الملف"));
            return;
        }

        String resolved = resolveVideoUrl(src, tab);
        if (resolved == null) {
            toast(lastResolveReason.length() > 0 ? lastResolveReason
                    : T.t("مش لاقي لينك بث للصفحة دي — جرّب تشغيل الفيديو تاني"));
            return;
        }
        if (RecordService.isRecording()) RecordService.stop(this);

        String cookie = "";
        try {
            cookie = CookieManager.getInstance().getCookie(resolved);
        } catch (Exception ignored) { }
        String ua = "";
        try {
            ua = tab.web.getSettings().getUserAgentString();
        } catch (Exception ignored) { }

        if (live) {
            String recRef = lastResolveReferer.length() > 0 ? lastResolveReferer : tab.url;
            String recUa = lastResolveUa.length() > 0 ? lastResolveUa : ua;
            RecordService.start(this, resolved, recRef, cookie == null ? "" : cookie, recUa,
                    Naming.fromUrl(resolved), tab.id, tab.url);
            RecordService.recordSrc = src;
            PageButton.setLabel(tab.web, src, T.t("إيقاف ●"), "recording");
            toast(T.t("بدأ التسجيل — دوس تاني عشان توقف وتحفظ"));
            return;
        }
        int kind = M3u8.kindOf(resolved) == M3u8.KIND_HLS ? M3u8.KIND_HLS : M3u8.KIND_FILE;
        startDownload(resolved, kind, "", tab.url, ua, "", "");
        PageButton.setLabel(tab.web, src, T.t("تحميل"), "idle");
    }

    /** The element's own URL when it has one, otherwise the best sniffed stream for this tab. */
    private String lastResolveReason = "";
    private String lastResolveReferer = "";
    private String lastResolveUa = "";

    /** The element's own URL when it has one, otherwise the best sniffed stream for this tab. */
    private String resolveVideoUrl(String src, Tab tab) {
        lastResolveReason = "";
        lastResolveReferer = "";
        lastResolveUa = "";
        if (src != null && (src.startsWith("http://") || src.startsWith("https://"))) return src;
        Sniffer.Found hls = null;
        Sniffer.Found other = null;
        boolean sawDash = false;
        for (Sniffer.Found f : sniffer.listNewestFirst()) {
            if (tab != null && f.tabId.length() > 0 && !f.tabId.equals(tab.id)) continue;
            if (f.kind == M3u8.KIND_HLS) {
                if (hls == null) hls = f;
            } else if (f.kind == M3u8.KIND_DASH) {
                sawDash = true;
            } else if (other == null) {
                other = f;
            }
        }
        Sniffer.Found pick = hls != null ? hls : other;
        if (pick != null) {
            lastResolveReferer = pick.referer == null ? "" : pick.referer;
            lastResolveUa = pick.ua == null ? "" : pick.ua;
            return pick.url;
        }
        if (sawDash) {
            lastResolveReason = T.t("الصفحة دي بتبث DASH (mpd) والتسجيل منه مش مدعوم — جرّب صفحة بتبث HLS");
        } else if (src != null && src.startsWith("blob:")) {
            lastResolveReason = T.t("المشغل بيستخدم MSE ومفيش مانيفست ظاهر في الشبكة — ")
                    + T.t("شغّل الفيديو 3 ثواني وبعدين اضغط تسجيل تاني");
        } else {
            lastResolveReason = T.t("مفيش لينك بث ظاهر في الصفحة دي — جرّب تشغيل الفيديو الأول");
        }
        return null;
    }

    /** Long press on a link or an image opens the page menu instead of the text handles. */
    private static final int LONG_PRESS_MS = 480;

    /**
     * One long press = one gesture. The sheet may open at most once per gesture, never while
     * another sheet is up, and never from a press that is not physically happening: every path
     * (touch timer, WebView long click, page script) goes through menuAllowed().
     */
    /** Where the finger landed, in screen coordinates: the long-press menu is pinned there. */
    private float lastTouchScreenX;
    private float lastTouchScreenY;
    private long lastPageTapAt;
    private String lastPageTapHref = "";
    private boolean fingerDown;
    private boolean gestureMenuShown;
    private boolean gestureCancelSent;
    private long gestureUpAt;

    private boolean menuAllowed() {
        if (activeMenu != null) return false;
        if (gestureMenuShown) return false;
        long now = System.currentTimeMillis();
        if (now < suppressMenuUntil) return false;
        // A sheet belongs to a finger that is still on the page. The short tail after a lift keeps
        // the page-script path working; a longer one let a plain tap open a sheet after the fact.
        return fingerDown || now - gestureUpAt < 250;
    }

    /** Call when a sheet is about to open from a press: the gesture is spent. */
    private void consumeGesture() {
        gestureMenuShown = true;
        gestureCancelSent = false;
    }

    /** After a tab switch nothing from the old gesture may open a sheet on the new page. */
    private void resetGestureForTabChange() {
        fingerDown = false;
        gestureMenuShown = true;
        gestureCancelSent = true;
        suppressMenuUntil = Math.max(suppressMenuUntil, System.currentTimeMillis() + 1500);
    }

    /** Watches touches without stealing them, so scrolling still works. */
    private View.OnTouchListener longPressWatcher(final WebView w) {
        final float[] down = new float[2];
        final Runnable[] pending = new Runnable[1];
        return new View.OnTouchListener() {
            public boolean onTouch(View v, final MotionEvent e) {
                int act = e.getActionMasked();
                if (act != MotionEvent.ACTION_DOWN && gestureMenuShown && fingerDown) {
                    // The sheet already opened from this gesture: the rest of it (moves and the
                    // lift) must not reach the page, or it can be read as a tap or a second press.
                    if (pending[0] != null) {
                        w.removeCallbacks(pending[0]);
                        pending[0] = null;
                    }
                    if (!gestureCancelSent) {
                        gestureCancelSent = true;
                        try {
                            MotionEvent c = MotionEvent.obtain(e);
                            c.setAction(MotionEvent.ACTION_CANCEL);
                            w.onTouchEvent(c);
                            c.recycle();
                        } catch (Throwable ignored) { }
                    }
                    if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                        fingerDown = false;
                        gestureUpAt = System.currentTimeMillis();
                    }
                    return true;
                }
                switch (act) {
                    case MotionEvent.ACTION_DOWN: {
                        fingerDown = true;
                        try {
                            lastTouchScreenX = e.getRawX();
                            lastTouchScreenY = e.getRawY();
                        } catch (Throwable ignored) { }
                        gestureMenuShown = false;
                        gestureCancelSent = false;
                        pullFired = false;
                        pullArmed = current != null && current.web == w && pageScrollY <= 4
                                && !HOME_URL.equals(current.url)
                                && !"about:blank".equals(current.url);
                        down[0] = e.getX();
                        down[1] = e.getY();
                        final float x = down[0], y = down[1];
                        if (pending[0] != null) w.removeCallbacks(pending[0]);
                        pending[0] = null;
                        if (activeMenu != null) break;   // a sheet is up: no new press
                        final Runnable fire = new Runnable() {
                            public void run() {
                                if (!menuAllowed()) return;
                                try { w.performHapticFeedback(
                                        android.view.HapticFeedbackConstants.LONG_PRESS); }
                                catch (Throwable ignored) { }
                                longPressAt(w, x, y);
                            }
                        };
                        pending[0] = fire;
                        w.postDelayed(fire, LONG_PRESS_MS);
                        break;
                    }
                    case MotionEvent.ACTION_MOVE: {
                        if (pullArmed && !pullFired) {
                            float dy = e.getY() - down[1];
                            float dx = Math.abs(e.getX() - down[0]);
                            if (dy > Ui.dp(MainActivity.this, 90) && dx < Ui.dp(MainActivity.this, 70)) {
                                pullFired = true;
                                pullArmed = false;
                                if (pending[0] != null) {
                                    w.removeCallbacks(pending[0]);
                                    pending[0] = null;
                                }
                                reloadCurrent();
                            }
                        }
                        int slop = Ui.dp(MainActivity.this, 10);
                        if (pending[0] != null
                                && (Math.abs(e.getX() - down[0]) > slop
                                        || Math.abs(e.getY() - down[1]) > slop)) {
                            w.removeCallbacks(pending[0]);
                            pending[0] = null;
                        }
                        break;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (pending[0] != null) w.removeCallbacks(pending[0]);
                        pending[0] = null;
                        fingerDown = false;
                        gestureUpAt = System.currentTimeMillis();
                        break;
                }
                return false;
            }
        };
    }

    /** Pull to refresh: the page is at the top and the finger dragged down far enough. */
    void reloadCurrent() {
        final Tab t = current;
        if (t == null || t.web == null) return;
        toast(T.t("جاري التحديث…"));
        try {
            t.web.reload();
        } catch (Throwable ignored) { }
    }

    /** Ask the page what sits under the finger; the answer comes back through the bridge. */
    private void longPressAt(final WebView w, float viewX, float viewY) {
        float d = getResources().getDisplayMetrics().density;
        if (d <= 0) d = 1f;
        final float cssX = viewX / d;
        final float cssY = viewY / d;
        // Players put a transparent click layer over the video, and some pages wrap the player in
        // another element: look for the video the finger is really over, not only the top element.
        String js = "(function(){try{"
                + "var x=" + cssX + ",y=" + cssY + ";"
                + "var el=document.elementFromPoint(x,y);"
                + "function vidAt(){"
                + "try{if(el&&el.closest){var c=el.closest('video,audio');if(c)return c;}}catch(e){}"
                + "var all=document.querySelectorAll('video');"
                + "for(var i=0;i<all.length;i++){var r=all[i].getBoundingClientRect();"
                + "if(r.width>40&&r.height>40&&x>=r.left&&x<=r.right&&y>=r.top&&y<=r.bottom)"
                + "return all[i];}"
                + "return null;}"
                + "var v=vidAt();"
                + "var t=el?((el.tagName||'').toLowerCase()):'';"
                + "if(!v&&!el)return;"
                + "var o={tag:t,src:'',poster:'',href:'',w:0,h:0,x:0,y:0,"
                + "dpr:window.devicePixelRatio||1};"
                + "if(v){o.tag=(v.tagName||'').toLowerCase();o.src=v.currentSrc||v.src||'';"
                + "o.poster=v.poster||'';}"
                + "else if(t==='img'&&el){o.src=el.currentSrc||el.src||'';}"
                + "try{var a=el&&el.closest?el.closest('a'):null;if(a&&a.href)o.href=a.href;}catch(e){}"
                + "var box=(v||el).getBoundingClientRect();"
                + "o.w=box.width;o.h=box.height;o.x=box.left;o.y=box.top;"
                + "Android.longPress(JSON.stringify(o));"
                + "}catch(e){}})();";
        try {
            w.evaluateJavascript(js, null);
        } catch (Throwable ignored) { }
        // If the page could not answer, the hit test still knows images and links.
        w.postDelayed(new Runnable() {
            public void run() {
                if (!menuAllowed()) return;
                if (System.currentTimeMillis() - lastLongPressAt > 600) handleLongPress(w);
            }
        }, 260);
    }

    private volatile long lastLongPressAt = 0;

    private boolean handleLongPress(final WebView w) {
        if (!menuAllowed()) return true;   // consumed: never fall through to the default menu
        WebView.HitTestResult r = w.getHitTestResult();
        if (r == null) return false;
        String extra = r.getExtra();
        int type = r.getType();
        if (type == WebView.HitTestResult.IMAGE_TYPE) {
            showPageMenu(null, extra);
            return true;
        }
        if (type == WebView.HitTestResult.SRC_ANCHOR_TYPE) {
            showPageMenu(extra, null);
            return true;
        }
        if (type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
            Handler h = new Handler(Looper.getMainLooper(), new Handler.Callback() {
                public boolean handleMessage(Message msg) {
                    String link = null;
                    String img = null;
                    if (msg.getData() != null) {
                        link = msg.getData().getString("url");
                        img = msg.getData().getString("src");
                    }
                    if ((link == null || link.length() == 0) && (img == null || img.length() == 0)) {
                        WebView.HitTestResult hit = w.getHitTestResult();
                        if (hit != null) img = hit.getExtra();
                    }
                    // Same rule as the script path: a link wins over the image inside it.
                    if (link != null && link.length() > 0) img = null;
                    if (menuAllowed()) showPageMenu(link, img);
                    return true;
                }
            });
            w.requestFocusNodeHref(h.obtainMessage());
            return true;
        }
        return false;
    }

    /** Our own menu for a long-pressed video, instead of the WebView default. */
    private void handleLongPressJson(String json, Tab tab) {
        if (json == null) return;
        if (tab != current) return;        // a page in a background tab cannot open our sheet
        if (!menuAllowed()) return;
        String tag = "", src = "", poster = "", href = "";
        double w = 0, h = 0, x = 0, y = 0, dpr = 1;
        try {
            JSONObject o = new JSONObject(json);
            tag = o.optString("tag", "");
            src = o.optString("src", "");
            poster = o.optString("poster", "");
            href = o.optString("href", "");
            w = o.optDouble("w", 0);
            h = o.optDouble("h", 0);
            x = o.optDouble("x", 0);
            y = o.optDouble("y", 0);
            dpr = o.optDouble("dpr", 1);
        } catch (Exception e) {
            return;
        }
        if (w > 0 && h > 0) VideoRect.set(x, y, w, h, dpr);
        String text = "";
        try {
            text = new JSONObject(json).optString("text", "");
        } catch (Exception ignored) { }

        // Nothing worth a sheet here: leave the gesture to the hit-test fallback instead of
        // marking it spent, or a player under a click layer would never open the menu.
        if ("iframe".equals(tag) || "frame".equals(tag)) {
            // A player inside another frame cannot be read from here: hand over what the network
            // layer already saw, which is the only way in for those sites.
            long now0 = System.currentTimeMillis();
            if (now0 - lastMenuAt < 700) return;
            lastLongPressAt = now0;
            lastMenuAt = now0;
            consumeGesture();
            openMediaSheet();
            return;
        }
        boolean actionable = ("img".equals(tag) && src.length() > 0)
                || "video".equals(tag) || "audio".equals(tag)
                || (src.length() > 0 && (isVideoUrl(src) || isImageUrl(src)))
                || (href.length() > 0 && (isVideoUrl(href) || isImageUrl(href)));
        if (!actionable) return;
        long now = System.currentTimeMillis();
        if (now - lastMenuAt < 700) return;   // the JS path and the touch path both fire
        lastLongPressAt = now;
        lastMenuAt = now;

        // An image is an image, whatever its URL looks like: thumbnails served from CDNs often
        // carry no extension at all. Only a real media element, or a URL that really is a video,
        // gets the video sheet.
        // One classifier for every path (PageMenu): a link press is a link press, image or not.
        int kindOfPress = PageMenu.kind(tag, href, src);
        boolean isImage = "img".equals(tag);
        boolean isMedia = "video".equals(tag) || "audio".equals(tag);
        if (isImage && src.length() > 0) {
            // An image inside a link is a link press: no image rows next to the link rows.
            showPageMenu(kindOfPress == PageMenu.IMAGE ? null : href,
                    kindOfPress == PageMenu.IMAGE ? src : null, text);
            return;
        }
        if (isMedia) {
            if (src.length() > 0) showVideoMenu(src, poster, href);
            else if (href.length() > 0) showPageMenu(href, null, text);
            return;
        }
        if (src.length() > 0 && isVideoUrl(src)) {
            showVideoMenu(src, poster, href);
            return;
        }
        String image = kindOfPress == PageMenu.IMAGE ? src : "";
        if (href.length() > 0 || image.length() > 0) {
            showPageMenu(href.length() > 0 ? href : null, image.length() > 0 ? image : null, text);
        }
    }

    /** تنزيل / تسجيل / اختيار الجودة for a long-pressed video element, in a menu at the finger. */
    private void showVideoMenu(final String src, final String poster, final String href) {
        consumeGesture();
        final String pageUrl = current != null ? current.url : "";
        final AnchorMenu menu = new AnchorMenu(this);
        String vidHost = Naming.hostOf(src);
        if (vidHost.length() == 0) vidHost = Naming.hostOf(pageUrl);   // blob:/data: have no host
        menu.header(T.t("فيديو · ") + vidHost);
        // "New tab" is the first row, the way the user asked for it.
        if (href != null && href.length() > 0) {
            menu.add(R.drawable.ic_tab_new, T.t("تاب جديد"), Ui.TEXT, new Runnable() {
                public void run() {
                    newTab(href, true);
                }
            });
        }

        menu.add(R.drawable.ic_download, T.t("تنزيل الفيديو"), Ui.ACCENT, new Runnable() {
            public void run() {
                Tab tab = current;
                String resolved = resolveVideoUrl(src, tab);
                if (resolved == null) {
                    if (src != null && src.startsWith("blob:")) showMemoryVideoDialog();
                    else toast(lastResolveReason.length() > 0 ? lastResolveReason
                            : T.t("مفيش لينك بث ظاهر في الصفحة دي — جرّب تشغيل الفيديو الأول"));
                    return;
                }
                String ref = lastResolveReferer.length() > 0 ? lastResolveReferer : pageUrl;
                String ua = lastResolveUa;
                int kind = M3u8.kindOf(resolved) == M3u8.KIND_HLS
                        ? M3u8.KIND_HLS : M3u8.KIND_FILE;
                if (kind == M3u8.KIND_HLS) {
                    Sniffer.Found f = new Sniffer.Found();
                    f.url = resolved;
                    f.kind = kind;
                    f.pageUrl = pageUrl;
                    final String refIn = ref;
                    final String uaIn = ua;
                    MediaSheet.pick(MainActivity.this, f, pageUrl, new MediaSheet.Listener() {
                        public void onPick(String url, int k, String quality, String referer,
                                           String ua) {
                            startDownload(url, k, quality,
                                    referer == null || referer.length() == 0 ? refIn : referer,
                                    ua == null || ua.length() == 0 ? uaIn : ua);
                        }
                    });
                } else {
                    startDownload(resolved, M3u8.KIND_FILE, "", ref, ua);
                }
            }
        });
        menu.add(R.drawable.ic_settings, T.t("اختيار الجودة"), Ui.TEXT, new Runnable() {
            public void run() {
                String resolved = resolveVideoUrl(src, current);
                Sniffer.Found f = new Sniffer.Found();
                f.url = resolved == null ? src : resolved;
                f.kind = M3u8.kindOf(f.url);
                f.pageUrl = pageUrl;
                MediaSheet.pick(MainActivity.this, f, pageUrl, new MediaSheet.Listener() {
                    public void onPick(String url, int k, String quality, String referer,
                                       String ua) {
                        startDownload(url, k, quality, referer, ua);
                    }
                });
            }
        });
        menu.add(R.drawable.ic_record, T.t("تسجيل الشاشة"), Ui.TEXT, new Runnable() {
            public void run() {
                try {
                    Intent i = new Intent(MainActivity.this, ConsentActivity.class);
                    i.putExtra("audio", Settings.screenAudio(MainActivity.this));
                    i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
                    startActivity(i);
                } catch (Throwable t) {
                    toast(T.t("مش قادر أبدأ التسجيل"));
                }
            }
        });
        menu.add(R.drawable.ic_copy_link, T.t("نسخ اللينك"), Ui.TEXT, new Runnable() {
            public void run() {
                // A blob: handle is useless outside the page: copy the resolved stream when we have
                // one, and fall back to what the element reported.
                String resolved = resolveVideoUrl(src, current);
                copyToClipboard(resolved == null || resolved.length() == 0 ? src : resolved,
                        T.t("لينك الفيديو"));
            }
        });
        if (poster != null && poster.length() > 0) {
            menu.add(R.drawable.ic_media, T.t("تنزيل الغلاف"), Ui.TEXT, new Runnable() {
                public void run() {
                    startDownload(poster, M3u8.KIND_FILE, "", pageUrl, "");
                }
            });
        }
        menu.add(R.drawable.ic_record, CaptureStore.armed() ? T.t("إيقاف الالتقاط وحفظه")
                : T.t("التقاط البث"), Ui.TEXT, new Runnable() {
            public void run() {
                toggleCapture();
            }
        });
        menu.add(R.drawable.ic_refresh, T.t("التقط من الصفحة"), Ui.TEXT, new Runnable() {
            public void run() {
                rescanCurrent();
            }
        });
        menu.showAt(lastTouchScreenX, lastTouchScreenY);
    }

    /** Bottom-style menu for a long-pressed link or image. */
    /** The path only: a query string must not decide whether something is a video. */
    private static String pathOf(String url) {
        if (url == null) return "";
        String u = url;
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        int h = u.indexOf('#');
        if (h >= 0) u = u.substring(0, h);
        return u.toLowerCase(java.util.Locale.US);
    }

    static boolean isVideoUrl(String url) {
        String p = pathOf(url);
        if (p.length() == 0) return false;
        String[] exts = {".mp4", ".m4v", ".webm", ".mkv", ".mov", ".m3u8", ".mpd", ".ts",
                ".flv", ".avi", ".mp3", ".m4a", ".aac", ".ogg", ".opus"};
        for (String e : exts) if (p.endsWith(e)) return true;
        return p.contains(".m3u8") || p.contains("manifest.mpd");
    }

    static boolean isImageUrl(String url) {
        String p = pathOf(url);
        if (p.length() == 0) return false;
        String[] exts = {".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".svg", ".avif",
                ".heic", ".ico"};
        for (String e : exts) if (p.endsWith(e)) return true;
        return false;
    }

    private void showPageMenu(final String link, final String imageUrl) {
        showPageMenu(link, imageUrl, "");
    }

    /** Long-press menu for a link, an image, or both, with the element's own text when we have it. */
    private void showPageMenu(final String link, final String imageUrl, final String text) {
        consumeGesture();
        boolean hasLink = link != null && link.length() > 0;
        // One rule for every caller: a press inside a link is a link press, never a mixed menu.
        final String image = hasLink ? null : imageUrl;
        boolean hasImage = image != null && image.length() > 0;
        if (!hasLink && !hasImage) return;

        final AnchorMenu menu = new AnchorMenu(this);
        menu.header(hasLink ? Naming.hostOf(link) : T.t("صورة"));

        if (hasLink) {
            final boolean linkIsFile = NewWindow.isFileLink(link) || link.startsWith("data:");
            // "New tab" first, the way the user asked for it in every menu.
            menu.add(R.drawable.ic_tab_new, T.t("تاب جديد"), Ui.TEXT, new Runnable() {
                public void run() {
                    newTab(link, true);
                }
            });
            menu.add(R.drawable.ic_arrow, T.t("فتح"), Ui.ACCENT, new Runnable() {
                public void run() {
                    go(link);
                }
            });
            menu.add(R.drawable.ic_new_tab_bg, T.t("في الخلفية"), Ui.TEXT, new Runnable() {
                public void run() {
                    newTab(link, false);
                    toast(T.t("اتفتح في تاب جديد"));
                }
            });
            menu.add(R.drawable.ic_copy_link, T.t("نسخ العنوان"), Ui.TEXT, new Runnable() {
                public void run() {
                    copyToClipboard(link, T.t("عنوان اللينك"));
                }
            });
            if (text != null && text.trim().length() > 0) {
                menu.add(R.drawable.ic_copy_text, T.t("نسخ النص"), Ui.TEXT, new Runnable() {
                    public void run() {
                        copyToClipboard(text, T.t("النص"));
                    }
                });
            }
            menu.add(R.drawable.ic_share, T.t("مشاركة"), Ui.TEXT, new Runnable() {
                public void run() {
                    shareText(link);
                }
            });
            if (linkIsFile) {
                menu.add(R.drawable.ic_download, T.t("تنزيل الملف"), Ui.ACCENT, new Runnable() {
                    public void run() {
                        int kind = M3u8.kindOf(link) == M3u8.KIND_HLS
                                ? M3u8.KIND_HLS : M3u8.KIND_FILE;
                        startDownload(link, kind, "");
                    }
                });
            }
            final String linkHost = Guard.normalize(link);
            if (linkHost.length() > 0) {
                final boolean guarded = Guard.isProtected(this, linkHost);
                menu.add(R.drawable.ic_shield, guarded
                        ? T.t("شيل الحماية") : T.t("حماية المسح"),
                        guarded ? Ui.TEXT : Ui.OK, new Runnable() {
                    public void run() {
                        if (guarded) {
                            Guard.unprotect(MainActivity.this, Guard.covering(MainActivity.this, linkHost));
                            toast(T.t("الموقع اتشال من القائمة المحمية"));
                        } else {
                            Guard.protect(MainActivity.this, linkHost);
                            toast(T.t("الموقع بقى محمي — الحرق مش هيلمس بياناته"));
                        }
                    }
                });
            }
            menu.separator();
            menu.add(R.drawable.ic_external, T.t("متصفح خارجي"), Ui.TEXT, new Runnable() {
                public void run() {
                    openExternal(link);
                }
            });
        }
        if (hasImage) {
            menu.add(R.drawable.ic_tab_new, T.t("تاب جديد"), Ui.TEXT, new Runnable() {
                public void run() {
                    newTab(image, true);
                }
            });
            menu.add(R.drawable.ic_download, T.t("تنزيل الصورة", "Download image"), Ui.ACCENT,
                    new Runnable() {
                        public void run() {
                            startDownload(image, M3u8.KIND_FILE, "", link == null ? "" : link,
                                    "", "", "");
                        }
                    });
            menu.add(R.drawable.ic_media, T.t("فتح الصورة", "Open image"), Ui.TEXT, new Runnable() {
                public void run() {
                    go(image);
                }
            });
            menu.add(R.drawable.ic_copy_text, T.t("نسخ الصورة", "Copy image"), Ui.TEXT,
                    new Runnable() {
                        public void run() {
                            copyImage(image);
                        }
                    });
            menu.add(R.drawable.ic_copy_link, T.t("نسخ اللينك"), Ui.TEXT, new Runnable() {
                public void run() {
                    copyToClipboard(image, T.t("لينك الصورة"));
                }
            });
            menu.add(R.drawable.ic_share, T.t("مشاركة الصورة", "Share image"), Ui.TEXT,
                    new Runnable() {
                        public void run() {
                            shareText(image);
                        }
                    });
            final String imgHost = Guard.normalize(image);
            if (imgHost.length() > 0) {
                final boolean imgGuarded = Guard.isProtected(this, imgHost);
                menu.add(R.drawable.ic_shield, imgGuarded
                        ? T.t("شيل الحماية") : T.t("حماية المسح"),
                        imgGuarded ? Ui.TEXT : Ui.OK, new Runnable() {
                    public void run() {
                        if (imgGuarded) {
                            Guard.unprotect(MainActivity.this, Guard.covering(MainActivity.this, imgHost));
                            toast(T.t("الموقع اتشال من القائمة المحمية"));
                        } else {
                            Guard.protect(MainActivity.this, imgHost);
                            toast(T.t("الموقع بقى محمي — الحرق مش هيلمس بياناته"));
                        }
                    }
                });
            }
            menu.add(R.drawable.ic_search, T.t("بحث بالصورة"), Ui.TEXT, new Runnable() {
                public void run() {
                    try {
                        String u = "https://lens.google.com/uploadbyurl?url="
                                + java.net.URLEncoder.encode(image, "UTF-8");
                        newTab(u, true);
                    } catch (Exception e) {
                        toast(T.t("مش قادر أفتح البحث"));
                    }
                }
            });
        }
        menu.showAt(lastTouchScreenX, lastTouchScreenY);
    }

    /** The one page menu that can be on screen. Anything that replaces or leaves the page kills it. */
    private android.app.AlertDialog activeMenu;
    private long suppressMenuUntil;
    private FrameLayout topBar;
    private TextView privateChip;
    private View privateLine;
    private ShieldMark shieldMark;
    private Runnable suggestTick;
    private long lastMenuAt;

    void dismissMenu() {
        AnchorMenu.close();
        android.app.AlertDialog d = activeMenu;
        activeMenu = null;
        if (d != null) {
            try { d.dismiss(); } catch (Throwable ignored) { }
        }
    }

    private void presentMenu(final android.app.AlertDialog dlg) {
        dismissMenu();
        activeMenu = dlg;
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface d) {
                if (activeMenu == dlg) activeMenu = null;
            }
        });
        try {
            // Every sheet closes on a tap outside it and on the back gesture.
            dlg.setCancelable(true);
            dlg.setCanceledOnTouchOutside(true);
            dlg.show();
            // Menus drop from the top-right corner, under the ⋯ button.
            if (dlg.getWindow() != null) {
                dlg.getWindow().setGravity(Gravity.TOP | Gravity.END);
                android.view.WindowManager.LayoutParams lp = dlg.getWindow().getAttributes();
                lp.x = Ui.dp(this, 10);
                lp.y = Ui.dp(this, 58);
                dlg.getWindow().setAttributes(lp);
            }
        } catch (Throwable t) {
            activeMenu = null;
        }
    }

    /** Two rows that make a misbehaving site usable again, remembered per host. */
    private void addSiteRows(LinearLayout box, final android.app.AlertDialog dlg) {
        final String host = Naming.hostOf(current == null ? "" : current.url);
        if (host.length() == 0) return;
        boolean compat = Settings.compatMode(this, host);
        addMenuRow(box, dlg, (compat ? T.t("وضع متوافق: مفعّل ✓ — دوس لإيقافه")
                : T.t("وضع متوافق لهذا الموقع (يوقف إخفاء الطبقات والحارس)")), Ui.TEXT, new Runnable() {
            public void run() {
                boolean now = !Settings.compatMode(MainActivity.this, host);
                Settings.setCompatMode(MainActivity.this, host, now);
                if (current != null) setCompatFlag(current.web, current.url);
                toast(now ? T.t("وضع متوافق اتفعّل لـ") + host : T.t("وضع متوافق اتقفل لـ") + host);
            }
        });
        boolean off = Settings.siteOff(this, host);
        addMenuRow(box, dlg, (off ? T.t("حجب الإعلانات: متوقف لهذا الموقع — دوس لتشغيله")
                : T.t("إيقاف حجب الإعلانات لهذا الموقع")), Ui.TEXT, new Runnable() {
            public void run() {
                boolean nowOff = !Settings.siteOff(MainActivity.this, host);
                Settings.setSiteOff(MainActivity.this, host, nowOff);
                toast(nowOff ? T.t("الحجب اتوقف لـ") + host : T.t("الحجب رجع لـ") + host);
                if (current != null) current.web.reload();
            }
        });
    }

    private void addMenuRow(LinearLayout box, final android.app.AlertDialog dlg, String text,
                            int color, final Runnable action) {
        TextView row = Ui.label(this, text, 15, color, false);
        int p = Ui.dp(this, 12);
        row.setPadding(p, p, p, p);
        row.setBackground(Ui.roundStroke(0x00000000, Ui.LINE, 12, this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 6);
        row.setLayoutParams(lp);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                // Close first, and keep any long-press from the same gesture from re-opening
                // the sheet behind the action the user just picked.
                suppressMenuUntil = System.currentTimeMillis() + 1500;
                try {
                    dlg.dismiss();
                } catch (Throwable ignored) { }
                ui.postDelayed(action, 120);
            }
        });
        box.addView(row);
    }

    private void copyToClipboard(String text, String what) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("vidgrab", text));
                toast(T.t("اتنسخ: ") + what);
                return;
            }
        } catch (Exception ignored) { }
        toast(T.t("مش قادر أنسخ"));
    }

    private void shareText(String text) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(i, T.t("مشاركة اللينك")));
        } catch (Exception e) {
            toast(T.t("مفيش تطبيق يشارك"));
        }
    }

    /** Every browser download lands here: media goes straight in, other files ask first. */
    private void onDownloadRequest(String url, String userAgent, String contentDisposition,
                                   String mimeType, long contentLength) {
        if (url == null || url.length() == 0) return;
        String mime = mimeType == null ? "" : mimeType.toLowerCase(Locale.US);
        if (url.startsWith("blob:")) {
            startBlobDownload(url);
            return;
        }
        if (url.startsWith("data:")) {
            saveDataUrl(url, mimeType);
            return;
        }
        String disp = Naming.fileNameFromDisposition(contentDisposition);
        int kind = M3u8.kindOf(url) == M3u8.KIND_HLS ? M3u8.KIND_HLS : M3u8.KIND_FILE;
        boolean html = mime.startsWith("text/html") || mime.startsWith("application/xhtml");
        if (html && disp.length() == 0) {
            toast(T.t("الرابط ده صفحة ويب مش ملف"));
            return;
        }
        boolean media = kind == M3u8.KIND_HLS || Naming.isMediaMime(mimeType)
                || Naming.hasMediaExt(Naming.fromUrl(url)) || Naming.hasMediaExt(disp);
        if (media) {
            startDownload(url, kind, "", "", userAgent, disp, mimeType);
        } else {
            confirmFileDownload(url, userAgent, disp, mimeType, contentLength);
        }
    }

    /**
     * A blob: URL lives inside the page, so the page is the only one that can read it. It streams
     * the bytes over in chunks; a MediaSource blob refuses to be read, and then the honest answer
     * is "record it" rather than a broken file.
     */
    /**
     * The player builds the video in memory, so there is no file to fetch. Say so in a dialog that
     * stays until it is answered, and offer the thing that does work: record the stream itself.
     */
    void showMemoryVideoDialog() {
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("الفيديو ده مش ملف"))
                .setMessage(T.t("المشغّل ده بيجمّع الفيديو في الذاكرة — مش بيتنزّل كملف.")
                        + "\n\n"
                        + T.t("الحل: سجّل البث نفسه من داخل المتصفح — التطبيق بيسجل طلبات المشغّل ")
                        + T.t("ويحوّلها MP4. شغّل الفيديو وبعدها وقّف التسجيل من القايمة."))
                .setPositiveButton(T.t("سجّل من داخل المتصفح"),
                        new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int w) {
                                toggleTeeRecording();
                            }
                        })
                .setNegativeButton(T.t("تمام"), null)
                .show();
    }

    /** Records the stream the player asks for, straight from the browser, and saves it as MP4. */
    void toggleTeeRecording() {
        if (TeeSession.armed()) {
            try {
                File f = TeeSession.finish();
                String name = SavePlan.recordingName(T.t("تسجيل من المتصفح ") + Naming.stamp(), true);
                Publish.Saved saved = Publish.save(this, f, name);
                toast(saved.ok ? T.t("اتحفظ: ") + name : T.t("مش اتخزّن: ") + saved.error);
            } catch (Exception e) {
                String m = e.getMessage() == null ? T.t("مفيش تسجيل") : e.getMessage();
                if (TeeSession.playerRefused()) {
                    m = T.t("المتصفح نفسه اترفض من السيرفر — الموقع رافض الجهاز أو المنطقة");
                }
                toast(m);
            }
            return;
        }
        try {
            File tmp = new File(getCacheDir(), "tee-" + System.currentTimeMillis() + ".ts");
            TeeSession.arm(tmp, "", current == null ? "" : current.url);
            toast(T.t("شغّل الفيديو دلوقتي — هيسجل من طلبات المشغّل. للإيقاف: قايمة ⋯ ← وقّف التسجيل"));
        } catch (Exception e) {
            toast(T.t("مش قادر أبدأ: ") + e.getMessage());
        }
    }

    void startBlobDownload(String url) {
        if (url == null || !url.startsWith("blob:")) return;
        WebView w = current == null ? null : current.web;
        if (w == null) return;
        if (blobId != null) {
            toast(T.t("فيه ملف بيتحفظ دلوقتي — استنى يخلص"));
            return;
        }
        String id = "req" + System.currentTimeMillis();
        blobId = id;                       // replaced by BlobDownload.begin when the page answers
        toast(T.t("بجهّز الملف…"));
        try {
            w.evaluateJavascript(BlobDownload.script(url, id, BlobDownload.CHUNK), null);
        } catch (Throwable t) {
            blobId = null;
            toast(T.t("مش قادر أقرا الملف من الصفحة"));
        }
    }

    private void confirmFileDownload(final String url, final String ua, final String disp,
                                     final String mime, final long length) {
        String name = disp.length() > 0 ? disp : Naming.fromUrl(url);
        String shown = name.length() > 60 ? name.substring(0, 60) + "…" : name;
        StringBuilder msg = new StringBuilder();
        msg.append(Naming.typeLabel(mime, name));
        if (length > 0) msg.append(" · ").append(Naming.prettySize(length));
        msg.append("\n").append(shown);
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("تنزيل الملف ده؟"))
                .setMessage(msg.toString())
                .setPositiveButton(T.t("تنزيل"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        startDownload(url, M3u8.KIND_FILE, "", "", ua, disp, mime);
                    }
                })
                .setNegativeButton(T.t("إلغاء"), null)
                .show();
    }

    /** Saves a data: URL (small inline files a page generates itself). */
    private void saveDataUrl(final String url, final String mimeHint) {
        int comma = url.indexOf(',');
        if (comma < 0) {
            toast(T.t("الرابط مش صالح"));
            return;
        }
        String meta = url.substring(5, comma);
        boolean b64 = meta.toLowerCase(Locale.US).contains("base64");
        String type = meta;
        int semi = type.indexOf(';');
        if (semi >= 0) type = type.substring(0, semi);
        if (type.length() == 0) type = mimeHint == null ? "text/plain" : mimeHint;
        final String payload = url.substring(comma + 1);
        if (payload.length() > 40 * 1024 * 1024) {
            toast(T.t("الملف ده كبير أوي على التنزيل من الصفحة"));
            return;
        }
        final boolean base64 = b64;
        final String contentType = type;
        toast(T.t("بحفظ الملف…"));
        new Thread(new Runnable() {
            public void run() {
                String error = null;
                File tmp = null;
                try {
                    byte[] data = base64
                            ? android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
                            : java.net.URLDecoder.decode(payload, "UTF-8").getBytes("UTF-8");
                    tmp = new File(getCacheDir(), "data_" + System.currentTimeMillis());
                    OutputStream os = new FileOutputStream(tmp);
                    os.write(data);
                    os.close();
                    String ext = Naming.extForContentType(contentType);
                    if (ext == null || ext.length() == 0) ext = "txt";
                    String name = Naming.ensureExt(T.t("ملف من الصفحة ") + System.currentTimeMillis(), ext);
                    Publish.Saved saved = Publish.save(MainActivity.this, tmp, name);
                    if (!saved.ok) throw new Exception(saved.error);
                    DownloadRecord rec = new DownloadRecord();
                    rec.kind = M3u8.KIND_FILE;
                    rec.state = DownloadRecord.DONE;
                    rec.fileName = name;
                    rec.path = saved.uri;
                    rec.localPath = saved.path;
                    rec.total = saved.size > 0 ? saved.size : data.length;
                    rec.mime = contentType;
                    rec.note = T.t("من الصفحة · ") + Naming.typeLabel(contentType, name);
                    Downloads.get(MainActivity.this).add(rec);
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                } finally {
                    if (tmp != null && tmp.exists()) tmp.delete();
                }
                final String err = error;
                ui.post(new Runnable() {
                    public void run() {
                        toast(err == null ? T.t("اتحفظ في التنزيلات") : T.t("مش قادر أحفظ الملف: ") + err);
                        refreshCounts.run();
                    }
                });
            }
        }).start();
    }

    /** How many media URLs the Java network layer has seen on this page (diagnostics). */
    private int netHits;
    /** Where the current page is scrolled to, reported by the page (pull to refresh needs it). */
    private int pageScrollY;
    private boolean pullArmed;
    private boolean pullFired;

    /** The blob job the page is currently streaming over (one at a time). */
    private String blobId;

    private static final int REQ_PROJ = 9101;
    private static final int REQ_MIC_REC = 9102;
    private int recAudio = Settings.AUDIO_APP;

    /** Screen recording lives in Settings: pick the audio, allow capture, and it starts here. */
    void startScreenRecordingFlow() {
        if (ScreenRecordService.recording) {
            ScreenRecordService.stop(this);
            toast(T.t("التسجيل وقف — الملف اتحفظ"));
            return;
        }
        final int[] modes = {Settings.AUDIO_APP, Settings.AUDIO_MIC, Settings.AUDIO_NONE};
        String[] labels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) labels[i] = Settings.screenAudioLabel(modes[i]);
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("تسجيل الشاشة — الصوت"))
                .setItems(labels, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        recAudio = modes[which];
                        Settings.setScreenAudio(MainActivity.this, recAudio);
                        if (recAudio == Settings.AUDIO_MIC && checkSelfPermission(
                                Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC_REC);
                            return;
                        }
                        askProjection();
                    }
                })
                .setNegativeButton(T.t("إلغاء"), null)
                .show();
    }

    private void askProjection() {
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
    }

    private void launchProjection() {
        try {
            android.media.projection.MediaProjectionManager mgr =
                    (android.media.projection.MediaProjectionManager)
                            getSystemService(MEDIA_PROJECTION_SERVICE);
            if (mgr == null) {
                toast(T.t("الجهاز ده مش بيدعم تسجيل الشاشة"));
                return;
            }
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    startActivityForResult(mgr.createScreenCaptureIntent(
                            android.media.projection.MediaProjectionConfig
                                    .createConfigForDefaultDisplay()), REQ_PROJ);
                    return;
                } catch (Throwable ignored) { }
            }
            startActivityForResult(mgr.createScreenCaptureIntent(), REQ_PROJ);
        } catch (Exception e) {
            toast(T.t("مش قادر أطلب موافقة تسجيل الشاشة"));
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PROJ) return;
        if (res == RESULT_OK && data != null) {
            Intent hop = new Intent(this, StartRecorderActivity.class);
            hop.putExtra("consent", data);
            hop.putExtra("audio", recAudio);
            startActivity(hop);
            toast(T.t("بدأ تسجيل الشاشة"));
        } else {
            toast(T.t("لازم توافق على تسجيل الشاشة عشان يبدأ"));
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] granted) {
        super.onRequestPermissionsResult(req, perms, granted);
        if (req == REQ_MIC_REC) askProjection();
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        try {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        } catch (Exception ignored) { }
    }

    /** A tiny dot that proves the page script is alive on this page. */
    void showScriptDot() {
        try {
            if (scriptDot == null) {
                scriptDot = new TextView(this);
                scriptDot.setText("•");
                scriptDot.setTextSize(11);
                scriptDot.setTextColor(0x8838BDF8);
            }
            if (scriptDot.getParent() == null && webHost != null) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        Ui.dp(this, 14), Ui.dp(this, 14));
                lp.gravity = Gravity.BOTTOM | Gravity.END;
                lp.rightMargin = Ui.dp(this, 6);
                lp.bottomMargin = Ui.dp(this, 6);
                webHost.addView(scriptDot, lp);
            }
        } catch (Throwable ignored) { }
    }

    private TextView scriptDot;

    /**
     * A page opened a window: a file link keeps going to the download path, everything else
     * becomes a tab. A request the user tapped takes over the screen; one that just appeared
     * opens behind the page, so nothing is lost and nothing jumps.
     */
    void handleNewWindow(String url, boolean userGesture) {
        if (url == null || url.length() == 0) return;
        String low = url.toLowerCase(Locale.US);
        if (low.startsWith("about:") || low.startsWith("javascript:")) return;
        if (NewWindow.isFileLink(url)) {
            PageScripts.mark("newwindow-file:" + Naming.hostOf(url));
            onDownloadRequest(url, "", null, null, -1);
            return;
        }
        if (!low.startsWith("http://") && !low.startsWith("https://")) return;
        String host = Naming.hostOf(url);
        String from = current == null ? "" : Naming.hostOf(current.url);
        long now = System.currentTimeMillis();
        boolean realPress = lastPageTapAt != 0 && now - lastPageTapAt < 2500;
        boolean sameSite = NavGuard.sameSite(host, from);
        String tapHost = Naming.hostOf(lastPageTapHref);
        boolean matchesTap = tapHost.length() > 0 && NavGuard.sameSite(tapHost, host);
        int what = NewWindow.decide(url, realPress, sameSite, matchesTap, false);
        if (what == NewWindow.DROP) {
            // No press behind it: that is a popup, whatever host it points at.
            PageScripts.mark("newwindow-blocked:" + host);
            return;
        }
        boolean front = what == NewWindow.FOREGROUND;
        PageScripts.mark("newwindow:" + (front ? "front" : "back") + ":" + host);
        newTab(url, front);
        if (!front) toast(T.t("اتفتح في تاب جديد"));
    }

    /**
     * Leaves private mode without closing the tab: the page stays open, the violet theme goes, and
     * from now on this tab keeps its data like any normal tab.
     */
    void leavePrivateMode() {
        final Tab t = current;
        if (t == null || !t.incognito) return;
        t.incognito = false;
        syncHome();
        updateTabStrip();
        if (tabsPage != null) tabsPage.refresh();
        toast(T.t("خرجت من الوضع الخاص"));
    }

    /** The fire button: wipe the current tab, or everything, and close the tabs. */
    /** Flush: two choices only, the way the user asked for it. */
    void showFireMenu() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 14);
        box.setPadding(pad, pad, pad, pad);
        box.setBackground(Ui.round(Ui.CARD, 18, this));

        TextView title = Ui.label(this, "Flush", 16, Ui.TEXT, true);
        title.setPadding(Ui.dp(this, 6), 0, 0, Ui.dp(this, 10));
        box.addView(title);

        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(
                this, R.style.SurfDialog).setView(box).create();

        // No page open: the per-tab row would do nothing, so it is not offered.
        if (current != null) {
            addMenuRow(box, dlg, T.t("امسح التاب ده"), Ui.ERR, new Runnable() {
                public void run() {
                    fireCurrentTab();
                }
            });
        }
        addMenuRow(box, dlg, T.t("امسح كل التابات"), Ui.ERR, new Runnable() {
            public void run() {
                confirmFireAll();       // wiping everything asks first
            }
        });
        presentMenu(dlg);
    }

    private void fireCurrentTab() {
        final Tab t = current;
        if (t == null) return;
        // A protected site keeps its data: the tab closes, the cookies and storage stay.
        if (Guard.isProtected(this, t.url)) {
            new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                    .setTitle(T.t("الموقع ده محمي"))
                    .setMessage(Guard.covering(this, t.url) + "\n"
                            + T.t("الموقع ده في قائمة المواقع المحمية، فبياناته مش هتتمسح. التاب هيتقفل بس."))
                            .setPositiveButton(T.t("اقفل التاب"), new android.content.DialogInterface.OnClickListener() {
                                public void onClick(android.content.DialogInterface d, int w) {
                                    closeTab(t);
                                    toast(T.t("اتقفل التاب — بيانات الموقع فضلت زي ما هي"));
                                }
                            })
                    .setNegativeButton(T.t("إلغاء"), null)
                    .show();
            return;
        }
        final String url = t.url;
        String done = Fire.tab(this, t.web, url, new Runnable() {
            public void run() {
                closeTab(t);
            }
        });
        toast(T.t("اتقفل التاب واتمسحت بياناته"));
        PageScripts.mark(done);
    }

    private void confirmFireAll() {
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("مسح كل حاجة؟"))
                .setMessage(T.t("هقفل كل التابات وأمسح الكوكيز والتخزين والكاش والسجل. ")
                        + T.t("يعني هتخرج من كل المواقع."))
                .setPositiveButton(T.t("امسح"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        fireAll();
                    }
                })
                .setNegativeButton(T.t("إلغاء"), null)
                .show();
    }

    private void fireAll() {
        final java.util.Set<String> protect = Guard.all(this);
        java.util.List<String> urls = new java.util.ArrayList<String>();
        for (Tab t : tabs) urls.add(t.url);
        final java.util.List<String> hosts = Wipe.knownHosts(this, urls);

        // The download history goes with the tabs; the files themselves stay on the phone.
        try {
            Downloads.get(this).clear();
        } catch (Throwable ignored) { }

        // Cookies: every one goes, then the protected sites get theirs back.
        Wipe.cookies(this, protect, hosts);
        // Cache and form data are browser-wide, not site data: they always go.
        for (Tab t : tabs) {
            try {
                t.web.clearCache(true);
                t.web.clearHistory();
                t.web.clearFormData();
            } catch (Throwable ignored) { }
        }
        try {
            WebViewDatabase.getInstance(this).clearFormData();
            WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword();
        } catch (Throwable ignored) { }

        java.util.List<Tab> old = new java.util.ArrayList<Tab>(tabs);
        for (Tab t : old) {
            try {
                webHost.removeView(t.web);
                t.web.loadUrl("about:blank");
                t.web.destroy();
            } catch (Throwable ignored) { }
        }
        tabs.clear();
        current = null;                       // Flush ends the private session too
        sniffer.clear();
        PageScripts.clear();
        newTab(HOME_URL, true, false, false);
        hideOverlay();      // Flush from the tabs screen lands on home, not an empty grid
        syncHome();
        try {
            History.clear(this);
        } catch (Throwable ignored) { }

        // Site storage: everything at once, unless something is protected — then origin by origin,
        // leaving the protected origins untouched.
        final boolean kept = !protect.isEmpty();
        Wipe.storage(this, protect, hosts, new Runnable() {
            public void run() {
                if (kept) toast(T.t("بيانات المواقع المحمية فضلت زي ما هي"));
            }
        });
        toast(T.t("اتمسح كل حاجة وقفلت كل التابات"));
    }


    /** The top-right menu, in DuckDuckGo's order. */
    void showOverflow() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 14);
        box.setPadding(pad, pad, pad, pad);
        box.setBackground(Ui.round(Ui.CARD, 18, this));

        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(
                this, R.style.SurfDialog).setView(box).create();

        addMenuRow(box, dlg, T.t("تاب جديد"), Ui.TEXT, new Runnable() {
            public void run() {
                dismissMenu();
                newTab(HOME_URL, true);
            }
        });
        addMenuRow(box, dlg, T.t("وضع التخفّي"), Ui.TEXT, new Runnable() {
            public void run() {
                newTab(HOME_URL, true, true);
                toast(T.t("تاب خاص — بيتقفل ويتمسح لوحده"));
            }
        });
        if (current != null && current.incognito) {
            addMenuRow(box, dlg, T.t("خروج من الوضع الخاص"), Ui.PRIVATE, new Runnable() {
                public void run() {
                    leavePrivateMode();
                }
            });
        }
        final String siteHost = current == null ? "" : Guard.normalize(current.url);
        if (siteHost.length() > 0) {
            final boolean guarded = Guard.isProtected(this, siteHost);
            addMenuRow(box, dlg, guarded
                    ? T.t("شيل الحماية") + " · " + Guard.covering(this, siteHost)
                    : T.t("حماية المسح"), guarded ? Ui.TEXT : Ui.OK, new Runnable() {
                public void run() {
                    if (guarded) {
                        Guard.unprotect(MainActivity.this, Guard.covering(MainActivity.this, siteHost));
                        toast(T.t("الموقع اتشال من القائمة المحمية"));
                    } else {
                        Guard.protect(MainActivity.this, siteHost);
                        toast(T.t("الموقع بقى محمي — الحرق مش هيلمس بياناته"));
                    }
                }
            });
        }
        addMenuRow(box, dlg, T.t("🔥  الحرق (مسح البيانات)"), Ui.ACCENT, new Runnable() {
            public void run() {
                showFireMenu();
            }
        });
        addMenuRow(box, dlg, Settings.blockerOn(this)
                ? T.t("مانع الإعلانات: مفعّل ✓ — دوس لإيقافه")
                : T.t("مانع الإعلانات: متوقف — دوس لتشغيله"), Ui.TEXT, new Runnable() {
            public void run() {
                boolean on = !Settings.blockerOn(MainActivity.this);
                Settings.setBlockerOn(MainActivity.this, on);
                toast(on ? T.t("مانع الإعلانات اتفعّل") : T.t("مانع الإعلانات اتوقف"));
                if (current != null) current.web.reload();
            }
        });
        if (TeeSession.armed()) {
            addMenuRow(box, dlg, T.t("⏹  وقّف التسجيل واحفظ"), Ui.ERR, new Runnable() {
                public void run() {
                    toggleTeeRecording();
                }
            });
        }
        addMenuRow(box, dlg, Settings.pageButton(this)
                ? T.t("زرار التحميل على الفيديو: مفعّل ✓ — دوس لإيقافه")
                : T.t("زرار التحميل على الفيديو: متوقف — دوس لتشغيله"), Ui.TEXT, new Runnable() {
            public void run() {
                boolean on = !Settings.pageButton(MainActivity.this);
                Settings.setPageButton(MainActivity.this, on);
                for (Tab t : tabs) {
                    try {
                        if (on) PageButton.inject(t.web);
                        else PageButton.remove(t.web);
                    } catch (Throwable ignored) { }
                }
                toast(on ? T.t("زرار التحميل اتفعّل") : T.t("زرار التحميل اتوقف"));
            }
        });
        addMenuRow(box, dlg, T.t("الفيديوهات في الصفحة"), Ui.TEXT, new Runnable() {
            public void run() {
                openMediaSheet();
            }
        });
        addMenuRow(box, dlg, T.t("تحديث", "Refresh"), Ui.TEXT, new Runnable() {
            public void run() {
                if (current != null) current.web.reload();
            }
        });
        addMenuRow(box, dlg, T.t("التنزيلات"), Ui.TEXT, new Runnable() {
            public void run() {
                openDownloads();
            }
        });
        addMenuRow(box, dlg, T.t("السجل"), Ui.TEXT, new Runnable() {
            public void run() {
                showHistory();
            }
        });
        addMenuRow(box, dlg, T.t("الإعدادات"), Ui.TEXT, new Runnable() {
            public void run() {
                openSettings();
            }
        });
        addMenuRow(box, dlg, T.t("عن التطبيق"), Ui.TEXT, new Runnable() {
            public void run() {
                showAbout();
            }
        });
        presentMenu(dlg);
    }

    /** Tabs as cards: tap one to switch, tap its × to close it. */
    void showTabSwitcher() {
        dismissMenu();
        try {
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            View f = getCurrentFocus();
            if (imm != null && f != null) imm.hideSoftInputFromWindow(f.getWindowToken(), 0);
        } catch (Throwable ignored) { }
        captureThumb(current);
        tabsPage = new TabsPage(this);
        showOverlay(tabsPage.view());
    }

    // ---------------------------------------------------------------- full-screen pages

    private View overlay;
    private TabsPage tabsPage;
    private boolean inClose;

    /** Puts a full-screen page over the browser. One at a time. */
    void showOverlay(View v) {
        hideOverlay();
        dismissMenu();
        hideSuggest();
        ViewGroup content = (ViewGroup) findViewById(android.R.id.content);
        v.setClickable(true);                 // swallow touches so the page below stays still
        content.addView(v, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay = v;
    }

    void hideOverlay() {
        View v = overlay;
        overlay = null;
        tabsPage = null;
        if (v != null && v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    List<Tab> tabsSnapshot() {
        return new ArrayList<Tab>(tabs);
    }

    Tab currentTab() {
        return current;
    }

    // ---------------------------------------------------------------- tab previews

    private static final int THUMB_W = 360;
    private static final int THUMB_H = 414;

    /** Draws the visible part of the tab's page into a small bitmap. UI thread only. */
    void captureThumb(Tab t) {
        if (t == null || t.incognito || t.web == null) return;   // private tabs keep no preview
        try {
            View src = HOME_URL.equals(t.url) ? homeView : t.web;
            if (src == null || src.getVisibility() != View.VISIBLE) return;
            int w = src.getWidth(), h = src.getHeight();
            if (w <= 0 || h <= 0) return;
            float scale = (float) THUMB_W / w;
            int bh = Math.max(1, Math.min(THUMB_H, Math.round(h * scale)));
            Bitmap b = Bitmap.createBitmap(THUMB_W, bh, Bitmap.Config.RGB_565);
            android.graphics.Canvas c = new android.graphics.Canvas(b);
            c.drawColor(Ui.BG);
            c.scale(scale, scale);
            src.draw(c);
            Bitmap old = t.thumb;
            t.thumb = b;
            if (old != null && old != b) {
                try { old.recycle(); } catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) {
            // Out of memory or a page that cannot be drawn: the card shows its placeholder.
        }
    }

    private static void freeThumb(Tab t) {
        if (t == null || t.thumb == null) return;
        try { t.thumb.recycle(); } catch (Throwable ignored) { }
        t.thumb = null;
    }

    void showHistory() {
        final java.util.List<History.Entry> all = History.list(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 14);
        box.setPadding(pad, pad, pad, pad);
        box.setBackground(Ui.round(Ui.CARD, 18, this));

        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(
                this, R.style.SurfDialog).setView(box).create();
        TextView head = Ui.label(this, T.t("سجل التصفح"), 16, Ui.TEXT, true);
        head.setPadding(Ui.dp(this, 6), 0, 0, Ui.dp(this, 10));
        box.addView(head);
        if (all.isEmpty()) {
            box.addView(Ui.label(this, T.t("مفيش سجل محفوظ"), 14, Ui.MUTED, false));
        } else {
            android.widget.ScrollView sc = new android.widget.ScrollView(this);
            LinearLayout list = new LinearLayout(this);
            list.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < Math.min(40, all.size()); i++) {
                final History.Entry e = all.get(i);
                String label = e.title != null && e.title.length() > 0
                        ? e.title : Naming.hostOf(e.url);
                addMenuRow(list, dlg, shorten(label) + "\n" + shorten(e.url), Ui.TEXT, new Runnable() {
                    public void run() {
                        newTab(e.url, true);
                    }
                });
            }
            sc.addView(list);
            box.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    Ui.dp(this, 320)));
        }
        addMenuRow(box, dlg, T.t("مسح البيانات"), Ui.WARN, new Runnable() {
            public void run() {
                clearBrowsingData();
                showHistory();
            }
        });
        presentMenu(dlg);
    }

    /**
     * The history sheet's clear row. The name says data, so the data goes: the saved list, cookies,
     * cache and every site's stored data, in the tabs that are open right now as well.
     */
    void clearBrowsingData() {
        try { History.clear(this); } catch (Throwable ignored) { }
        try {
            android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Throwable ignored) { }
        try { android.webkit.WebStorage.getInstance().deleteAllData(); } catch (Throwable ignored) { }
        for (Tab t : tabs) {
            try {
                t.web.evaluateJavascript(FirePlan.wipeScript(), null);
                t.web.clearCache(true);
                t.web.clearHistory();
                t.web.clearFormData();
            } catch (Throwable ignored) { }
        }
        try { android.webkit.WebViewDatabase.getInstance(this).clearFormData(); } catch (Throwable ignored) { }
        try {
            android.webkit.WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword();
        } catch (Throwable ignored) { }
        toast(T.t("اتمسح السجل والكوكيز والكاش وبيانات المواقع"));
    }

    void showAbout() {
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) { }
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle("Surf")
                .setMessage(T.t("متصفح خفيف بيكشف وينزّل الفيديوهات من أي موقع.\n\n")
                        + T.t("الإصدار ") + version + "\n"
                        + T.t("مفيش حجب تلقائي — إنت اللي بتختار.\n")
                        + T.t("مفيش صلاحيات ملفات ولا SMS، والتنزيلات في مجلد Surf."))
                .setPositiveButton(T.t("تمام"), null)
                .show();
    }

    /** Copies an image: fetched to our cache, then handed over as a content URI. */
    void copyImage(final String url) {
        if (url == null || url.length() == 0) return;
        toast(T.t("بجهّز الصورة…"));
        new Thread(new Runnable() {
            public void run() {
                try {
                    String name = Naming.fromUrl(url);
                    if (!name.contains(".")) name = name + ".png";
                    File dir = new File(getCacheDir(), "clip");
                    if (!dir.exists()) dir.mkdirs();
                    final File out = new File(dir, name);
                    Http.Resp r = Http.get(url, requestHeaders());
                    byte[] data = r == null ? null : r.bytes;
                    if (data == null || data.length == 0) throw new Exception(T.t("فاضي"));
                    java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
                    fos.write(data);
                    fos.close();
                    ui.post(new Runnable() {
                        public void run() {
                            try {
                                android.content.ClipboardManager cm =
                                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                                android.content.ClipData clip = android.content.ClipData.newUri(
                                        getContentResolver(), T.t("صورة"),
                                        FileShareProvider.uriFor(out));
                                cm.setPrimaryClip(clip);
                                toast(T.t("الصورة اتنسخت"));
                            } catch (Throwable t) {
                                toast(T.t("مش قادر أنسخ الصورة — نزّلها بدل كده"));
                            }
                        }
                    });
                } catch (Throwable t) {
                    ui.post(new Runnable() {
                        public void run() {
                            toast(T.t("مش قادر أجيب الصورة — نزّلها بدل كده"));
                        }
                    });
                }
            }
        }, "copy-image").start();
    }

    private void openMediaSheet() {
        openDownloads();
    }

    void openDownloads() {
        try {
            startActivity(new Intent(this, DownloadsActivity.class));
        } catch (Exception e) {
            toast(T.t("مش قادر أفتح شاشة التنزيلات"));
        }
    }

    // ---------------------------------------------------------------- share

    private String lastSharedText = "";

    private String sharedUrl(Intent intent) {
        if (intent == null) return null;
        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            String html = intent.getStringExtra(Intent.EXTRA_HTML_TEXT);
            String subject = intent.getStringExtra(Intent.EXTRA_SUBJECT);
            boolean hasStream = intent.getParcelableExtra(Intent.EXTRA_STREAM) != null;
            lastSharedText = text != null ? text : (html != null ? html : (subject != null ? subject : ""));
            android.util.Log.i("VidGrab", "share intent: type=" + intent.getType()
                    + " | text=" + safe(text) + " | html=" + safe(html)
                    + " | subject=" + safe(subject) + " | hasStream=" + hasStream);
            String url = UrlExtract.firstUrl(text);
            if (url == null && html != null) url = UrlExtract.firstUrl(html);
            if (url == null && subject != null) url = UrlExtract.firstUrl(subject);
            return url;
        }
        if (Intent.ACTION_VIEW.equals(action)) {
            Uri data = intent.getData();
            if (data == null) return null;
            String s = data.toString();
            if (s.startsWith("http://") || s.startsWith("https://")) return s;
        }
        return null;
    }

    static String safe(String s) {
        if (s == null) return "null";
        String t = s.replace("\n", " ");
        return t.length() > 220 ? t.substring(0, 220) + "…" : t;
    }

    private void openShared(String url) {
        if (url == null || url.length() == 0) {
            String raw = UrlExtract.clean(lastSharedText);
            if (raw.length() > 0) {
                toast("مفيش لينك واضح في اللي اتبعت:\n" + (raw.length() > 120 ? raw.substring(0, 120) + "…" : raw));
            }
            if (tabs.isEmpty()) newTab(HOME_URL, true);
            return;
        }
        if (UrlExtract.isShortener(url)) {
            resolveThenOpen(url);
            return;
        }
        int kind = M3u8.kindOf(url);
        if (kind == M3u8.KIND_FILE || kind == M3u8.KIND_HLS) {
            startDownload(url, kind, "");
            if (tabs.isEmpty()) newTab(HOME_URL, true);
            return;
        }
        sniffer.clear();
        updateCounts();
        intensiveUntil = System.currentTimeMillis() + 25000;
        newTab(url, true);
        if (current != null) current.intensiveUntil = intensiveUntil;
        polling = true;
        ui.removeCallbacks(pollJs);
        ui.postDelayed(pollJs, 700);
        toast(T.t("بندوّر على الفيديو في الصفحة…"));
    }

    /** Short links (vm.tiktok.com …) are followed to their final URL first. */
    private void resolveThenOpen(final String shortUrl) {
        // TikTok short links are session/UA sensitive: a native HEAD resolve gets a blocked or
        // partial redirect chain. Let the WebView follow it with our per-site UA and cookies.
        if (SiteRules.isTikTok(shortUrl)) {
            openResolved(shortUrl);
            return;
        }
        toast(T.t("بجيب اللينك النهائي…"));
        new Thread(new Runnable() {
            public void run() {
                String resolved = shortUrl;
                try {
                    Http.Head h = Http.head(shortUrl, requestHeaders());
                    if (h.finalUrl != null && h.finalUrl.startsWith("http")) resolved = h.finalUrl;
                } catch (Exception ignored) { }
                final String finalUrl = resolved;
                ui.post(new Runnable() {
                    public void run() {
                        openResolved(finalUrl);
                    }
                });
            }
        }).start();
    }

    private void openResolved(String url) {
        int kind = M3u8.kindOf(url);
        if (kind == M3u8.KIND_FILE || kind == M3u8.KIND_HLS) {
            startDownload(url, kind, "");
            if (tabs.isEmpty()) newTab(HOME_URL, true);
            return;
        }
        sniffer.clear();
        updateCounts();
        intensiveUntil = System.currentTimeMillis() + 25000;
        newTab(url, true);
        if (current != null) current.intensiveUntil = intensiveUntil;
        polling = true;
        ui.removeCallbacks(pollJs);
        ui.postDelayed(pollJs, 700);
        toast(T.t("بندوّر على الفيديو في الصفحة…"));
    }

    // ---------------------------------------------------------------- page work

    boolean blockerActive(String pageUrl) {
        String host = Naming.hostOf(pageUrl);
        return Settings.blockerOn(this) && !Settings.siteOff(this, host);
    }

    private void injectCosmetic(Tab tab) {
        try {
            String css = AdBlocker.COSMETIC_CSS.replace("\"", "\\\"");
            String js = "(function(){try{if(window.__vgAds)return;window.__vgAds=1;"
                    + "var st=document.createElement('style');st.type='text/css';"
                    + "st.textContent=\"" + css + "\";"
                    + "(document.head||document.documentElement).appendChild(st);}catch(e){}})();";
            tab.web.evaluateJavascript(js, null);
        } catch (Exception ignored) { }
    }

    void setCompatFlag(WebView w, String url) {
        try {
            boolean on = Settings.compatMode(this, Naming.hostOf(url));
            w.evaluateJavascript("window.__vgCompat=" + on + ";", null);
        } catch (Throwable ignored) { }
    }

    /** Per-site UA: TikTok's mobile page pushes the app, the desktop page plays in the WebView. */
    /** Two hosts on the same registrable domain are "the same site" for the redirect guard. */
    static boolean sameSite(String a, String b) {
        return baseDomain(a).equals(baseDomain(b)) && baseDomain(a).length() > 0;
    }

    static String baseDomain(String host) {
        if (host == null) return "";
        String[] parts = host.toLowerCase(java.util.Locale.US).split("\\.");
        if (parts.length <= 2) return host.toLowerCase(java.util.Locale.US);
        String tld = parts[parts.length - 1];
        String sld = parts[parts.length - 2];
        if (sld.length() <= 3 && tld.length() <= 3) {
            // things like co.uk / com.eg
            return parts[parts.length - 3] + "." + sld + "." + tld;
        }
        return sld + "." + tld;
    }

    void applySiteUa(WebView w, String url) {
        if (w == null) return;
        try {
            String ua;
            if (Settings.desktopMode(this) || SiteRules.prefersDesktopUa(url)) {
                ua = UserAgent.desktop(null, UserAgent.CHROME_VERSION);
            } else {
                ua = UserAgent.mobile(Build.VERSION.RELEASE, Build.MODEL, UserAgent.CHROME_VERSION);
            }
            if (!ua.equals(w.getSettings().getUserAgentString())) {
                w.getSettings().setUserAgentString(ua);
            }
        } catch (Exception ignored) { }
    }

    private static volatile MainActivity live;

    /** Forces a full scan of the page the user is looking at. False when the browser is not open. */
    /** Arms or disarms the player-tap capture, then remuxes what we got into a playable MP4. */
    void toggleCapture() {
        final Tab t = current;
        if (t == null || t.web == null) return;
        if (!CaptureStore.armed()) {
            CaptureScript.inject(t.web);
            CaptureStore.arm(this);
            CaptureScript.arm(t.web);
            toast(T.t("بسجّل البث من المشغل — شغّل الفيديو وسيبه شوية"));
            return;
        }
        CaptureScript.disarm(t.web);
        final java.io.File raw = CaptureStore.finish();
        toast(T.t("بوقف وبجهّز الملف…"));
        new Thread(new Runnable() {
            public void run() {
                final String err = saveCapture(raw);
                ui.post(new Runnable() {
                    public void run() {
                        if (err == null) toast(T.t("اتحفظ في التنزيلات"));
                        else toast(T.t("التقاط البث فشل: ") + err);
                    }
                });
            }
        }, "capture-save").start();
    }

    /** Remux the captured fragments and publish them as a normal download row. */
    private String saveCapture(java.io.File raw) {
        if (raw == null || !raw.exists() || raw.length() == 0) return T.t("مفيش بيانات اتلقطت");
        File out = new File(getCacheDir(), "capture_" + System.currentTimeMillis() + ".mp4");
        Remuxer.Result r = Remuxer.remux(raw, out, null);
        if (!r.ok) return r.message == null ? T.t("الملف مش صالح") : r.message;
        String bad = OutputCheck.problem(out);
        if (bad != null) return bad;
        DownloadRecord rec = new DownloadRecord();
        rec.kind = M3u8.KIND_FILE;
        rec.state = DownloadRecord.DONE;
        rec.fileName = Naming.fromUrl(raw.getName());
        rec.localPath = out.getAbsolutePath();
        rec.path = FileShareProvider.uriFor(out).toString();
        rec.total = out.length();
        rec.note = T.t("التقاط من المشغل · ") + Naming.prettySize(out.length())
                + " · " + OutputCheck.report(out);
        Downloads.get(this).add(rec);
        raw.delete();
        return null;
    }

    static boolean rescanCurrent() {
        MainActivity m = live;
        if (m == null || m.current == null || m.current.web == null) return false;
        try {
            m.scanPage(m.current);
            NetHookScript.inject(m.current.web);
            LongPressScript.inject(m.current.web);
            m.toast(T.t("بمسح الصفحة الحالية…"));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void scanPage(Tab tab) {
        if (tab == null || tab.web == null) return;
        String js = "(function(){try{"
                + "var out=[];"
                + "function grab(root){if(!root||!root.querySelectorAll)return;"
                + "var els=root.querySelectorAll('video,audio,source');"
                + "for(var i=0;i<els.length;i++){var e=els[i];"
                + "var u=e.currentSrc||e.src||e.getAttribute('src');if(u)out.push(u);}}"
                + "grab(document);"
                + "try{var all=document.querySelectorAll('[src],[data-src],[data-file],[data-video],[data-url]');"
                + "for(var i2=0;i2<all.length;i2++){var a=all[i2];"
                + "var attrs=['src','data-src','data-file','data-video','data-url'];"
                + "for(var k2=0;k2<attrs.length;k2++){var av=a.getAttribute&&a.getAttribute(attrs[k2]);"
                + "if(av&&/\\.(mp4|m3u8|webm|mkv|mov|m4v)(\\?|$)/i.test(av))out.push(av);}}}catch(x){}"
                + "try{var fr=document.querySelectorAll('iframe');"
                + "for(var f=0;f<fr.length;f++){var d=null;"
                + "try{d=fr[f].contentDocument;}catch(x){d=null;}"
                + "if(d)grab(d);}}catch(x){}"
                + "try{var es=performance.getEntriesByType('resource');"
                + "for(var j=0;j<es.length;j++){var n=es[j].name||'';"
                + "if(/\\.(m3u8|mp4|webm|mkv|mov|m4v|mpd|ts)(\\?|$)/i.test(n))out.push(n);}}catch(e){}"
                + "try{var ms=document.querySelectorAll('meta[property=\"og:video\"],"
                + "meta[property=\"og:video:url\"],meta[property=\"og:video:secure_url\"],"
                + "meta[name=\"twitter:player:stream\"]');"
                + "for(var m=0;m<ms.length;m++){if(ms[m].content)out.push(ms[m].content);}}catch(x){}"
                + "try{var ld=document.querySelectorAll('script[type=\"application/ld+json\"]');"
                + "for(var l=0;l<ld.length;l++){var tx=ld[l].textContent||'';var key='\"contentUrl\"';"
                + "var pos=tx.indexOf(key);var guard=0;"
                + "while(pos>=0&&guard<10){guard++;"
                + "var q1=tx.indexOf('\"',pos+key.length);"
                + "var q2=q1>=0?tx.indexOf('\"',q1+1):-1;"
                + "if(q1>=0&&q2>q1){var cu=tx.substring(q1+1,q2);"
                + "var bs=String.fromCharCode(92);"
                + "out.push(cu.split(bs+'/').join('/'));}"
                + "pos=tx.indexOf(key,q2>0?q2:pos+key.length);}}}catch(x){}"
                + "var seen={};var fin=[];"
                + "for(var k=0;k<out.length;k++){if(out[k]&&!seen[out[k]]){seen[out[k]]=1;fin.push(out[k]);}}"
                + "if(fin.length&&window.Android&&Android.media)Android.media(JSON.stringify(fin));"
                + "}catch(e){}})();";
        try {
            tab.web.evaluateJavascript(js, null);
        } catch (Exception ignored) { }
    }

    private void updateCounts() {
        if (mediaBtn != null) mediaBtn.setText(T.t("الفيديوهات · ") + sniffer.size());
        int active = 0;
        for (DownloadRecord r : Downloads.get(this).all()) if (r.isActive()) active++;
        if (dlBtn != null) {
            dlBtn.setText(active > 0 ? T.t("التنزيلات · ") + active : T.t("التنزيلات"));
        }
        if (dlBadge != null) {
            if (active > 0) {
                dlBadge.setText(String.valueOf(active));
                dlBadge.setVisibility(View.VISIBLE);
            } else {
                dlBadge.setVisibility(View.GONE);
            }
        }
    }

    private void toast(String s) {
        Ui.toast(this, s);
    }

    // ---------------------------------------------------------------- settings

    // ---------------------------------------------------------------- settings page

    /** A collapsible card: tap the header to open or close its body. Returns the body. */
    private LinearLayout settingsGroup(LinearLayout col, String title, boolean open) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.roundStroke(Ui.CARD, Ui.LINE, 16, this));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = Ui.dp(this, 10);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 16), Ui.dp(this, 15), Ui.dp(this, 16), Ui.dp(this, 15));
        TextView name = Ui.label(this, title, 16, Ui.TEXT, true);
        head.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView chevron = Ui.label(this, open ? "\u25B4" : "\u25BE", 16, Ui.MUTED, false);
        head.addView(chevron);

        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 14));
        body.setVisibility(open ? View.VISIBLE : View.GONE);

        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean show = body.getVisibility() != View.VISIBLE;
                body.setVisibility(show ? View.VISIBLE : View.GONE);
                chevron.setText(show ? "\u25B4" : "\u25BE");
            }
        });
        card.addView(head);
        card.addView(body);
        col.addView(card, clp);
        return body;
    }

    private android.widget.Switch settingsSwitch(LinearLayout body, String text, boolean checked,
                                                 android.widget.CompoundButton.OnCheckedChangeListener l) {
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setText(text);
        sw.setTextColor(Ui.TEXT);
        sw.setTextSize(14);
        sw.setChecked(checked);
        sw.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        sw.setOnCheckedChangeListener(l);
        body.addView(sw);
        return sw;
    }

    private void settingsNote(LinearLayout body, String text) {
        TextView n = Ui.label(this, text, 11, Ui.MUTED, false);
        n.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        body.addView(n);
    }

    private TextView settingsRow(LinearLayout body, String text, int color, View.OnClickListener l) {
        TextView r = Ui.label(this, text, 14, color, false);
        r.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        r.setOnClickListener(l);
        body.addView(r);
        return r;
    }

    private void settingsTitle(LinearLayout body, String text, int topDp) {
        TextView t = Ui.label(this, text, 14, Ui.TEXT, true);
        t.setPadding(0, Ui.dp(this, topDp), 0, Ui.dp(this, 6));
        body.addView(t);
    }

    /** A row of pills where one value is active; saving happens the moment one is tapped. */
    private void settingsPills(final LinearLayout body, final String[] labels, final int[] values,
                               final int[] selected, final Runnable onPick) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        body.addView(row);
        final Runnable[] paint = new Runnable[1];
        paint[0] = new Runnable() {
            public void run() {
                row.removeAllViews();
                for (int i = 0; i < labels.length; i++) {
                    final int value = values[i];
                    boolean active = value == selected[0];
                    TextView pill = Ui.label(MainActivity.this, labels[i], 13,
                            active ? Ui.BG : Ui.TEXT, active);
                    pill.setGravity(Gravity.CENTER);
                    pill.setBackground(active ? Ui.round(Ui.ACCENT, 12, MainActivity.this)
                            : Ui.roundStroke(0x00000000, Ui.LINE, 12, MainActivity.this));
                    pill.setPadding(Ui.dp(MainActivity.this, 8), Ui.dp(MainActivity.this, 10),
                            Ui.dp(MainActivity.this, 8), Ui.dp(MainActivity.this, 10));
                    pill.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            selected[0] = value;
                            onPick.run();
                            paint[0].run();
                        }
                    });
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    plp.rightMargin = Ui.dp(MainActivity.this, 6);
                    row.addView(pill, plp);
                }
            }
        };
        paint[0].run();
    }

    /** Settings as a full page with collapsible groups. Every change is saved as it is made. */
    void openSettings() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.BAR);
        int bp = Ui.dp(this, 6);
        bar.setPadding(bp, bp, bp, bp);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setContentDescription(T.t("رجوع"));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                hideOverlay();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        TextView ttl = Ui.label(this, T.t("الإعدادات"), 17, Ui.TEXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(this, 4);
        bar.addView(ttl, tlp);
        page.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        page.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int cp = Ui.dp(this, 12);
        col.setPadding(cp, cp, cp, cp);
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final String host = current == null ? "" : Naming.hostOf(current.url);

        // ================= الواجهة =================
        LinearLayout ui1 = settingsGroup(col, T.t("الواجهة"), true);
        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        langRow.setGravity(Gravity.CENTER_VERTICAL);
        langRow.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        langRow.addView(Ui.label(this, T.t("لغة الواجهة"), 15, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String[] codes = {"ar", "en"};
        String[] names = {"العربية", "English"};
        for (int i = 0; i < codes.length; i++) {
            final String code = codes[i];
            boolean on = code.equals(Settings.language(this));
            TextView chip = Ui.label(this, names[i], 14, on ? Ui.ACCENT : Ui.MUTED, on);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 7), Ui.dp(this, 14), Ui.dp(this, 7));
            chip.setBackground(on ? Ui.round(Ui.CARD2, 16, this)
                    : Ui.roundStroke(0x00000000, Ui.LINE, 16, this));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.leftMargin = Ui.dp(this, 8);
            langRow.addView(chip, clp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (code.equals(Settings.language(MainActivity.this))) return;
                    T.setLang(MainActivity.this, code);
                    recreate();
                }
            });
        }
        ui1.addView(langRow);
        settingsNote(ui1, T.t("الواجهة كلها بتتقلب فورًا، ما عدا زرار Flush"));

        settingsSwitch(ui1, T.t("وضع الكمبيوتر (UA ديسكتوب)"), Settings.desktopMode(this),
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                        Settings.setDesktopMode(MainActivity.this, checked);
                        applyUserAgent();
                        if (current != null) current.web.reload();
                    }
                });
        TextView uaLine = Ui.label(this, Settings.desktopMode(this)
                        ? UserAgent.desktop(null, UserAgent.CHROME_VERSION)
                        : UserAgent.mobile(Build.VERSION.RELEASE, Build.MODEL, UserAgent.CHROME_VERSION),
                9, Ui.MUTED, false);
        uaLine.setPadding(0, Ui.dp(this, 2), 0, 0);
        ui1.addView(uaLine);

        // ================= التحميل =================
        LinearLayout dl = settingsGroup(col, T.t("التحميل"), false);
        dl.addView(Ui.label(this, T.t("عدد الاتصالات للتنزيل"), 15, Ui.TEXT, true));
        final int[] threads = new int[]{Settings.threads(this)};
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 6));
        final TextView num = Ui.label(this, String.valueOf(threads[0]), 26, Ui.ACCENT, true);
        num.setGravity(Gravity.CENTER);
        final TextView hls = Ui.label(this, "", 11, Ui.MUTED, false);
        TextView minus = Ui.label(this, "\u2212", 26, Ui.TEXT, true);
        minus.setGravity(Gravity.CENTER);
        minus.setBackground(Ui.round(Ui.CARD2, 10, this));
        TextView plus = Ui.label(this, "+", 24, Ui.TEXT, true);
        plus.setGravity(Gravity.CENTER);
        plus.setBackground(Ui.round(Ui.CARD2, 10, this));
        row.addView(minus, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 48)));
        row.addView(num, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(plus, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 48)));
        dl.addView(row);
        final Runnable updateThreads = new Runnable() {
            public void run() {
                num.setText(String.valueOf(threads[0]));
                Settings.setThreads(MainActivity.this, threads[0]);
                int h = Settings.hlsConnections(MainActivity.this);
                hls.setText(T.t("البث المقسّم هيستخدم ") + h + T.t(" اتصال"));
            }
        };
        updateThreads.run();
        dl.addView(hls);
        settingsNote(dl, T.t("ملحوظة بصراحة: زيادة الاتصالات مش دايمًا أسرع — في سيرفرات بتحدد سرعة كل اتصال لوحده، ")
                + T.t("فـ16 اتصال ممكن يطلعوا أبطأ من 4. جرّب واختار اللي أسرع عندك."));
        minus.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (threads[0] > Settings.MIN_THREADS) {
                    threads[0]--;
                    updateThreads.run();
                }
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (threads[0] < Settings.MAX_THREADS) {
                    threads[0]++;
                    updateThreads.run();
                }
            }
        });

        // ================= الخصوصية =================
        LinearLayout priv = settingsGroup(col, T.t("الخصوصية"), false);
        settingsSwitch(priv, T.t("حجب الإعلانات والمتابعين"), Settings.blockerOn(this),
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                        Settings.setBlockerOn(MainActivity.this, checked);
                        if (checked && current != null) current.web.reload();
                    }
                });
        if (host.length() > 0) {
            settingsSwitch(priv, T.t("إيقاف الحجب في ") + host, Settings.siteOff(this, host),
                    new android.widget.CompoundButton.OnCheckedChangeListener() {
                        public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                            Settings.setSiteOff(MainActivity.this, host, checked);
                            if (current != null) current.web.reload();
                        }
                    });
            settingsSwitch(priv, T.t("وضع متوافق لـ") + host, Settings.compatMode(this, host),
                    new android.widget.CompoundButton.OnCheckedChangeListener() {
                        public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                            Settings.setCompatMode(MainActivity.this, host, checked);
                            if (current != null) setCompatFlag(current.web, current.url);
                        }
                    });
            settingsNote(priv, T.t("وضع متوافق: يوقف إخفاء الطبقات والحارس لو الموقع بيتعطل."));
        }
        settingsSwitch(priv, T.t("السماح بحماية الحقوق DRM تلقائيًا"), Settings.drmAuto(this),
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                        Settings.setDrmAuto(MainActivity.this, checked);
                    }
                });
        settingsNote(priv, T.t("بيتسمح تلقائي للمواقع المعروفة بس (نتفليكس، شاهد، سبوتيفاي، يوتيوب، برايم فيديو، أنغامي، ساوند كلاود، تويتش...). أي موقع تاني هيسألك في كل مرة."));

        settingsRow(priv, T.t("المواقع المحمية") + " (" + Guard.count(this) + ")", Ui.TEXT,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        openProtectedSites();
                    }
                });
        settingsNote(priv, T.t("المواقع دي الحرق مش بيلمس بياناتها (كوكيز وتخزين وتسجيل دخول). التاب نفسه بيتقفل زي أي تاب."));

        settingsRow(priv, T.t("مسح البيانات…"), Ui.ERR, new View.OnClickListener() {
            public void onClick(View v) {
                openClearHistory();
            }
        });

        // ================= الفيديو والتحميل السريع =================
        LinearLayout vid = settingsGroup(col, T.t("الفيديو والتحميل السريع"), false);
        settingsSwitch(vid, T.t("زرار التحميل على الفيديو (البابل)"), Settings.pageButton(this),
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                        Settings.setPageButton(MainActivity.this, checked);
                        for (Tab t : tabs) {
                            try {
                                if (checked) PageButton.inject(t.web);
                                else PageButton.remove(t.web);
                            } catch (Throwable ignored) { }
                        }
                    }
                });
        settingsNote(vid, T.t("لو قفلته، تقدر تنزّل أي فيديو بالضغط المطول عليه."));

        // ================= التسجيل =================
        LinearLayout rec = settingsGroup(col, T.t("التسجيل"), false);
        settingsRow(rec, T.t("⏺  تسجيل الشاشة — يسجّل اللي بيحصل على الشاشة ويحفظه فيديو MP4 في مجلد Surf"),
                Ui.ACCENT, new View.OnClickListener() {
                    public void onClick(View v) {
                        startScreenRecordingFlow();
                    }
                });
        settingsSwitch(rec, T.t("البابل العائم لتسجيل الشاشة فوق أي تطبيق"), BubbleService.running(),
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                        if (checked) {
                            if (!android.provider.Settings.canDrawOverlays(MainActivity.this)) {
                                toast(T.t("محتاج إذن «الظهور فوق التطبيقات» مرة واحدة عشان البابل يشتغل"));
                                try {
                                    startActivity(new Intent(
                                            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            android.net.Uri.parse("package:" + getPackageName())));
                                } catch (Exception ignored) { }
                                Settings.setBubbleEnabled(MainActivity.this, true);
                                return;
                            }
                            Settings.setBubbleEnabled(MainActivity.this, true);
                            startService(new Intent(MainActivity.this, BubbleService.class));
                        } else {
                            Settings.setBubbleEnabled(MainActivity.this, false);
                            BubbleService.hide(MainActivity.this);
                        }
                    }
                });

        settingsTitle(rec, T.t("جودة تسجيل البث الحي"), 14);
        final int[] height = new int[]{Settings.recHeight(this)};
        String[] hLabels = new String[Settings.REC_HEIGHTS.length];
        int[] hValues = new int[Settings.REC_HEIGHTS.length];
        for (int i = 0; i < hValues.length; i++) {
            hValues[i] = Settings.REC_HEIGHTS[i];
            hLabels[i] = Settings.heightLabel(hValues[i]);
        }
        settingsPills(rec, hLabels, hValues, height, new Runnable() {
            public void run() {
                Settings.setRecHeight(MainActivity.this, height[0]);
            }
        });
        settingsNote(rec, T.t("بنختار أقرب جودة متاحة للبث، ولو مش موجودة بننزل للأقل منها."));

        settingsTitle(rec, T.t("سقف حجم التسجيل"), 12);
        final int[] cap = new int[]{Settings.sizeCapMb(this)};
        final int[] caps = {0, 500, 1000, 2000};
        String[] capLabels = {T.t("بلا حد"), T.t("٥٠٠ ميجا"), T.t("١ جيجا"), T.t("٢ جيجا")};
        settingsPills(rec, capLabels, caps, cap, new Runnable() {
            public void run() {
                Settings.setSizeCapMb(MainActivity.this, cap[0]);
            }
        });
        settingsNote(rec, T.t("لما التسجيل يوصل السقف بيقف لوحده ويحفظ اللي اتسجل."));

        // ================= التشخيص =================
        LinearLayout diag = settingsGroup(col, T.t("التشخيص"), false);
        settingsRow(diag, T.t("اختبار الماكسّر (ثانيتين)"), Ui.TEXT, new View.OnClickListener() {
            public void onClick(View v) {
                runMuxerTest();
            }
        });
        settingsRow(diag, T.t("نسخ تقرير التشخيص"), Ui.TEXT, new View.OnClickListener() {
            public void onClick(View v) {
                copyDiagnosticReport();
            }
        });
        settingsRow(diag, T.t("معلومات الإصدار"), Ui.TEXT, new View.OnClickListener() {
            public void onClick(View v) {
                showAbout();
            }
        });

        showOverlay(page);
    }

    private void runMuxerTest() {
        final File out = new File(getCacheDir(), "muxertest-" + System.currentTimeMillis() + ".mp4");
        toast(T.t("بيختبر الماكسّر 2 ثانية…"));
        new Thread(new Runnable() {
            public void run() {
                String bad;
                try {
                    bad = MuxerSelfTest.run(out);
                } catch (Throwable t) {
                    bad = String.valueOf(t);
                }
                final String report = bad == null
                        ? T.t("الماكسّر سليم · ") + OutputCheck.report(out) : bad;
                try { out.delete(); } catch (Throwable ignored) { }
                ui.post(new Runnable() {
                    public void run() {
                        new android.app.AlertDialog.Builder(MainActivity.this, R.style.SurfDialog)
                                .setMessage(report)
                                .setPositiveButton(T.t("تمام"), null)
                                .show();
                    }
                });
            }
        }, "muxer-test").start();
    }

    private void copyDiagnosticReport() {
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) { }
        String report = Diagnostics.build(current == null ? "" : current.url, "", "", "",
                "settings", version, Build.VERSION.RELEASE + " / " + Build.MODEL, "");
        copyToClipboard(report, T.t("تقرير التشخيص"));
    }

    /** Settings → the protected sites list: what is protected, remove one, add one. */
    void openProtectedSites() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 16);
        box.setPadding(pad, pad, pad, pad);

        box.addView(Ui.label(this, T.t("المواقع المحمية"), 16, Ui.TEXT, true));
        TextView note = Ui.label(this,
                T.t("المواقع دي الحرق مش بيلمس بياناتها: الكوكيز والتخزين وتسجيل الدخول بيفضلوا. التاب نفسه بيتقفل زي أي تاب."),
                11, Ui.MUTED, false);
        note.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));
        box.addView(note);

        final LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(listBox);

        LinearLayout addRow = new LinearLayout(this);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.MUTED);
        input.setHint(T.t("مثال: example.com"));
        input.setTextSize(13);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setBackground(Ui.roundStroke(0x00000000, Ui.LINE, 12, this));
        input.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        addRow.addView(input, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView add = Ui.label(this, T.t("أضف"), 13, Ui.BG, true);
        add.setGravity(Gravity.CENTER);
        add.setBackground(Ui.round(Ui.ACCENT, 12, this));
        add.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = Ui.dp(this, 8);
        addRow.addView(add, alp);
        LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arlp.topMargin = Ui.dp(this, 12);
        box.addView(addRow, arlp);

        final Runnable[] paint = new Runnable[1];
        paint[0] = new Runnable() {
            public void run() {
                listBox.removeAllViews();
                java.util.List<String> sorted =
                        new java.util.ArrayList<String>(Guard.all(MainActivity.this));
                if (sorted.isEmpty()) {
                    TextView none = Ui.label(MainActivity.this,
                            T.t("مفيش مواقع محمية لسه."), 13, Ui.MUTED, false);
                    none.setPadding(0, Ui.dp(MainActivity.this, 8), 0, Ui.dp(MainActivity.this, 8));
                    listBox.addView(none);
                    return;
                }
                java.util.Collections.sort(sorted);
                for (final String h : sorted) {
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, Ui.dp(MainActivity.this, 8), 0, Ui.dp(MainActivity.this, 8));
                    TextView name = Ui.label(MainActivity.this, h, 14, Ui.TEXT, false);
                    row.addView(name, new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    TextView rm = Ui.label(MainActivity.this, T.t("شيل"), 12, Ui.ERR, true);
                    rm.setPadding(Ui.dp(MainActivity.this, 12), Ui.dp(MainActivity.this, 6),
                            Ui.dp(MainActivity.this, 12), Ui.dp(MainActivity.this, 6));
                    rm.setBackground(Ui.roundStroke(0x00000000, Ui.ERR, 10, MainActivity.this));
                    rm.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            Guard.unprotect(MainActivity.this, h);
                            toast(T.t("اتشال من القائمة: ") + h);
                            paint[0].run();
                        }
                    });
                    row.addView(rm);
                    listBox.addView(row);
                }
            }
        };
        paint[0].run();

        add.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String h = Guard.normalize(input.getText().toString());
                if (h.length() == 0) {
                    toast(T.t("اكتب اسم موقع صحيح، زي example.com"));
                    return;
                }
                if (Guard.protect(MainActivity.this, h)) {
                    toast(T.t("اتضاف للقائمة المحمية: ") + h);
                    input.setText("");
                } else {
                    toast(T.t("الموقع ده متضاف قبل كده"));
                }
                paint[0].run();
            }
        });

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setView(sv)
                .setNegativeButton(T.t("تمام"), null)
                .show();
    }

    void openClearHistory() {
        final boolean[] pick = new boolean[]{true, true, true, false};

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 18);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.label(this, T.t("إيه اللي يتمسح؟"), 16, Ui.TEXT, true));

        final android.widget.CheckBox cbHistory = check(T.t("سجل التصفح والكاش"), pick, 0, box);
        final android.widget.CheckBox cbCookies = check(T.t("الكوكيز وبيانات المواقع"), pick, 1, box);
        final android.widget.CheckBox cbMedia = check(T.t("قائمة الفيديوهات المكتشفة"), pick, 2, box);
        final android.widget.CheckBox cbFiles = check(T.t("حذف الملفات المنزّلة كمان"), pick, 3, box);

        TextView warn = Ui.label(this,
                T.t("الملفات اللي نزّلتها مش هتتمسح إلا لو علّمت على الخيار الأخير — وساعتها مش هترجع."),
                11, Ui.WARN, false);
        warn.setPadding(0, Ui.dp(this, 10), 0, 0);
        box.addView(warn);

        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("مسح البيانات"))
                .setView(box)
                .setNegativeButton(T.t("إلغاء"), null)
                .setPositiveButton(T.t("امسح"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        confirmClear(cbHistory.isChecked(), cbCookies.isChecked(),
                                cbMedia.isChecked(), cbFiles.isChecked());
                    }
                })
                .show();
    }

    private android.widget.CheckBox check(String text, final boolean[] pick, final int idx,
                                          LinearLayout parent) {
        android.widget.CheckBox cb = new android.widget.CheckBox(this);
        cb.setText(text);
        cb.setTextColor(Ui.TEXT);
        cb.setTextSize(14);
        cb.setChecked(pick[idx]);
        cb.setPadding(0, Ui.dp(this, 8), 0, 0);
        cb.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                pick[idx] = checked;
            }
        });
        parent.addView(cb);
        return cb;
    }

    private void confirmClear(final boolean history, final boolean cookies, final boolean media,
                              final boolean files) {
        StringBuilder what = new StringBuilder();
        if (history) what.append(T.t("\n• سجل التصفح والكاش"));
        if (cookies) what.append(T.t("\n• الكوكيز وبيانات المواقع"));
        if (media) what.append(T.t("\n• قائمة الفيديوهات المكتشفة"));
        if (files) what.append(T.t("\n• حذف الملفات المنزّلة (مش هترجع)"));
        if (what.length() == 0) {
            toast(T.t("مفيش حاجة متحددة"));
            return;
        }
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("متأكد؟"))
                .setMessage(T.t("هيتم مسح:") + what)
                .setNegativeButton(T.t("إلغاء"), null)
                .setPositiveButton(T.t("أيوه امسح"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        doClear(history, cookies, media, files);
                    }
                })
                .show();
    }

    private void doClear(boolean history, boolean cookies, boolean media, boolean files) {
        java.util.List<android.webkit.WebView> views = new java.util.ArrayList<android.webkit.WebView>();
        for (Tab t : tabs) views.add(t.web);
        HistoryCleaner.Result res = HistoryCleaner.clear(this, views, sniffer,
                history, cookies, media, files);
        if (media) sniffer.clear();
        updateCounts();
        updateTabStrip();
        new android.app.AlertDialog.Builder(this, R.style.SurfDialog)
                .setTitle(T.t("خلص"))
                .setMessage(res.summary())
                .setPositiveButton(T.t("تمام"), null)
                .show();
    }

    // ---------------------------------------------------------------- web clients

    class Bridge {
        final Tab tab;

        Bridge(Tab t) {
            tab = t;
        }

        @JavascriptInterface
        public void pageFetch(String id, int status, String body, String error) {
            PageFetch.complete(id, status, body, error);
        }

        /** The player's video rect in CSS pixels; the crop converts it to screen pixels. */
        @JavascriptInterface
        public void videoRect(double left, double top, double width, double height, double dpr) {
            VideoRect.set(left, top, width, height, dpr);
        }

        @JavascriptInterface
        public void noVideoRect() {
            VideoRect.clear();
        }

        @JavascriptInterface
        public void captureChunk(final String b64) {
            CaptureStore.append(b64);
        }

        @JavascriptInterface
        public void pageScript(final String name) {
            PageScripts.mark(name);
            ui.post(new Runnable() {
                public void run() {
                    showScriptDot();
                }
            });
        }

        /** A long press on a video/image inside the page, reported by LongPressScript. */
        @JavascriptInterface
        public void longPress(final String json) {
            ui.post(new Runnable() {
                public void run() {
                    try {
                        handleLongPressJson(json, tab);
                    } catch (Throwable ignored) { }
                }
            });
        }

        /** The page says the user really pressed something: the next navigation is theirs. */
        @JavascriptInterface
        public void tapLink(String href) {
            lastPageTapAt = System.currentTimeMillis();
            lastPageTapHref = href == null ? "" : href;
        }

        @JavascriptInterface
        public void scrollPos(int y) {
            if (tab == current) pageScrollY = y;
        }

        @JavascriptInterface
        public void blobStart(String id, long size) {
            blobId = BlobDownload.begin(MainActivity.this, size, "");
        }

        @JavascriptInterface
        public void blobChunk(String id, String b64) {
            BlobDownload.chunk(blobId, b64);
        }

        @JavascriptInterface
        public void blobEnd(String id) {
            final String result = BlobDownload.finish(MainActivity.this, blobId);
            final String current = blobId;
            blobId = null;
            ui.post(new Runnable() {
                public void run() {
                    if (result == null) {
                        toast(T.t("اتحفظ في التنزيلات"));
                    } else if ("empty".equals(result) || "failed".equals(result)) {
                        showMemoryVideoDialog();
                    } else {
                        toast(T.t("مش قادر أحفظ الملف: ") + result);
                    }
                    refreshCounts.run();
                }
            });
        }

        @JavascriptInterface
        public void blobFail(String id) {
            BlobDownload.fail(blobId);
            blobId = null;
            ui.post(new Runnable() {
                public void run() {
                    showMemoryVideoDialog();
                }
            });
        }

        @JavascriptInterface
        public void videoEvent(final String json) {
            ui.post(new Runnable() {
                public void run() {
                    try {
                        onVideoEvent(json, tab);
                    } catch (Exception ignored) { }
                }
            });
        }

        @JavascriptInterface
        public void media(String json) {
            try {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    String u = arr.optString(i);
                    if (u != null && u.length() > 0) sniffer.add(u, tab.url, tab.label(), "", "", tab.id);
                }
            } catch (Exception ignored) { }
            ui.post(refreshCounts);
        }
    }

    class Client extends WebViewClient {
        final Tab tab;

        Client(Tab t) {
            tab = t;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            String u = request.getUrl() != null ? request.getUrl().toString() : "";
            try {
                String to = Naming.hostOf(u);
                String from = Naming.hostOf(tab.url);
                long now = System.currentTimeMillis();
                long sinceLift = gestureUpAt == 0 ? Long.MAX_VALUE : now - gestureUpAt;
                long sinceTap = Math.min(sinceLift,
                        lastPageTapAt == 0 ? Long.MAX_VALUE : now - lastPageTapAt);
                // A tap wins, a download wins, a site this tab already visited wins. What is left is
                // the ad script that changes the page a second after the click: that one is dropped.
                if (NavGuard.isAdJump(request.isForMainFrame(), request.hasGesture(), tab.loaded,
                        fingerDown, sinceTap, NewWindow.isFileLink(u),
                        tab.hostsSeen.contains(NavGuard.baseDomain(to)), to, from,
                        Settings.compatMode(MainActivity.this, from))) {
                    PageScripts.mark("blocked-offsite:" + to);
                    return true;
                }
            } catch (Throwable ignored) { }
            return handleNav(u);
        }

        @SuppressWarnings("deprecation")
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return handleNav(url);
        }

        private boolean handleNav(String url) {
            if (url == null) return false;
            String low = url.toLowerCase();
            if (low.startsWith("http://") && Settings.httpsOnly(MainActivity.this)) {
                String up = "https://" + url.substring("http://".length());
                PageScripts.mark("https-upgrade");
                loadInApp(up);
                return true;
            }
            // TikTok app links: never hand the user to another app, and never leave a blank page.
            if (SiteRules.isAppLink(url)) {
                String https = SiteRules.httpsFromAppLink(url);
                if (https != null) loadInApp(https);
                return true;
            }
            if (low.startsWith("http://") || low.startsWith("https://")) {
                return false;
            }
            if (low.startsWith("about:") || low.startsWith("javascript:")
                    || low.startsWith("blob:") || low.startsWith("data:")) {
                return true;
            }
            if (low.startsWith("intent:")) {
                Intent intent = null;
                try {
                    intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                } catch (Exception ignored) { }
                if (intent != null) {
                    Uri data = intent.getData();
                    String scheme = data == null ? null : data.getScheme();
                    if (scheme != null && (scheme.equalsIgnoreCase("http")
                            || scheme.equalsIgnoreCase("https"))) {
                        loadInApp(data.toString());
                        return true;
                    }
                    try {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(intent);
                        return true;
                    } catch (Exception ignored) { }
                    String fallback = intent.getStringExtra("browser_fallback_url");
                    if (fallback != null && fallback.length() > 0) {
                        loadInApp(fallback);
                        return true;
                    }
                }
                return true;
            }
            openExternal(url);
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            try {
                String u = request.getUrl() != null ? request.getUrl().toString() : null;
                if (u != null && blockerActive(tab.url) && !request.isForMainFrame()
                        && AdBlocker.get(MainActivity.this).shouldBlockCounted(u)) {
                    return new WebResourceResponse("text/plain", "utf-8",
                            new ByteArrayInputStream(new byte[0]));
                }
                if (u != null && TeeSession.armed()) {
                    try {
                        if (TeeSession.mayHandle(u)) {
                            WebResourceResponse tee = TeeSession.handle(request);
                            if (tee != null) return tee;
                        }
                    } catch (Throwable ignored) {
                        // Never break the page: fall through to the normal WebView load.
                    }
                }
                if (u != null) {
                    boolean hit = Sniffer.interesting(u);
                    if (!hit && request.getRequestHeaders() != null) {
                        String accept = request.getRequestHeaders().get("Accept");
                        if (accept != null && (accept.contains("video/")
                                || accept.contains("application/vnd.apple.mpegurl"))) {
                            hit = Sniffer.mediaByAccept(u);
                        }
                    }
                    if (hit) {
                        String ref = null;
                        String reqUa = null;
                        try {
                            if (request.getRequestHeaders() != null) {
                                ref = request.getRequestHeaders().get("Referer");
                                reqUa = request.getRequestHeaders().get("User-Agent");
                            }
                        } catch (Exception ignored) { }
                        sniffer.add(u, tab.url, tab.label(), ref == null ? "" : ref,
                                reqUa == null ? "" : reqUa, tab.id);
                        netHits++;
                        PageScripts.mark("netsniff:" + netHits);
                        ui.post(refreshCounts);
                    }
                }
            } catch (Exception ignored) { }
            return null;
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            tab.url = url == null ? "" : url;
            tab.loaded = false;
            try { tab.hostsSeen.add(NavGuard.baseDomain(Naming.hostOf(tab.url))); } catch (Throwable ignored) { }
            if (tab == current) netHits = 0;
            dismissMenu();
            applySiteUa(view, url);
            NetHookScript.inject(view);
            PageScanScript.inject(view);
            setCompatFlag(view, url);
            if (tab == current) {
                if (bar != null) bar.setText(tab.url);
                progress.setVisibility(View.VISIBLE);
                hideSuggest();
                syncHome();
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request,
                                    android.webkit.WebResourceError error) {
            try {
                if (request != null && request.isForMainFrame()) {
                    // -10 is ERR_UNKNOWN_URL_SCHEME: what a non-http scheme looks like here.
                    PageScripts.mark("err:" + error.getErrorCode()
                            + ":" + Naming.hostOf(request.getUrl() == null ? ""
                                    : request.getUrl().toString()));
                    toast(T.t("الصفحة مرجعتش (") + error.getErrorCode() + ")");
                }
            } catch (Throwable ignored) { }
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            // Single-page sites swap their content without a new onPageFinished: re-arm here too.
            try {
                PageScanScript.inject(view);
                LongPressScript.inject(view);
                TapScript.inject(view);
                PageButton.inject(view);
                if (blockerActive(url)) OverlayScript.inject(view);
            } catch (Throwable ignored) { }
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            tab.loaded = true;
            tab.loadedAt = System.currentTimeMillis();
            if (!tab.incognito) {
                try {
                    History.add(MainActivity.this, url, view.getTitle());
                } catch (Throwable ignored) { }
            }
            try {
                AdBlocker.get(MainActivity.this).setPageHost(Naming.hostOf(url));
            } catch (Exception ignored) { }
            try {
                view.evaluateJavascript(RectScript.JS, null);
            } catch (Exception ignored) { }
            PageButton.inject(view);
            LongPressScript.inject(view);
            PageScanScript.inject(view);
            TapScript.inject(view);
            tab.url = url == null ? "" : url;
            if (blockerActive(tab.url)) {
                injectCosmetic(tab);
                OverlayScript.inject(view);
            }
            scanPage(tab);
            if (tab == current) {
                progress.setVisibility(View.GONE);
                updateCounts();
                syncHome();
            }
            updateTabStrip();
            // Refresh the tab's preview once the page has painted (UI thread, visible tab only).
            ui.postDelayed(new Runnable() {
                public void run() {
                    if (tab == current && tabs.contains(tab) && overlay == null) captureThumb(tab);
                }
            }, 700);
        }
    }

    /** Sites where a silent DRM grant is expected: paid or login-only streaming services. */
    private static final String[] DRM_SITES = {
            "spotify.com", "netflix.com", "shahid.net", "shahid.mbc.net", "youtube.com",
            "music.youtube.com", "primevideo.com", "amazon.com", "anghami.com", "soundcloud.com",
            "twitch.tv", "disneyplus.com", "starzplay.com", "osn.com", "osnplus.com",
            "watch.iq.com", "viu.com", "max.com", "hulu.com", "tv.apple.com", "crunchyroll.com"
    };

    /** True only when DRM is the whole request, so nothing else rides along on a silent grant. */
    static boolean onlyDrm(String[] res) {
        if (res == null || res.length == 0) return false;
        for (String r : res) {
            if (r == null || !r.contains("PROTECTED_MEDIA_ID")) return false;
        }
        return true;
    }

    static boolean drmSite(String url) {
        String host = Naming.hostOf(url);
        if (host == null || host.length() == 0) return false;
        host = host.toLowerCase(java.util.Locale.US);
        for (String d : DRM_SITES) {
            if (host.equals(d) || host.endsWith("." + d)) return true;
        }
        return false;
    }

    class Chrome extends WebChromeClient {
        private android.webkit.PermissionRequest pending;

        @Override
        public void onPermissionRequest(final android.webkit.PermissionRequest request) {
            try {
                final String[] res = request.getResources();
                // DRM on the big streaming services is granted without a prompt; every other
                // resource, and every other site, still asks every single time.
                if (Settings.drmAuto(MainActivity.this) && onlyDrm(res)
                        && drmSite(tab == null ? "" : tab.url)) {
                    try {
                        request.grant(res);
                    } catch (Throwable grantFailed) {
                        try { request.deny(); } catch (Throwable ignored) { }
                    }
                    return;
                }
                StringBuilder what = new StringBuilder();
                for (String r : res) {
                    if (r.contains("VIDEO")) what.append(T.t("الكاميرا "));
                    else if (r.contains("AUDIO")) what.append(T.t("المايك "));
                    else what.append(r).append(" ");
                }
                pending = request;
                ui.post(new Runnable() {
                    public void run() {
                        try {
                            new android.app.AlertDialog.Builder(MainActivity.this,
                                    R.style.SurfDialog)
                                    .setTitle(T.t("الموقع طالب ") + what.toString().trim())
                                    .setMessage(Naming.hostOf(tab.url) + T.t(" عايز يستخدم ")
                                            + what.toString().trim() + T.t(". توافق؟"))
                                    .setPositiveButton(T.t("اسمح"), new android.content.DialogInterface.OnClickListener() {
                                        public void onClick(android.content.DialogInterface d, int w) {
                                            try { request.grant(res); } catch (Throwable ignored) { }
                                            pending = null;
                                        }
                                    })
                                    .setNegativeButton(T.t("ارفض"), new android.content.DialogInterface.OnClickListener() {
                                        public void onClick(android.content.DialogInterface d, int w) {
                                            try { request.deny(); } catch (Throwable ignored) { }
                                            pending = null;
                                        }
                                    })
                                    .setCancelable(false)
                                    .show();
                        } catch (Throwable t) {
                            try { request.deny(); } catch (Throwable ignored) { }
                        }
                    }
                });
            } catch (Throwable t) {
                try { request.deny(); } catch (Throwable ignored) { }
            }
        }

        @Override
        public void onGeolocationPermissionsShowPrompt(final String origin,
                                                       final android.webkit.GeolocationPermissions.Callback cb) {
            ui.post(new Runnable() {
                public void run() {
                    try {
                        new android.app.AlertDialog.Builder(MainActivity.this,
                                R.style.SurfDialog)
                                .setTitle(T.t("الموقع طالب موقعك"))
                                .setMessage(Naming.hostOf(origin) + T.t(" عايز يعرف مكانك. توافق؟"))
                                .setPositiveButton(T.t("اسمح"), new android.content.DialogInterface.OnClickListener() {
                                    public void onClick(android.content.DialogInterface d, int w) {
                                        cb.invoke(origin, true, false);   // never remembered
                                    }
                                })
                                .setNegativeButton(T.t("ارفض"), new android.content.DialogInterface.OnClickListener() {
                                    public void onClick(android.content.DialogInterface d, int w) {
                                        cb.invoke(origin, false, false);
                                    }
                                })
                                .setCancelable(false)
                                .show();
                    } catch (Throwable t) {
                        cb.invoke(origin, false, false);
                    }
                }
            });
        }

        final Tab tab;

        Chrome(Tab t) {
            tab = t;
        }

        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            if (tab == current) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }
        }

        @Override
        public void onReceivedTitle(WebView view, String title) {
            tab.title = title == null ? "" : title;
            updateTabStrip();
        }

        /**
         * A page asked for a new window (target=_blank, window.open). WebView hands us the message
         * that carries the request, so a throwaway WebView catches the URL it wants and we turn it
         * into a real tab — or a download when the URL is a file. The throwaway is destroyed after.
         */
        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture,
                                      android.os.Message resultMsg) {
            if (resultMsg == null || !(resultMsg.obj instanceof WebView.WebViewTransport)) {
                return false;
            }
            final boolean gesture = isUserGesture;
            final WebView temp = new WebView(MainActivity.this);
            try {
                temp.getSettings().setJavaScriptEnabled(true);
                temp.getSettings().setDomStorageEnabled(true);
                temp.getSettings().setSupportMultipleWindows(true);
            } catch (Throwable ignored) { }
            temp.setWebViewClient(new WebViewClient() {
                private boolean taken;

                private void take(String url) {
                    if (taken) return;
                    taken = true;
                    ui.post(new Runnable() {
                        public void run() {
                            try {
                                webHost.removeView(temp);
                                temp.loadUrl("about:blank");
                                temp.destroy();
                            } catch (Throwable ignored) { }
                        }
                    });
                    handleNewWindow(url, gesture);
                }

                @Override
                public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                    take(request == null || request.getUrl() == null
                            ? "" : request.getUrl().toString());
                    return true;
                }

                @SuppressWarnings("deprecation")
                @Override
                public boolean shouldOverrideUrlLoading(WebView v, String url) {
                    take(url);
                    return true;
                }

                @Override
                public void onPageStarted(WebView v, String url, Bitmap favicon) {
                    take(url);
                }
            });
            try {
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(temp);
                resultMsg.sendToTarget();
                return true;
            } catch (Throwable t) {
                try { temp.destroy(); } catch (Throwable ignored) { }
                return false;
            }
        }

        @Override
        public void onCloseWindow(WebView window) {
            if (window != null) {
                for (Tab t : new ArrayList<Tab>(tabs)) {
                    if (t.web == window) {
                        closeTab(t);
                        return;
                    }
                }
                try { window.destroy(); } catch (Exception ignored) { }
            }
        }
    }
}



