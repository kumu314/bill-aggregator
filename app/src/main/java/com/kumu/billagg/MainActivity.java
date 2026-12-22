package com.kumu.billagg;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * v8: keep-alive/status fixes on top of the v7 UI (battery-whitelist
 * system dialog, honest log-freshness wording, listener rebind on
 * resume + connect timestamps). v7 UI: professional bookkeeping-app
 * look with framework APIs only.
 * Design system: warm off-white background, deep teal-green primary, ink
 * text, income green / expense red, per-source and per-category colors,
 * rounded cards with hairline borders, bottom navigation, grouped detail
 * list with category icon circles. All v1-v6 features preserved.
 */
public class MainActivity extends Activity {

    private static final int REQ_PICK_FILE = 42;
    // v10: open the bill list directly; when the session has expired the
    // school site redirects to its login page, which triggers auto re-login.
    private static final String CARD_URL = CardLoginLogic.BILL_LIST_URL;
    private static final String[] SOURCES = {DbHelper.SRC_WECHAT, DbHelper.SRC_ALIPAY, DbHelper.SRC_CARD, DbHelper.SRC_BANK, DbHelper.SRC_MANUAL};
    private static final String[] FILTERS = {"全部", DbHelper.SRC_WECHAT, DbHelper.SRC_ALIPAY, DbHelper.SRC_CARD, DbHelper.SRC_BANK, DbHelper.SRC_MANUAL};
    private static final String[] DIR_FILTERS = {"全部", DbHelper.DIR_OUT, DbHelper.DIR_IN};

    // ---- design tokens (v12): values come from DesignTokens palettes,
    // light or dark following the system uiMode. Contrast/touch/motion
    // constants are JVM-tested in tests/TestV12.java. ----
    private DesignTokens.Palette pal = DesignTokens.LIGHT;
    private boolean darkMode = false;
    private int C_BG, C_CARD, C_INK, C_MUTED, C_PRIMARY, C_ON_PRIMARY;
    private int C_PRIMARY_TEXT, C_PRIMARY_SOFT, C_BORDER;
    private int C_INCOME, C_EXPENSE, C_WARN, C_TRACK;
    private int C_INPUT_BG, C_DANGER_BG, C_DANGER_BORDER;
    private int C_HERO, C_HERO_LABEL, C_HERO_SUB;

    private void applyPalette(boolean dark) {
        int themeIndex = 6; // v15 default: 夜间 (pure black + deep gray + blue)
        boolean autoNight = true;
        try {
            android.content.SharedPreferences prefs = getSharedPreferences("billagg_ui", MODE_PRIVATE);
            // v17: one-time switch to the pure-black night theme so the
            // replica look shows on first launch; user can change back
            // in Settings afterwards.
            if (!prefs.getBoolean("v17_theme_migrated", false)) {
                prefs.edit().putString("theme_index", "6")
                        .putBoolean("v17_theme_migrated", true).apply();
            }
            themeIndex = Integer.parseInt(prefs.getString("theme_index", "6"));
            autoNight = prefs.getBoolean("theme_auto_night_pref", true);
        } catch (Exception ignored) { }
        pal = DesignTokens.paletteFor(themeIndex, autoNight && dark);
        darkMode = pal.dark;
        C_BG = pal.bg; C_CARD = pal.card; C_INK = pal.ink; C_MUTED = pal.muted;
        C_PRIMARY = pal.primary; C_ON_PRIMARY = pal.onPrimary;
        C_PRIMARY_TEXT = pal.primaryText; C_PRIMARY_SOFT = pal.primarySoft;
        C_BORDER = pal.border;
        boolean swapColors = false;
        try { swapColors = getSharedPreferences("billagg_ui", MODE_PRIVATE)
                .getBoolean("amount_color_swap", false); } catch (Exception ignored) { }
        C_INCOME = swapColors ? pal.expense : pal.income;
        C_EXPENSE = swapColors ? pal.income : pal.expense;
        C_WARN = pal.warn; C_TRACK = pal.track; C_INPUT_BG = pal.inputBg;
        C_DANGER_BG = pal.dangerBg; C_DANGER_BORDER = pal.dangerBorder;
        C_HERO = pal.hero; C_HERO_LABEL = pal.heroLabel; C_HERO_SUB = pal.heroSub;
    }

    // JS: walk DOM, find signed-amount leaf elements, climb to their transaction block,
    // return JSON [{title, amount, method, timeText, rawBlockText}].
    private static final String JS_EXTRACT =
            "(function(){"
            + "function txt(e){return ((e.innerText||e.textContent)||'').trim();}"
            + "var amtRe=/^[+-]\\s*\\d+\\.\\d{2}$/;"
            + "var timeRe=/(今天|昨天|\\d{4}-\\d{1,2}-\\d{1,2}|\\d{1,2}-\\d{1,2})\\s*\\d{1,2}:\\d{2}/;"
            + "var out=[],seen={};"
            + "var els=document.querySelectorAll('body *');"
            + "for(var i=0;i<els.length;i++){var el=els[i]; if(el.children.length>0) continue;"
            + " var t=txt(el); if(!amtRe.test(t)) continue;"
            + " var node=el,block=null;"
            + " for(var k=0;k<7 && node.parentElement;k++){node=node.parentElement; var bt=txt(node);"
            + "  if(bt.length>400) break;"
            + "  var ls=bt.split('\\n').filter(function(s){return s.trim().length>0;});"
            + "  if(ls.length>=3 && timeRe.test(bt)){block=node;break;} }"
            + " if(!block) continue; var bt2=txt(block); if(seen[bt2]) continue; seen[bt2]=1;"
            + " var lines=bt2.split('\\n').map(function(s){return s.trim();}).filter(Boolean);"
            + " var timeText='',title='',method='';"
            + " for(var j=0;j<lines.length;j++){var l=lines[j]; var tm=l.match(timeRe);"
            + "  if(tm && !timeText){timeText=tm[0]; continue;}"
            + "  if(amtRe.test(l)) continue;"
            + "  if(l.indexOf('支出')===0||l.indexOf('收入')===0||l.indexOf('本月')>=0) continue;"
            + "  if(!title){title=l;} else if(!method && l!==title && l.length<=24){method=l;} }"
            + " out.push({title:title,amount:t,method:method,timeText:timeText,rawBlockText:bt2});"
            + "}"
            + "return JSON.stringify(out);"
            + "})()";

    // JS: scroll window + any scrollable containers to the bottom to trigger
    // lazy-loading of older bill entries before extraction.
    private static final String JS_SCROLL =
            "(function(){try{window.scrollTo(0,document.body.scrollHeight);}catch(e){}"
            + "var els=document.querySelectorAll('body *');"
            + "for(var i=0;i<els.length;i++){var e=els[i];"
            + " if(e.scrollHeight>e.clientHeight+50){e.scrollTop=e.scrollHeight;}}"
            + "try{window.dispatchEvent(new Event('scroll'));}catch(e){}"
            + "return document.body?document.body.scrollHeight:0;})()";

    private static final String JS_DIAG =
            "(function(){return JSON.stringify({url:location.href,"
            + "html:document.documentElement?document.documentElement.outerHTML:'',"
            + "text:document.body?document.body.innerText:''})})()";

    // JS: current URL + visible text, for homepage / bill-list detection (v4).
    private static final String JS_STATE =
            "(function(){return JSON.stringify({url:location.href,"
            + "text:document.body?(document.body.innerText||'').slice(0,4000):''})})()";

    // JS (v13): login-page probe. The real login page carries its
    // account/password signals in input placeholders, which innerText
    // does not contain — that is why auto re-login never fired on the
    // real device. Probe placeholders + password-input presence too.
    private static final String JS_LOGIN_PROBE =
            "(function(){var ph=[],hasPwd=false;"
            + "var ins=document.querySelectorAll('input');"
            + "for(var i=0;i<ins.length;i++){var e=ins[i];"
            + "var r=e.getBoundingClientRect();if(r.width<=0||r.height<=0)continue;"
            + "if(e.placeholder)ph.push(e.placeholder);"
            + "if(e.type==='password')hasPwd=true;}"
            + "return JSON.stringify({url:location.href,"
            + "text:document.body?(document.body.innerText||'').slice(0,4000):'',"
            + "placeholders:ph.join('\\n'),hasPassword:hasPwd})})()";

    // JS (v13): keep the school site in its own light styling. System
    // force-dark was inverting the login inputs into dark-gray blocks on
    // a white page. color-scheme:light + a white page background stop
    // the WebView darkening algorithm; the app UI stays dark.
    private static final String JS_FORCE_LIGHT =
            "(function(){try{"
            + "var m=document.querySelector('meta[name=\"color-scheme\"]');"
            + "if(!m){m=document.createElement('meta');m.name='color-scheme';"
            + "(document.head||document.documentElement).appendChild(m);}"
            + "m.content='light only';"
            + "if(!document.getElementById('billagg-light')){"
            + "var st=document.createElement('style');st.id='billagg-light';"
            + "st.textContent=':root{color-scheme:light only;}"
            + "html,body{background-color:#ffffff;}';"
            + "(document.head||document.documentElement).appendChild(st);}"
            + "}catch(e){}return 1;})()";

    // JS: click the idx-th element whose trimmed text is exactly 账单.
    private static final String JS_CLICK_BILL =
            "(function(){var idx=%d;var preferBottom=%d;var els=document.querySelectorAll('body *');var cands=[];"
            + "for(var i=0;i<els.length;i++){var e=els[i];"
            + " var t=((e.innerText||e.textContent)||'').trim(); if(t!=='账单') continue;"
            + " var r=e.getBoundingClientRect(); if(r.width===0&&r.height===0) continue;"
            + " var bottom=(r.top>window.innerHeight*0.85)?1:0;"
            + " cands.push({e:e,bottom:bottom,top:r.top});}"
            + "cands.sort(function(a,b){if(a.bottom!==b.bottom)return preferBottom?(b.bottom-a.bottom):(a.bottom-b.bottom);return a.top-b.top;});"
            + "if(idx>=cands.length)return JSON.stringify({count:cands.length,clicked:false});"
            + "var target=cands[idx].e;"
            + "try{target.click();}catch(err){}"
            + "try{var ev=document.createEvent('MouseEvents');ev.initEvent('click',true,true);"
            + "target.dispatchEvent(ev);}catch(err2){}"
            + "return JSON.stringify({count:cands.length,clicked:true,bottom:cands[idx].bottom});})()";

    private static final String MSG_STILL_HOME =
            "你还在首页，先手动点页面里的「账单」进账单列表页，再点抓取/导出。";
    private static final String MSG_CHART_PAGE =
            "你现在在统计页，点左下角「账单」进列表页再抓取/导出。";

    private DbHelper db;
    private FrameLayout pageHost;
    private View[] pages = new View[4];
    private int currentTab = 0;
    private Button fabBtn;
    private TextView topTitle; // v16: book/page name in the 52dp top bar
    private LinearLayout headerBar;

    private LinearLayout overviewBox;
    private ScrollView overviewScroll;
    private long highlightTxId = 0; // v26: just-saved row highlight
    private View highlightRow; // v27: scroll target for that row
    private String searchPreset = ""; // v26: report ranking -> search
    private View undoBar;
    private LinearLayout homeStickyBar;
    private TextView homeStickyTitle;
    private CoverView homeCoverView;
    private boolean wallpaperFetching = false;
    private static final int REQ_PICK_WALLPAPER = 45;

    private ListView detailList;
    private DetailAdapter detailAdapter;
    private List<Object> detailItems = new ArrayList<>();
    private String detailFilter = "全部";
    private String detailDirFilter = "全部";
    private Button[] filterBtns;
    private Button[] dirFilterBtns;
    private TextView detailCount;
    private EditText detailSearch;
    private boolean pendingOnly = false;
    private Button pendingChip;
    private TextView detailEmpty;

    private TextView importResult;
    private Button importBtn;
    private TextView notifLog;
    private TextView statusNotif;
    private TextView statusBattery;
    private TextView statusLogLine;
    private TextView statusListenerLine;
    private Button statusNotifBtn;
    private Button statusBatteryBtn;
    private TextView a11yStatus;
    private Button a11yBtn;
    private TextView a11yLog;
    // v32 bill scanning
    private TextView scanStatus;
    private Button scanToggleBtn;
    private Button scanPreviewBtn;
    private LinearLayout shotPreviewBox;
    private EditText shotTextInput;
    private static final int REQ_PICK_SHOTS = 46;

    private WebView cardWeb;
    private ProgressBar webProgress;
    private Button grabBtn;
    private TextView cardPreview;
    private ScrollView cardPreviewScroll;
    private TextView cardPreviewToggle;
    private String lastCardJson = "[]";

    // v10 auto re-login state
    private CardCredentialStore credStore;
    private TextView autoLoginStatus;
    private Button autoLoginSetBtn;
    private Button autoLoginDeleteBtn;
    private Button autoLoginRetryBtn;
    // v20: attempts/stopped/verified/pending-submit are persisted in
    // CardCredentialStore; these are only per-process UI mirrors/flags.
    private boolean autoLoginStopped = false;
    private boolean captchaFilled = false;
    private boolean fillOnlyDone = false;
    private boolean manualSubmitArmed = false;
    private boolean pendingVerification = false;
    private boolean submittingInFlight = false;
    private String autoLoginNote = "";
    // v13: diagnosable state + chained poll schedule (0.5/1/2/4s).
    private CardLoginLogic.AutoState autoLoginState = CardLoginLogic.AutoState.NOT_SET;
    private int autoLoginPollIndex = 0;
    private final android.os.Handler autoLoginHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable autoLoginRunnable = this::checkAutoLogin;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // v12: follow system dark mode. Activity recreates on uiMode
        // change (no configChanges override), so palette is picked once.
        boolean dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        applyPalette(dark);
        // v13: status bar = page background token (warm off-white /
        // deep green-gray), navigation bar = bottom-nav card token.
        // No system ActionBar anymore (NoActionBar theme): the header
        // below is the app's only title. Icon lightness follows mode.
        getWindow().setStatusBarColor(DesignTokens.statusBarColor(pal));
        getWindow().setNavigationBarColor(DesignTokens.navigationBarColor(pal));
        getWindow().getDecorView().setSystemUiVisibility(pal.dark ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        db = new DbHelper(this);
        credStore = new CardCredentialStore(this);
        syncAutoLoginStateFromStore();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);

        // v16 top bar: fixed 52dp. v15 used wrap-content buttons whose
        // default 88dp min width + padding + large font squeezed the
        // weighted title into vertical text, inflating the header to
        // half the screen and truncating +记一笔 off the right edge.
        // Now: 48dp transparent icon buttons, single-line book name,
        // no +记一笔 button (the FAB covers it).
        LinearLayout header = new LinearLayout(this);
        headerBar = header;
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(C_BG);
        header.setPadding(dp(6), 0, dp(6), 0);
        View menuHeaderBtn = iconTouch(IconView.MENU, C_INK, "菜单");
        menuHeaderBtn.setOnClickListener(v -> showDrawer());
        header.addView(menuHeaderBtn, new LinearLayout.LayoutParams(
                dp(DesignTokens.ICON_BUTTON_DP), dp(DesignTokens.ICON_BUTTON_DP)));
        topTitle = text("日常账本", 16, C_INK, true);
        topTitle.setSingleLine(true);
        topTitle.setEllipsize(TextUtils.TruncateAt.END);
        topTitle.setGravity(Gravity.CENTER);
        header.addView(topTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        View calHeaderBtn = iconTouch(IconView.CALENDAR, C_INK, "日历");
        calHeaderBtn.setOnClickListener(v -> showCalendarPage());
        header.addView(calHeaderBtn, new LinearLayout.LayoutParams(
                dp(DesignTokens.ICON_BUTTON_DP), dp(DesignTokens.ICON_BUTTON_DP)));
        View repHeaderBtn = iconTouch(IconView.REPORT, C_INK, "报表");
        repHeaderBtn.setOnClickListener(v -> showReportPage());
        header.addView(repHeaderBtn, new LinearLayout.LayoutParams(
                dp(DesignTokens.ICON_BUTTON_DP), dp(DesignTokens.ICON_BUTTON_DP)));
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(DesignTokens.TOP_BAR_DP)));

        pageHost = new FrameLayout(this);
        root.addView(pageHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        pages[0] = buildOverviewPage();
        pages[1] = buildDetailPage();
        pages[2] = buildImportPage();
        pages[3] = buildCardPage();
        for (View p : pages) pageHost.addView(p);

        // FAB: 记一笔 in the thumb zone (header button kept too).
        fabBtn = new Button(this);
        fabBtn.setText("+");
        fabBtn.setTextSize(20);
        fabBtn.setMinWidth(0);
        fabBtn.setMinHeight(0);
        fabBtn.setPadding(0, 0, 0, 0);
        fabBtn.setTextColor(C_ON_PRIMARY);
        fabBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        fabBtn.setAllCaps(false);
        fabBtn.setStateListAnimator(null);
        fabBtn.setBackground(rippleBg(C_PRIMARY, 0, DesignTokens.RADIUS_PILL_DP));
        fabBtn.setTextColor(Color.WHITE);
        fabBtn.setElevation(dp(6));
        fabBtn.setContentDescription("记一笔");
        fabBtn.setOnClickListener(v -> {
            haptic(v, HapticFeedbackConstants.CLOCK_TICK);
            showTxDialog(null);
        });
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(DesignTokens.FAB_DP), dp(DesignTokens.FAB_DP));
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.setMargins(0, 0, dp(DesignTokens.FAB_EDGE_DP), dp(DesignTokens.FAB_BOTTOM_DP));
        pageHost.addView(fabBtn, fabLp);

        // v16: no bottom nav (duplicated the top bar/drawer and ate
        // height). Home is the overview; detail via drawer/search,
        // import/card/settings via drawer.
        showTab(savedInstanceState == null ? 0
                : savedInstanceState.getInt("tab", 0));
        setContentView(root);
        generateDueRecurring();
        updateWidgetPrefs();
        maybeNotifyReminders();
        checkPinLock();
        boolean quickAdd = getIntent() != null
                && getIntent().getBooleanExtra("quick_add", false);
        if (quickAdd || settingBool("quick_open", false)) {
            showTxDialog(null); // v37: no artificial delay
        }
        handleShareIntent(getIntent());
    }

    @Override
    public void onBackPressed() {
        if (overlayBackHandler != null) { overlayBackHandler.run(); return; }
        if (overlayView != null) { closeOverlay(); return; }
        if (currentTab == 3 && cardWeb != null && cardWeb.canGoBack()) {
            cardWeb.goBack();
            return;
        }
        if (currentTab != 0) {
            showTab(0);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("tab", currentTab);
    }

    @Override
    protected void onResume() {
        super.onResume();
        try { generateDueRecurring(); updateWidgetPrefs(); maybeNotifyReminders(); } catch (Exception ignored) { }
        requestListenerRebind();
        refreshOverview();
        refreshDetail();
        refreshLog();
        refreshStatus();
        refreshA11y();
        refreshScanStatus();
        refreshAutoLoginCard();
        if (currentTab == 3) triggerAutoLoginPolls();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShareIntent(intent);
    }

    @Override
    protected void onPause() {
        // v10: persist meal-card session cookies promptly so a process
        // kill does not lose the login state.
        try { CookieManager.getInstance().flush(); } catch (Exception ignored) { }
        super.onPause();
    }

    /** v27: after saving, bring the highlighted just-saved row into
     *  view instead of leaving it below the cover/budget/chart. */
    private void scrollToHighlight() {
        if (overviewScroll == null) return;
        overviewScroll.post(() -> {
            if (highlightRow == null || overviewScroll == null) return;
            int[] loc = new int[2];
            highlightRow.getLocationInWindow(loc);
            int[] sloc = new int[2];
            overviewScroll.getLocationInWindow(sloc);
            int target = overviewScroll.getScrollY() + (loc[1] - sloc[1]) - dp(72);
            overviewScroll.smoothScrollTo(0, Math.max(0, target));
        });
    }

    private void showTab(int idx) {
        boolean changed = idx != currentTab;
        currentTab = idx;
        for (int i = 0; i < 4; i++) {
            pages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
        }
        if (topTitle != null) {
            String[] titles = {bookName(currentBookId()), "明细", "导入账单", "学校饭卡"};
            topTitle.setText(titles[idx]);
        }
        // v17: home cover carries its own overlay icons, full-bleed.
        if (headerBar != null) headerBar.setVisibility(idx == 0 ? View.GONE : View.VISIBLE);
        if (changed && animationsEnabled()) {
            View page = pages[idx];
            page.setAlpha(0f);
            page.setTranslationX(dp(12));
            page.animate().alpha(1f).translationX(0f)
                    .setDuration(DesignTokens.PAGE_TRANSITION_MS).start();
        }
        if (fabBtn != null) {
            // Card page bottom bar needs the space; FAB hides there.
            fabBtn.setVisibility(idx == 3 ? View.GONE : View.VISIBLE);
        }
        if (idx != 3) {
            // Leaving the card page abandons a pending manual
            // verification, so a later valid session cannot mark the
            // saved credential verified by accident.
            pendingVerification = false;
            manualSubmitArmed = false;
        }
        if (idx == 0) refreshOverview();
        if (idx == 1) refreshDetail();
        if (idx == 2) { refreshLog(); refreshStatus(); refreshA11y(); refreshScanStatus(); }
        if (idx == 3) {
            // v20: entering the card page must NOT reset attempts or a
            // persisted stop (that reset is what walked into the
            // lockout). Only the fill-once flags re-arm.
            if (changed) {
                fillOnlyDone = false;
                captchaFilled = false;
            }
            syncAutoLoginStateFromStore();
            refreshAutoLoginCard();
            triggerAutoLoginPolls();
        }
    }

    /** Pending count rides on the FAB description + home banner (v16,
     *  bottom nav removed). */
    private void updatePendingBadge() {
        int n = 0;
        for (DbHelper.Tx t : db.list(null, 500)) {
            if (UiLogic.isPending(t.title)) n++;
        }
        if (fabBtn != null) {
            fabBtn.setContentDescription(n > 0
                    ? "记一笔，有 " + n + " 笔待填" : "记一笔");
        }
        if (topTitle != null && currentTab == 0) {
            topTitle.setText(bookName(currentBookId()));
        }
    }

    // ---------------- design helpers ----------------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable rounded(int fill, int strokeColor, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(Math.max(1, dp(1) / 2), strokeColor);
        return g;
    }

    /** Rounded background with a bounded ripple press feedback (v12). */
    private RippleDrawable rippleBg(int fill, int strokeColor, int radiusDp) {
        GradientDrawable content = rounded(fill, strokeColor, radiusDp);
        GradientDrawable mask = rounded(Color.WHITE, 0, radiusDp);
        // v37: white ripple on dark paper, primary tint on light.
        int ripple = darkMode ? Color.argb(46, 255, 255, 255)
                : Color.argb(46, Color.red(C_PRIMARY_TEXT),
                        Color.green(C_PRIMARY_TEXT), Color.blue(C_PRIMARY_TEXT));
        return new RippleDrawable(ColorStateList.valueOf(ripple), content, mask);
    }

    /** Light haptic for key moments only; respects the system toggle. */
    private void haptic(View v, int constant) {
        try {
            if (db != null && !settingBool("key_haptic", true)) return;
            if (Settings.System.getInt(getContentResolver(),
                    Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return;
            v.performHapticFeedback(constant);
        } catch (Exception ignored) { }
    }

    /** False when the user set animator duration scale to 0. */
    private boolean animationsEnabled() {
        try {
            return Settings.Global.getFloat(getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
        } catch (Exception e) {
            return true;
        }
    }

    private GradientDrawable roundedTop(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        float r = dp(radiusDp);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }
    private GradientDrawable oval(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        return g;
    }

    private TextView text(String s, int sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(DesignTokens.snapTypeSp(sizeSp)); // v37 7-tier scale
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLineSpacing(0, DesignTokens.LINE_HEIGHT);
        t.setFontFeatureSettings("tnum");
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(C_BORDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
        return v;
    }

    /** v37 「账本纸面」section: transparent on the page (no gray fill,
     *  no triple inset — text starts at the 16dp page margin), split
     *  from the next section by 28dp whitespace; hairlines come from
     *  divider() between rows. Fill whitelist: primary button /
     *  selected chip / input / dialog / danger banner / keypad / FAB.
     *  The old card() name is kept so every call site flips at once. */
    private LinearLayout section() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundColor(Color.TRANSPARENT);
        c.setElevation(0);
        c.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(DesignTokens.SECTION_GAP_DP);
        c.setLayoutParams(lp);
        return c;
    }

    private LinearLayout card() { return section(); }

    private TextView sectionTitle(String s) {
        // v37 eyebrow: 12sp muted, letter-spaced, medium — a ledger
        // column head, not a card title competing with content.
        TextView t = text(s, DesignTokens.SECTION_EYEBROW_SP, C_MUTED, true);
        t.setTextSize(DesignTokens.SECTION_EYEBROW_SP);
        t.setLetterSpacing(DesignTokens.SECTION_LETTER_SPACING);
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    private Button baseButton(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(DesignTokens.BUTTON_TEXT_SP);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        b.setMinHeight(dp(DesignTokens.BUTTON_MIN_DP));
        // v16: the platform Button default minWidth (88dp) is what blew
        // up every row in the v15 screenshots. Zero it everywhere.
        b.setMinWidth(0);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setFontFeatureSettings("tnum"); // v37 tabular figures on buttons too
        return b;
    }

    private Button primaryButton(String s) {
        Button b = baseButton(s);
        b.setTextColor(C_ON_PRIMARY);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setBackground(rippleBg(C_PRIMARY, 0, DesignTokens.SMALL_RADIUS_DP));
        return b;
    }

    private Button secondaryButton(String s) {
        Button b = baseButton(s);
        b.setTextColor(C_INK);
        b.setBackground(rippleBg(Color.TRANSPARENT, C_BORDER,
                DesignTokens.RADIUS_CONTROL_DP)); // v37 paper: outline, no fill
        return b;
    }

    /** Small blue text action (设置/说明), 48dp touch, no filled block. */
    private Button textButton(String s) {
        Button b = baseButton(s);
        b.setTextSize(13);
        b.setTextColor(C_PRIMARY_TEXT);
        b.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.SMALL_RADIUS_DP));
        b.setPadding(dp(8), dp(4), dp(8), dp(4));
        return b;
    }

    /** 48dp touch box with a 22dp Canvas line icon centred. */
    private FrameLayout iconTouch(int type, int color, String desc) {
        FrameLayout f = new FrameLayout(this);
        IconView iv = new IconView(this, type, color);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(24), dp(24));
        lp.gravity = Gravity.CENTER;
        f.addView(iv, lp);
        f.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_PILL_DP));
        f.setClickable(true);
        f.setFocusable(true);
        f.setContentDescription(desc);
        // v27: pure-icon buttons explain themselves: system tooltip on
        // long-press/hover plus a toast fallback, so 搜索/日历/报表 are
        // never guesswork.
        if (desc != null && !desc.isEmpty()) {
            f.setTooltipText(desc);
            f.setOnLongClickListener(v -> { toast(desc); return true; });
        }
        return f;
    }

    /** Icon with a tiny label under it (cover 搜索/日历/报表, v27):
     *  first-time users read the word, regulars see the icon. */
    private LinearLayout labeledIcon(int type, String label, String desc,
                                     Runnable onTap) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        View icon = iconTouch(type, Color.WHITE, desc);
        icon.setOnClickListener(v -> onTap.run());
        col.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(40)));
        TextView tv = text(label, 10, Color.WHITE, false);
        tv.setGravity(Gravity.CENTER);
        tv.setShadowLayer(4, 0, 1, Color.argb(150, 0, 0, 0));
        col.addView(tv, new LinearLayout.LayoutParams(dp(48), dp(16)));
        col.setContentDescription(desc);
        return col;
    }

    private Button dangerButton(String s) {
        Button b = baseButton(s);
        b.setTextColor(C_EXPENSE);
        b.setBackground(rippleBg(C_DANGER_BG, C_DANGER_BORDER, DesignTokens.RADIUS_CONTROL_DP));
        return b;
    }

    /** 48dp transparent icon button, 22dp glyph (v16 top bar / cover). */
    private Button iconButton(String glyph, String desc) {
        Button b = new Button(this);
        b.setText(glyph);
        b.setTextSize(DesignTokens.ICON_VISUAL_DP);
        b.setTextColor(C_PRIMARY_TEXT);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_PILL_DP));
        b.setContentDescription(desc);
        if (desc != null && !desc.isEmpty()) {
            b.setTooltipText(desc);
            b.setOnLongClickListener(v -> { toast(desc); return true; });
        }
        return b;
    }

    private Button chip(String s, boolean selected) {
        Button b = baseButton(s);
        b.setTextSize(13);
        // v16: 40dp visual height; containing rows pad to a 48dp touch
        // strip. Width wraps content (minWidth zeroed in baseButton).
        b.setMinHeight(dp(DesignTokens.CHIP_VISUAL_DP));
        b.setPadding(dp(12), dp(2), dp(12), dp(2));
        styleChip(b, selected);
        return b;
    }

    private void styleChip(Button b, boolean selected) {
        if (selected) {
            b.setTextColor(C_ON_PRIMARY);
            b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            b.setBackground(rippleBg(C_PRIMARY, 0, DesignTokens.RADIUS_CONTROL_DP));
        } else {
            b.setTextColor(C_MUTED);
            b.setTypeface(Typeface.DEFAULT);
            b.setBackground(rippleBg(Color.TRANSPARENT, C_BORDER,
                    DesignTokens.RADIUS_CONTROL_DP)); // v37 unselected chip: outline
        }
    }

    private EditText input(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        if (value != null) e.setText(value);
        e.setTextSize(15);
        e.setTextColor(C_INK);
        e.setHintTextColor(C_MUTED);
        e.setBackground(rounded(C_INPUT_BG, C_BORDER, DesignTokens.RADIUS_CONTROL_DP));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        e.setMinHeight(dp(DesignTokens.INPUT_MIN_DP));
        e.setFontFeatureSettings("tnum");
        e.setSingleLine(true);
        e.setOnFocusChangeListener((v, hasFocus) -> e.setBackground(
                rounded(C_INPUT_BG, hasFocus ? C_PRIMARY_TEXT : C_BORDER,
                        DesignTokens.RADIUS_CONTROL_DP)));
        return e;
    }

    private TextView fieldLabel(String s) {
        TextView t = text(s, 13, C_MUTED, false);
        t.setPadding(dp(2), dp(12), 0, dp(5));
        return t;
    }

    /** Horizontal proportion bar: filled fraction in color over a warm track. */
    private View bar(double fraction, int color) {
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(rounded(C_TRACK, 0, DesignTokens.RADIUS_PILL_DP));
        double f = Math.max(0, Math.min(1, fraction));
        View fill = new View(this);
        fill.setBackground(rounded(color, 0, DesignTokens.RADIUS_PILL_DP));
        track.addView(fill, new LinearLayout.LayoutParams(0, dp(6), (float) Math.max(f, 0.001)));
        View rest = new View(this);
        track.addView(rest, new LinearLayout.LayoutParams(0, dp(6), (float) Math.max(1 - f, 0.001)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        lp.topMargin = dp(6);
        track.setLayoutParams(lp);
        return track;
    }

    private int sourceColor(String source) {
        return DesignTokens.sourceColor(source, darkMode);
    }

    private int categoryColor(String category) {
        return DesignTokens.categoryColor(category,
                CategoryLogic.aggregateKey(category), darkMode, C_WARN);
    }

    /** Round category icon: single glyph on a tinted circle. */
    private TextView iconCircle(String category, int sizeDp) {
        int color = categoryColor(category);
        TextView t = text(CategoryLogic.iconChar(category), sizeDp >= 40 ? 16 : 14, color, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(oval(Color.argb(34, Color.red(color), Color.green(color), Color.blue(color))));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return t;
    }


    // ---- v25 shared components: new features use the same shapes as
    // the rest of the product (circle icon / summary card / list row /
    // empty state / form row / badge), no one-off layouts. ----

    /** Coloured circle with a 22dp line icon, as in drawer/todo rows. */
    private FrameLayout circleIcon(int iconType, int color) {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(Color.TRANSPARENT); // v37: glyph only, no tinted disc
        IconView iv = new IconView(this, iconType, color);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(DesignTokens.ROW_ICON_DP), dp(DesignTokens.ROW_ICON_DP));
        lp.gravity = Gravity.CENTER;
        f.addView(iv, lp);
        f.setLayoutParams(new LinearLayout.LayoutParams(
                dp(DesignTokens.ICON_CIRCLE_DP), dp(DesignTokens.ICON_CIRCLE_DP)));
        f.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return f;
    }

    /** Small status badge (已取消 / 3天后 / 待收), tinted pill. */
    private TextView badge(String label, int color) {
        TextView t = text(label, DesignTokens.AUX_SP, color, true);
        t.setSingleLine(true);
        t.setPadding(dp(8), dp(2), dp(8), dp(2));
        t.setBackground(rounded(Color.argb(34, Color.red(color),
                Color.green(color), Color.blue(color)), 0,
                DesignTokens.BADGE_RADIUS_DP));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    /** Drawer group label: 12sp muted, breathing room above. */
    private TextView groupLabel(String label) {
        TextView t = text(label, DesignTokens.SECTION_EYEBROW_SP, C_MUTED, true);
        t.setTextSize(DesignTokens.SECTION_EYEBROW_SP);
        t.setLetterSpacing(DesignTokens.SECTION_LETTER_SPACING);
        t.setPadding(0, dp(20), 0, dp(6));
        return t;
    }

    /** Summary card: small label, one big number, one quiet sub-line. */
    private LinearLayout summaryCard(String label, String amount,
                                     String sub, int amountColor) {
        LinearLayout c = card();
        c.addView(text(label, DesignTokens.SUB_TEXT_SP, C_MUTED, false));
        TextView big = text(amount, DesignTokens.SUMMARY_AMOUNT_SP, amountColor, true);
        big.setSingleLine(true); // v37: amounts never ellipsize
        big.setPadding(0, dp(2), 0, dp(2));
        c.addView(big);
        if (sub != null && !sub.isEmpty()) {
            c.addView(text(sub, DesignTokens.SUB_TEXT_SP, C_MUTED, false));
        }
        return c;
    }

    /** List row isomorphic with transaction rows: circle icon, title +
     *  sub on the left, amount/status on the right, optional chevron. */
    private LinearLayout listRow(int iconType, int color, String title,
                                 String sub, String right, int rightColor,
                                 boolean chevron, Runnable click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(DesignTokens.LIST_ROW_DP));
        row.setPadding(0, dp(6), 0, dp(6));
        row.addView(circleIcon(iconType, color));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, dp(8), 0);
        TextView mt = text(title, DesignTokens.ROW_TEXT_SP, C_INK, false);
        mt.setSingleLine(true);
        mt.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(mt);
        if (sub != null && !sub.isEmpty()) {
            TextView ms = text(sub, DesignTokens.SUB_TEXT_SP, C_MUTED, false);
            ms.setSingleLine(true);
            ms.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(ms);
        }
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (right != null && !right.isEmpty()) {
            TextView rt = text(right, DesignTokens.AMOUNT_SP, rightColor, true);
            rt.setSingleLine(true);
            rt.setGravity(Gravity.END);
            row.addView(rt);
        }
        // v37: no chevron furniture on paper rows (chevron param kept
        // for call-site compatibility).
        if (click != null) {
            row.setBackground(rippleBg(Color.TRANSPARENT, 0,
                    DesignTokens.RADIUS_CONTROL_DP));
            row.setClickable(true);
            row.setFocusable(true);
            row.setContentDescription(title);
            row.setOnClickListener(v -> {
                haptic(v, HapticFeedbackConstants.CLOCK_TICK);
                click.run();
            });
        }
        return row;
    }

    /** Inset divider aligned with row text (after the circle icon). */
    private View insetDivider() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        View spacer = new View(this);
        wrap.addView(spacer, new LinearLayout.LayoutParams(
                dp(DesignTokens.ICON_CIRCLE_DP + 12), 1));
        wrap.addView(divider(), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return wrap;
    }

    /** Empty state: quiet icon, one line of copy, one primary action. */
    private LinearLayout emptyCard(int iconType, int color, String title,
                                   String sub, String buttonText, Runnable action) {
        LinearLayout c = card();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(0, dp(24), 0, dp(24));
        c.addView(circleIcon(iconType, color));
        TextView t = text(title, DesignTokens.CARD_TITLE_SP, C_INK, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(12), 0, dp(4));
        c.addView(t);
        TextView s = text(sub, DesignTokens.SUB_TEXT_SP, C_MUTED, false);
        s.setGravity(Gravity.CENTER);
        s.setPadding(dp(8), 0, dp(8), dp(16));
        c.addView(s);
        if (buttonText != null && action != null) {
            Button b = primaryButton(buttonText);
            b.setOnClickListener(v -> action.run());
            c.addView(b, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(DesignTokens.BUTTON_HEIGHT_DP)));
        }
        return c;
    }

    /** Settings-style form row: label left, value field right. */
    private LinearLayout formRow(String label, View value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(DesignTokens.LIST_ROW_DP));
        row.setPadding(0, dp(4), 0, dp(4));
        TextView lab = text(label, DesignTokens.BODY_SP, C_INK, false);
        lab.setSingleLine(true);
        row.addView(lab, new LinearLayout.LayoutParams(dp(96),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(value, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    /** Wrap form rows in a card with hairline dividers (dialog body). */
    private ScrollView formScroll(LinearLayout rows) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(20), dp(10), dp(20), dp(6));
        LinearLayout c = card();
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getLayoutParams();
        lp.bottomMargin = 0;
        c.setLayoutParams(lp);
        // dialog surface is on the v37 fill whitelist
        c.setBackground(rounded(C_CARD, 0, DesignTokens.RADIUS_DIALOG_DP));
        c.setPadding(dp(16), dp(6), dp(16), dp(6));
        boolean firstRow = true;
        while (rows.getChildCount() > 0) {
            if (!firstRow) c.addView(divider());
            firstRow = false;
            c.addView(rows.getChildAt(0));
        }
        outer.addView(c);
        ScrollView sv = new ScrollView(this);
        sv.addView(outer);
        return sv;
    }

    private TextView emptyState(String s) {
        TextView t = text(s, 13, C_MUTED, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(22), 0, dp(22));
        t.setLineSpacing(0, 1.35f);
        return t;
    }

    // ---------------- transaction rows ----------------

    private static final SimpleDateFormat DF_FULL = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
    private static final SimpleDateFormat DF_MD = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);
    private static final SimpleDateFormat DF_HM = new SimpleDateFormat("HH:mm", Locale.CHINA);

    /** Reusable transaction-row views (v12: ListView convertView reuse). */
    private class TxRowViews {
        LinearLayout row;
        View bar;
        TextView icon;
        TextView title;
        TextView sub;
        TextView note;
        TextView amount;
    }

    private TxRowViews createTxRowViews() {
        TxRowViews h = new TxRowViews();
        h.row = new LinearLayout(this);
        h.row.setOrientation(LinearLayout.HORIZONTAL);
        h.row.setGravity(Gravity.CENTER_VERTICAL);
        h.row.setPadding(dp(2), dp(6), dp(2), dp(6));
        h.row.setMinimumHeight(dp(DesignTokens.LIST_ROW_DP));
        h.bar = new View(this);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(4), dp(44));
        barLp.rightMargin = dp(10);
        h.row.addView(h.bar, barLp);
        h.icon = iconCircle("", 36);
        h.row.addView(h.icon);
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(dp(11), 0, dp(8), 0);
        h.title = text("", 15, C_INK, false);
        h.title.setSingleLine(true);
        h.title.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(h.title);
        h.sub = text("", 12, C_MUTED, false);
        h.sub.setSingleLine(true);
        h.sub.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(h.sub);
        h.note = text("", 11, C_MUTED, false);
        h.note.setSingleLine(true);
        h.note.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(h.note);
        h.row.addView(mid, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        h.amount = text("", 15, C_EXPENSE, false);
        h.row.addView(h.amount);
        return h;
    }

    private void bindTxRow(TxRowViews h, DbHelper.Tx t, boolean showDate) {
        h.bar.setBackground(rounded(sourceColor(t.source), 0, DesignTokens.RADIUS_PILL_DP));
        int catColor = categoryColor(t.category);
        h.icon.setText(CategoryLogic.iconChar(t.category));
        h.icon.setTextColor(catColor);
        h.icon.setBackground(oval(Color.argb(22,
                Color.red(catColor), Color.green(catColor), Color.blue(catColor))));
        boolean pending = UiLogic.isPending(t.title);
        h.title.setText(t.title == null || t.title.isEmpty()
                ? "（无标题）" : (pending ? "⚠ " + t.title : t.title));
        h.title.setTextColor(pending ? C_WARN : C_INK);
        StringBuilder sub = new StringBuilder();
        sub.append(t.source);
        if (t.category != null && !t.category.isEmpty()) {
            sub.append(" · ").append(t.category);
        }
        sub.append(" · ").append((showDate ? DF_MD : DF_HM).format(new Date(t.ts)));
        try {
            if (db != null && settingBool("list_show_account", false) && t.accountId > 0)
                sub.append(" · ").append(accountName(t.accountId));
            if (db != null && t.tags != null && !t.tags.isEmpty())
                sub.append(" · #").append(t.tags.replace(",", " #"));
        } catch (Exception ignored) { }
        h.sub.setText(sub.toString());
        String noteText = t.note == null ? "" : t.note.trim();
        boolean provenanceOnly = noteText.startsWith("通知原文")
                || noteText.startsWith("无障碍识别")
                || noteText.startsWith("银行卡动账");
        if (!noteText.isEmpty() && !provenanceOnly) {
            h.note.setText(noteText);
            h.note.setVisibility(View.VISIBLE);
        } else {
            h.note.setVisibility(View.GONE);
        }
        boolean in = DbHelper.DIR_IN.equals(t.direction);
        h.amount.setText((in ? "+" : "-") + DbHelper.fmt(t.amountCents));
        h.amount.setTextColor(in ? C_INCOME : C_EXPENSE);
        h.row.setContentDescription(
                (t.title == null ? "" : t.title) + "，" + t.source + "，"
                        + (in ? "收入" : "支出") + DbHelper.fmt(t.amountCents));
    }

    /** One transaction row. showDate: overview shows MM-dd, detail HH:mm. */
    private LinearLayout buildTxRow(DbHelper.Tx t, boolean showDate) {
        TxRowViews h = createTxRowViews();
        bindTxRow(h, t, showDate);
        h.row.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
        h.row.setClickable(true);
        h.row.setFocusable(true);
        return h.row;
    }

    // ---------------- 总览 ----------------

    private View buildOverviewPage() {
        // v18: cover scrolls away, black sticky bar (menu + month +
        // calendar/report) fades in once the cover is mostly gone.
        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackgroundColor(C_BG);
        ScrollView sv = new ScrollView(this);
        overviewScroll = sv;
        sv.setFillViewport(true);
        sv.setBackgroundColor(C_BG);
        overviewBox = new LinearLayout(this);
        overviewBox.setOrientation(LinearLayout.VERTICAL);
        overviewBox.setPadding(0, 0, 0, dp(DesignTokens.FAB_CLEARANCE_DP));
        sv.addView(overviewBox);
        wrap.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout sticky = new LinearLayout(this);
        homeStickyBar = sticky;
        sticky.setOrientation(LinearLayout.HORIZONTAL);
        sticky.setGravity(Gravity.CENTER_VERTICAL);
        sticky.setBackgroundColor(C_BG);
        sticky.setPadding(dp(6), 0, dp(6), 0);
        sticky.setElevation(dp(4));
        View mBtn = iconTouch(IconView.MENU, Color.WHITE, "菜单");
        mBtn.setOnClickListener(v -> showDrawer());
        sticky.addView(mBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        homeStickyTitle = text("", 17, C_INK, true);
        homeStickyTitle.setSingleLine(true);
        homeStickyTitle.setEllipsize(TextUtils.TruncateAt.END);
        homeStickyTitle.setGravity(Gravity.CENTER);
        sticky.addView(homeStickyTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        View cBtn = iconTouch(IconView.CALENDAR, Color.WHITE, "日历");
        cBtn.setOnClickListener(v -> showCalendarPage());
        sticky.addView(cBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        View rBtn = iconTouch(IconView.REPORT, Color.WHITE, "报表");
        rBtn.setOnClickListener(v -> showReportPage());
        sticky.addView(rBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        sticky.setVisibility(View.GONE);
        FrameLayout.LayoutParams stickyLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        stickyLp.gravity = Gravity.TOP;
        wrap.addView(sticky, stickyLp);
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            boolean show = y > dp(DesignTokens.COVER_HEIGHT_DP - 64);
            if (homeStickyBar != null)
                homeStickyBar.setVisibility(show ? View.VISIBLE : View.GONE);
        });
        return wrap;
    }

    private void refreshOverview() { refreshOverviewReplica(); }
    private void refreshOverviewLegacy() {
        if (overviewBox == null) return;
        overviewBox.removeAllViews();
        StatsLogic.Stats st = StatsLogic.compute(db.listThisMonthEntries(), DbHelper.monthStartTs());
        Calendar now = Calendar.getInstance();
        String monthLabel = now.get(Calendar.YEAR) + "年" + (now.get(Calendar.MONTH) + 1) + "月";
        long balance = st.totalIn - st.totalOut;

        // hero: month + balance
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(rounded(C_HERO, 0, DesignTokens.RADIUS_DIALOG_DP));
        hero.setElevation(dp(2));
        hero.setPadding(dp(20), dp(16), dp(20), dp(16));
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        heroLp.bottomMargin = dp(12);
        hero.setLayoutParams(heroLp);
        hero.addView(text(monthLabel + " · 本月结余", 13, C_HERO_LABEL, false));
        TextView bal = text((balance < 0 ? "-" : "") + DbHelper.fmt(Math.abs(balance)), 34, balance < 0 ? DesignTokens.HERO_NEGATIVE : Color.WHITE, true);
        bal.setSingleLine(true);
        bal.setContentDescription(monthLabel + "本月结余 " + DbHelper.fmt(balance));
        bal.setPadding(0, dp(4), 0, dp(2));
        hero.addView(bal);
        String heroSub = "收入 " + DbHelper.fmt(st.totalIn) + "    支出 " + DbHelper.fmt(st.totalOut);
        if (st.recharge > 0) heroSub += "\n本月饭卡充值 " + DbHelper.fmt(st.recharge) + "（不计入收支）";
        if (st.internal > 0) heroSub += "\n内部转账 " + DbHelper.fmt(st.internal) + "（不计入收支）";
        TextView heroSubTv = text(heroSub, 13, C_HERO_SUB, false);
        heroSubTv.setLineSpacing(0, 1.35f);
        hero.addView(heroSubTv);
        overviewBox.addView(hero);

        // v12: pending counterparty queue is the main manual workflow
        // (auto-capture records amount first) — surface it up top with a
        // one-tap jump into the oldest pending entry.
        java.util.List<DbHelper.Tx> pendingList = new java.util.ArrayList<>();
        for (DbHelper.Tx t : db.list(null, 500)) {
            if (UiLogic.isPending(t.title)) pendingList.add(t);
        }
        if (!pendingList.isEmpty()) {
            final DbHelper.Tx firstPending = pendingList.get(pendingList.size() - 1);
            LinearLayout banner = new LinearLayout(this);
            banner.setOrientation(LinearLayout.HORIZONTAL);
            banner.setGravity(Gravity.CENTER_VERTICAL);
            banner.setBackground(rippleBg(C_DANGER_BG, C_DANGER_BORDER, DesignTokens.RADIUS_DIALOG_DP)); // danger banner: fill whitelist
            banner.setPadding(dp(16), dp(12), dp(76), dp(12)); // v16 FAB clearance
            banner.setMinimumHeight(dp(DesignTokens.TOUCH_MIN_DP));
            banner.setClickable(true);
            banner.setFocusable(true);
            banner.setContentDescription("有 " + pendingList.size()
                    + " 笔待填收款方或付款方，点此逐笔补全");
            LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bannerLp.bottomMargin = dp(12);
            banner.setLayoutParams(bannerLp);
            banner.addView(text("⚠ " + pendingList.size()
                            + " 笔待填收款方/付款方", 15, C_WARN, true),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            banner.addView(text("去补全 ›", 14, C_WARN, true));
            banner.setOnClickListener(v -> showTxDialog(firstPending));
            overviewBox.addView(banner);
        }

        // income / expense twin cards
        LinearLayout twin = new LinearLayout(this);
        twin.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams twinLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        twinLp.bottomMargin = dp(12);
        twin.setLayoutParams(twinLp);
        twin.addView(summaryCard("本月收入", st.totalIn, C_INCOME, true));
        View gap = new View(this);
        twin.addView(gap, new LinearLayout.LayoutParams(dp(12), 1));
        twin.addView(summaryCard("本月支出", st.totalOut, C_EXPENSE, false));
        overviewBox.addView(twin);

        // per-source breakdown with expense-share bars
        LinearLayout srcCard = card();
        srcCard.addView(sectionTitle("按来源"));
        boolean anySource = false;
        for (String s : SOURCES) {
            long[] pair = st.bySource.get(s);
            long out = pair == null ? 0 : pair[0];
            long in = pair == null ? 0 : pair[1];
            if (out == 0 && in == 0) continue;
            anySource = true;
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(0, dp(7), 0, 0);
            View dot = new View(this);
            dot.setBackground(oval(sourceColor(s)));
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(10), dp(10));
            dotLp.rightMargin = dp(9);
            line.addView(dot, dotLp);
            line.addView(text(s, 15, C_INK, true),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            int sharePct = st.totalOut > 0 ? (int) Math.round(out * 100.0 / st.totalOut) : 0;
            TextView amt = text("支 " + DbHelper.fmt(out) + " (" + sharePct + "%) · 收 "
                    + DbHelper.fmt(in), 13, C_MUTED, false);
            amt.setSingleLine(true);
            line.addView(amt);
            srcCard.addView(line);
            srcCard.addView(bar(st.totalOut > 0 ? (double) out / st.totalOut : 0, sourceColor(s)));
        }
        if (!anySource) srcCard.addView(emptyState("本月还没有收支记录。\n付款后会自动记上，也可以点右上角「+ 记一笔」。"));
        overviewBox.addView(srcCard);

        // expense category ranking （一级）
        LinearLayout catCard = card();
        catCard.addView(sectionTitle("本月支出分类"));
        if (st.outByCategory.isEmpty()) {
            catCard.addView(emptyState("本月还没有支出，分类排行会在这里出现。"));
        } else {
            for (Map.Entry<String, Long> e : st.outByCategory.entrySet()) {
                LinearLayout line = new LinearLayout(this);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(0, dp(7), 0, 0);
                line.addView(iconCircle(e.getKey(), 34));
                TextView name = text(e.getKey(), 15, C_INK, false);
                name.setPadding(dp(10), 0, 0, 0);
                line.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                double pct = st.totalOut > 0 ? e.getValue() * 100.0 / st.totalOut : 0;
                line.addView(text(DbHelper.fmt(e.getValue()) + "  " + String.format(Locale.CHINA, "%.0f%%", pct),
                        14, C_INK, true));
                final String catName = e.getKey();
                line.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
                line.setClickable(true);
                line.setFocusable(true);
                line.setMinimumHeight(dp(DesignTokens.TOUCH_MIN_DP));
                line.setContentDescription(catName + "，点此在明细中查看");
                line.setOnClickListener(v -> {
                    if (detailSearch != null) detailSearch.setText(catName);
                    showTab(1);
                });
                catCard.addView(line);
                catCard.addView(bar(st.totalOut > 0 ? (double) e.getValue() / st.totalOut : 0,
                        categoryColor(e.getKey())));
            }
        }
        overviewBox.addView(catCard);

        // recent records
        LinearLayout recentCard = card();
        recentCard.addView(sectionTitle("最近记录"));
        List<DbHelper.Tx> recent = db.list(null, 15);
        if (recent.isEmpty()) {
            recentCard.addView(emptyState("还没有任何记录。\n开启通知使用权后，微信/支付宝付款和收款到账会自动记到这里；\n饭卡在「饭卡」页抓取，历史账单在「导入」页导入。"));
        } else {
            for (int i = 0; i < recent.size(); i++) {
                final DbHelper.Tx t = recent.get(i);
                LinearLayout row = buildTxRow(t, true);
                row.setOnClickListener(v -> showTxDetailCard(t));
                recentCard.addView(row);
                if (i < recent.size() - 1) recentCard.addView(divider());
            }
            TextView hint = text("点任意一条可编辑 · 全部记录在「明细」页 ›", 12, C_PRIMARY_TEXT, false);
            hint.setPadding(dp(4), dp(10), dp(4), dp(6));
            hint.setMinHeight(dp(DesignTokens.TOUCH_MIN_DP));
            hint.setGravity(Gravity.CENTER_VERTICAL);
            hint.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            hint.setClickable(true);
            hint.setFocusable(true);
            hint.setOnClickListener(v -> showTab(1));
            recentCard.addView(hint);
        }
        overviewBox.addView(recentCard);
    }

    private LinearLayout summaryCard(String label, long cents, int color, boolean left) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundColor(Color.TRANSPARENT); // v37 paper summary
        c.setElevation(0);
        c.setPadding(0, dp(4), 0, dp(4));
        c.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView l = text((left ? "↓ " : "↑ ") + label, 13, color, true);
        c.addView(l);
        TextView v = text(DbHelper.fmt(cents), 22, C_INK, true);
        v.setPadding(0, dp(4), 0, 0);
        c.addView(v);
        return c;
    }

    // ---------------- 明细 ----------------

    private static class DateHeader {
        String label;
        String summary;
    }

    private View buildDetailPage() {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(16), dp(8), dp(16), dp(8));

        detailSearch = input("搜索商户 / 分类 / 来源 / 备注", null);
        detailSearch.setInputType(InputType.TYPE_CLASS_TEXT);
        detailSearch.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        detailSearch.setContentDescription("搜索记录");
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(DesignTokens.SEARCH_HEIGHT_DP));
        searchLp.bottomMargin = dp(8);
        detailSearch.setLayoutParams(searchLp);
        detailSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            public void onTextChanged(CharSequence c, int a, int b, int d) { }
            public void afterTextChanged(Editable e) { refreshDetail(); }
        });
        ll.addView(detailSearch);

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        filterBtns = new Button[FILTERS.length];
        for (int i = 0; i < FILTERS.length; i++) {
            final String f = FILTERS[i];
            Button b = chip(f, i == 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(DesignTokens.CHIP_VISUAL_DP));
            lp.rightMargin = dp(8);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> { detailFilter = f; refreshDetail(); });
            chipRow.addView(b);
            filterBtns[i] = b;
        }
        chipRow.setPadding(0, dp(8), 0, dp(8)); // 32 visual + 16 = 48 touch strip
        chipScroll.addView(chipRow);
        ll.addView(chipScroll);

        LinearLayout dirRow = new LinearLayout(this);
        dirRow.setOrientation(LinearLayout.HORIZONTAL);
        dirRow.setGravity(Gravity.CENTER_VERTICAL);
        dirRow.setPadding(0, dp(8), 0, dp(8));
        dirFilterBtns = new Button[DIR_FILTERS.length];
        String[] dirLabels = {"全部方向", "支出", "收入"};
        for (int i = 0; i < DIR_FILTERS.length; i++) {
            final String f = DIR_FILTERS[i];
            Button b = chip(dirLabels[i], i == 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(DesignTokens.CHIP_VISUAL_DP));
            lp.rightMargin = dp(8);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> { detailDirFilter = f; refreshDetail(); });
            dirRow.addView(b);
            dirFilterBtns[i] = b;
        }
        pendingChip = chip("⚠ 待填", false);
        LinearLayout.LayoutParams pendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(DesignTokens.CHIP_VISUAL_DP));
        pendLp.rightMargin = dp(8);
        pendingChip.setLayoutParams(pendLp);
        pendingChip.setContentDescription("只看待填收款方或付款方的记录");
        pendingChip.setOnClickListener(v -> { pendingOnly = !pendingOnly; refreshDetail(); });
        dirRow.addView(pendingChip);
        detailCount = text("", 12, C_MUTED, false);
        detailCount.setGravity(Gravity.END);
        dirRow.addView(detailCount, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ll.addView(dirRow);

        detailList = new ListView(this);
        detailList.setDividerHeight(0);
        detailList.setPadding(0, 0, 0, dp(DesignTokens.FAB_CLEARANCE_DP));
        detailList.setClipToPadding(false);
        detailList.setBackgroundColor(C_BG);
        detailAdapter = new DetailAdapter();
        detailList.setAdapter(detailAdapter);
        detailEmpty = emptyState("没有符合条件的记录。");
        detailEmpty.setVisibility(View.GONE);
        ll.addView(detailEmpty);
        detailList.setEmptyView(detailEmpty);
        ll.addView(detailList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return ll;
    }

    private void refreshDetail() {
        if (detailList == null) return;
        for (int i = 0; i < FILTERS.length; i++) styleChip(filterBtns[i], FILTERS[i].equals(detailFilter));
        for (int i = 0; i < DIR_FILTERS.length; i++) styleChip(dirFilterBtns[i], DIR_FILTERS[i].equals(detailDirFilter));
        if (pendingChip != null) styleChip(pendingChip, pendingOnly);
        String query = detailSearch == null ? "" : detailSearch.getText().toString();
        List<DbHelper.Tx> allRows = db.list(detailFilter, detailDirFilter, 500);
        List<DbHelper.Tx> rows = new ArrayList<>();
        for (DbHelper.Tx t : allRows) {
            if (pendingOnly && !UiLogic.isPending(t.title)) continue;
            if (!UiLogic.matchesSearch(t.title, t.category, t.source, t.note, query)) continue;
            rows.add(t);
        }
        detailCount.setText(allRows.size() >= 500
                ? "最近500笔内 " + rows.size() + " 笔" : "共 " + rows.size() + " 笔");
        if (detailEmpty != null) {
            if (pendingOnly && query.trim().isEmpty()) {
                detailEmpty.setText("待填已处理完 ✓\n没有待填收款方/付款方的记录了。");
            } else if (!query.trim().isEmpty()) {
                detailEmpty.setText("没有搜到「" + query.trim() + "」相关记录。\n换个关键词，或清空搜索框看全部。");
            } else {
                detailEmpty.setText("没有符合条件的记录。\n换个筛选试试，或点右上角「+ 记一笔」手动添加。");
            }
        }
        updatePendingBadge();
        detailItems.clear();
        // group by calendar day, newest first (rows already ts DESC)
        String curDay = null;
        DateHeader curHeader = null;
        long dayOut = 0, dayIn = 0;
        List<DateHeader> headers = new ArrayList<>();
        for (DbHelper.Tx t : rows) {
            String day = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(t.ts));
            if (!day.equals(curDay)) {
                curDay = day;
                curHeader = new DateHeader();
                curHeader.label = dayLabel(t.ts);
                detailItems.add(curHeader);
                headers.add(curHeader);
                dayOut = 0;
                dayIn = 0;
                curHeader.summary = "";
            }
            detailItems.add(t);
            if (!CategoryLogic.isExcludedFromStats(t.category)) {
                if (DbHelper.DIR_IN.equals(t.direction)) dayIn += t.amountCents;
                else dayOut += t.amountCents;
            }
            curHeader.summary = "支 " + DbHelper.fmt(dayOut) + " · 收 " + DbHelper.fmt(dayIn);
        }
        detailAdapter.notifyDataSetChanged();
    }

    private String dayLabel(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        Calendar today = Calendar.getInstance();
        Calendar yday = Calendar.getInstance();
        yday.add(Calendar.DAY_OF_MONTH, -1);
        String md = (c.get(Calendar.MONTH) + 1) + "月" + c.get(Calendar.DAY_OF_MONTH) + "日";
        if (sameDay(c, today)) return "今天 · " + md;
        if (sameDay(c, yday)) return "昨天 · " + md;
        String[] weeks = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        String y = c.get(Calendar.YEAR) == today.get(Calendar.YEAR) ? "" : c.get(Calendar.YEAR) + "年";
        return y + md + " " + weeks[c.get(Calendar.DAY_OF_WEEK) - 1];
    }

    private boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    private class DetailAdapter extends BaseAdapter {
        public int getCount() { return detailItems.size(); }
        public Object getItem(int p) { return detailItems.get(p); }
        public long getItemId(int p) {
            Object o = detailItems.get(p);
            return o instanceof DbHelper.Tx ? ((DbHelper.Tx) o).id : -p - 1;
        }
        public int getViewTypeCount() { return 2; }
        public int getItemViewType(int p) { return detailItems.get(p) instanceof DateHeader ? 0 : 1; }
        public boolean isEnabled(int p) { return detailItems.get(p) instanceof DbHelper.Tx; }

        public View getView(int p, View convertView, ViewGroup parent) {
            Object o = detailItems.get(p);
            if (o instanceof DateHeader) {
                DateHeader h = (DateHeader) o;
                LinearLayout row;
                TextView label, summary;
                if (convertView instanceof LinearLayout
                        && convertView.getTag() instanceof TextView[]) {
                    row = (LinearLayout) convertView;
                    TextView[] tvs = (TextView[]) convertView.getTag();
                    label = tvs[0];
                    summary = tvs[1];
                } else {
                    row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, dp(20), 0, dp(6));
                    label = text("", 12, C_MUTED, true);
                    label.setTextSize(12);
                    label.setLetterSpacing(DesignTokens.SECTION_LETTER_SPACING);
                    summary = text("", 13, C_MUTED, false);
                    row.addView(label, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                    row.addView(summary);
                    row.setTag(new TextView[]{label, summary});
                    row.setLayoutParams(new AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                label.setText(h.label);
                summary.setText(h.summary);
                return row;
            }
            final DbHelper.Tx t = (DbHelper.Tx) o;
            LinearLayout wrap;
            TxRowViews holder;
            if (convertView instanceof LinearLayout
                    && convertView.getTag() instanceof TxRowViews) {
                wrap = (LinearLayout) convertView;
                holder = (TxRowViews) convertView.getTag();
            } else {
                LinearLayout cardRow = new LinearLayout(MainActivity.this);
                cardRow.setOrientation(LinearLayout.VERTICAL);
                // v37: hairline row on paper, not a filled card per tx
                cardRow.setBackground(rippleBg(Color.TRANSPARENT, 0,
                        DesignTokens.RADIUS_CONTROL_DP));
                cardRow.setPadding(0, dp(2), 0, dp(2));
                cardRow.setClickable(true);
                cardRow.setFocusable(true);
                holder = createTxRowViews();
                cardRow.addView(holder.row);
                wrap = new LinearLayout(MainActivity.this);
                wrap.setOrientation(LinearLayout.VERTICAL);
                wrap.addView(cardRow);
                wrap.addView(divider());
                wrap.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                wrap.setTag(holder);
                // keep a handle to the clickable card for rebinding
                holder.row.setTag(cardRow);
            }
            bindTxRow(holder, t, false);
            LinearLayout cardRow = (LinearLayout) holder.row.getTag();
            cardRow.setOnClickListener(v -> showTxDetailCard(t));
            cardRow.setOnLongClickListener(v -> {
                haptic(v, HapticFeedbackConstants.LONG_PRESS);
                confirmDelete(t);
                return true;
            });
            return wrap;
        }
    }

    private void showUndoBar(String msg, Runnable undo) {
        if (undoBar != null) pageHost.removeView(undoBar);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(rounded(C_CARD, C_BORDER, DesignTokens.RADIUS_DIALOG_DP)); // floating bar: dialog whitelist
        bar.setPadding(dp(16), dp(6), dp(8), dp(6));
        bar.setElevation(dp(6));
        TextView tv = text(msg, 14, C_INK, false);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(tv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button undoBtn = textButton("撤销");
        undoBtn.setMinimumHeight(dp(48));
        undoBtn.setOnClickListener(v -> {
            pageHost.removeView(bar); undoBar = null; undo.run();
        });
        bar.addView(undoBtn);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        lp.setMargins(dp(16), 0, dp(16), dp(96));
        undoBar = bar;
        pageHost.addView(bar, lp);
        new android.os.Handler(android.os.Looper.getMainLooper())
                .postDelayed(() -> {
                    if (undoBar == bar) { pageHost.removeView(bar); undoBar = null; }
                }, UsabilityLogic.UNDO_WINDOW_MS);
    }
    private void confirmDelete(DbHelper.Tx t) {
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("删除这条记录？")
                .setMessage(t.title + "\n" + DF_FULL.format(new Date(t.ts)) + "  "
                        + (DbHelper.DIR_IN.equals(t.direction) ? "+" : "-") + DbHelper.fmt(t.amountCents))
                .setPositiveButton("删除", (d, w) -> {
                    DbHelper.Tx backup = copyTx(t);
                    backup.ts = t.ts;
                    long deletedAt = System.currentTimeMillis();
                    db.delete(t.id); closeOverlay();
                    refreshDetail(); refreshOverview();
                    showUndoBar("已删除 " + (t.title == null ? "" : t.title), () -> {
                        if (UsabilityLogic.undoStillValid(deletedAt,
                                System.currentTimeMillis())) {
                            insertTxFull(backup);
                            refreshDetail(); refreshOverview();
                            toast("已恢复");
                        }
                    });
                })
                .setNegativeButton("取消", null)
                .create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(C_EXPENSE);
    }

    // ---------------- 编辑 / 手动记一笔 ----------------

    /**
     * Unified add/edit dialog. existing==null -> manual entry.
     * Amount prominent, direction segmented control, grouped two-level
     * category picker, source chips, all fields editable, delete in danger
     * color. Switching direction resets an incompatible category.
     */
    private java.util.List<String> recentCategoryHistory(boolean income) {
        return UiLogic.splitRecent(getSharedPreferences("ui", MODE_PRIVATE)
                .getString(income ? "recent_cat_in" : "recent_cat_out", ""));
    }

    private void recordRecentCategory(boolean income, String category) {
        java.util.List<String> updated = UiLogic.pushRecent(
                recentCategoryHistory(income), category, 12);
        getSharedPreferences("ui", MODE_PRIVATE).edit()
                .putString(income ? "recent_cat_in" : "recent_cat_out",
                        UiLogic.joinRecent(updated))
                .apply();
    }

    // ---------------- v19 全屏记账页（按详细录屏复刻） ----------------
    private static final int EP_BG = DesignTokens.ENTRY_BG;
    private static final int EP_CARD = DesignTokens.ENTRY_CARD;
    private static final int EP_KEY = DesignTokens.ENTRY_KEY;
    private static final int EP_BLUE = DesignTokens.ENTRY_BLUE;
    private static final int EP_PINK = DesignTokens.ENTRY_PINK;
    private static final int EP_GRAY = DesignTokens.ENTRY_GRAY;
    private static final int EP_ICON_GRAY = DesignTokens.ENTRY_ICON_GRAY;
    private static final int EP_SEL_BG = DesignTokens.ENTRY_SEL_BG;

    private class EntryState {
        boolean isNew;
        boolean wasPending;
        DbHelper.Tx t;
        boolean income;
        String category = "";
        String expr = "";
        String note = "";
        String title = "";
        String tags = "";
        String source = DbHelper.SRC_MANUAL;
        String txType = "支出";
        String image = "";
        long ts;
        long bookId = 1;
        long accountId = 0;
        int flags = 0;
        int reimburseStatus = 0;
        long discountCents = 0;
        String expandedGroup = null;
        int gridScrollY = 0;
        FrameLayout root;
        int subpage = 0; // 0 main 1 category manage 2 keyboard settings 3 add category
        boolean manageIncome = false;
        String manageExpanded = null;
        boolean addIncome = false;
        String addParent = null; // null = add 一级
        String addIcon = "other";
        String addIconGroup = "日常";
        Button addSaveBtn;
        String addIconQuery = "";
        String addName = "";
        boolean addBatch = false;
        boolean returnToCalendar = false; // v34: opened from calendar day
        long presetDayStart = 0;          // v34: selected calendar day
    }

    private int iconTypeForKey(String key) {
        if (key == null) return IconView.OTHER;
        switch (key) {
            case "meal": return IconView.MEAL;
            case "drink": return IconView.DRINK;
            case "snack": return IconView.SNACK;
            case "takeout": return IconView.TAKEOUT;
            case "clothes": return IconView.CLOTHES;
            case "car": return IconView.CAR;
            case "bus": return IconView.BUS;
            case "bike": return IconView.BIKE;
            case "plane": case "travel": return IconView.PLANE;
            case "fuel": return IconView.FUEL;
            case "pet": return IconView.PET;
            case "phone": return IconView.PHONE;
            case "wifi": return IconView.WIFI;
            case "study": return IconView.BOOK;
            case "daily": return IconView.DAILY;
            case "parcel": return IconView.PARCEL;
            case "tool": return IconView.TOOL;
            case "beauty": return IconView.BEAUTY;
            case "medical": return IconView.MEDICAL;
            case "redpacket": return IconView.REDPACKET;
            case "game": return IconView.GAME;
            case "film": return IconView.FILM;
            case "gift": return IconView.GIFT;
            case "digital": return IconView.DIGITAL;
            case "sport": return IconView.SPORT;
            case "utility": return IconView.UTILITY;
            case "shower": return IconView.SHOWER;
            case "haircut": return IconView.HAIRCUT;
            case "finance": return IconView.FINANCE;
            case "shield": return IconView.SHIELD;
            case "transfer": return IconView.TRANSFER;
            case "card": return IconView.CARD;
            case "salary": return IconView.SALARY;
            case "wallet": return IconView.WALLET;
            case "award": return IconView.AWARD;
            case "refund": return IconView.REFUND;
            case "member": return IconView.MEMBER;
            case "water": return IconView.DRINK;
            case "laundry": return IconView.SHOWER;
            case "print": return IconView.BOOK;
            case "home": return IconView.UTILITY;
            case "family": return IconView.GIFT;
            case "work": return IconView.DIGITAL;
            case "donate": return IconView.GIFT;
            case "grocery": return IconView.MEAL;
            case "date": return IconView.GIFT;
            case "tag": return IconView.TAG;
            case "flag": return IconView.FLAG;
            default: return IconView.OTHER;
        }
    }

    private String customCatsText(boolean income) {
        return setting(income ? EntryPageLogic.KEY_CUSTOM_IN : EntryPageLogic.KEY_CUSTOM_OUT, "");
    }
    private String catOrderText(boolean income) {
        return setting(income ? EntryPageLogic.KEY_ORDER_IN : EntryPageLogic.KEY_ORDER_OUT, "");
    }
    private Map<String, String> catAliases(boolean income) {
        return EntryPageLogic.parseAliases(
                setting(income ? EntryPageLogic.KEY_ALIAS_IN : EntryPageLogic.KEY_ALIAS_OUT, ""));
    }
    private List<EntryPageLogic.Group> entryGroups(boolean income) {
        return EntryPageLogic.displayGroups(income, customCatsText(income), catOrderText(income));
    }
    private String groupLabel(boolean income, EntryPageLogic.Group gr) {
        return EntryPageLogic.aliasOf(catAliases(income), gr.name);
    }
    private String subLabel(boolean income, EntryPageLogic.Sub sub) {
        return EntryPageLogic.subDisplayName(catAliases(income), sub.stored, sub.name);
    }

    private void showTxDialog(DbHelper.Tx existing) {
        final EntryState st = new EntryState();
        st.isNew = existing == null;
        st.t = st.isNew ? new DbHelper.Tx() : db.getById(existing.id);
        if (st.t == null) return;
        if (st.isNew) {
            st.t.source = DbHelper.SRC_MANUAL;
            st.t.direction = DbHelper.DIR_OUT;
            st.t.title = "";
            st.t.ts = entryPresetDayStart > 0
                    ? CalendarLogic.presetEntryTs(entryPresetDayStart,
                            System.currentTimeMillis())
                    : System.currentTimeMillis();
            st.returnToCalendar = entryPresetDayStart > 0;
            st.presetDayStart = entryPresetDayStart;
            entryPresetDayStart = 0;
            st.t.note = "";
            st.t.amountCents = 0;
            st.t.bookId = currentBookId() == 0 ? 1 : currentBookId();
            List<String> recent = UiLogic.recentCategories(
                    recentCategoryHistory(false), CategoryLogic.expenseCategories(), 1);
            st.category = recent.isEmpty() ? "餐饮-午餐" : recent.get(0);
            st.image = pendingImagePath == null ? "" : pendingImagePath;
        } else {
            st.category = st.t.category == null || st.t.category.isEmpty()
                    ? (DbHelper.DIR_IN.equals(st.t.direction)
                            ? CategoryLogic.DEFAULT_INCOME : "餐饮-午餐")
                    : st.t.category;
            st.image = st.t.imagePath == null ? "" : st.t.imagePath;
            st.expr = EntryPageLogic.exprForCents(st.t.amountCents);
        }
        st.wasPending = !st.isNew && UiLogic.isPending(st.t.title);
        st.income = DbHelper.DIR_IN.equals(st.t.direction);
        st.note = st.t.note == null ? "" : st.t.note;
        // provenance notes are not user remarks; keep them out of the remark field
        if (st.note.startsWith("通知原文") || st.note.startsWith("无障碍识别")
                || st.note.startsWith("银行卡动账")) st.note = "";
        st.title = st.t.title == null ? "" : st.t.title;
        st.tags = st.t.tags == null ? "" : st.t.tags;
        st.source = st.t.source == null ? DbHelper.SRC_MANUAL : st.t.source;
        st.txType = st.t.txType == null || st.t.txType.isEmpty() ? st.t.direction : st.t.txType;
        st.ts = st.t.ts;
        st.bookId = st.t.bookId <= 0 ? 1 : st.t.bookId;
        st.accountId = st.t.accountId;
        st.flags = st.t.flags;
        st.reimburseStatus = st.t.reimburseStatus;
        EntryPageLogic.Group selGroup = EntryPageLogic.groupForStored(
                entryGroups(st.income), st.category);
        if (selGroup != null && selGroup.hasSubs()) st.expandedGroup = selGroup.name;

        closeOverlay();
        lastEntryState = st;
        st.root = new FrameLayout(this);
        st.root.setBackgroundColor(EP_BG);
        overlayView = st.root;
        pageHost.addView(st.root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (fabBtn != null) fabBtn.setVisibility(View.GONE);
        overlayBackHandler = () -> {
            if (st.subpage != 0) renderEntryMain(st);
            else closeEntry(st);
        };
        renderEntryMain(st);
        if (animationsEnabled()) { // v37 entry enter: rise + fade 240ms
            st.root.setAlpha(0f);
            st.root.setTranslationY(dp(24));
            st.root.animate().alpha(1f).translationY(0f)
                    .setDuration(DesignTokens.ENTRY_ENTER_MS).start();
        }
    }

    private void closeEntry(EntryState st) {
        overlayBackHandler = null;
        if (animationsEnabled() && st.root != null && st.root.getParent() != null
                && overlayView == st.root) {
            // v37 entry exit 160ms, then the real close/refresh.
            final View root = st.root;
            overlayView = null;
            root.animate().alpha(0f).translationY(dp(16))
                    .setDuration(DesignTokens.ENTRY_EXIT_MS)
                    .withEndAction(() -> {
                        pageHost.removeView(root);
                        finishCloseEntry(st);
                    }).start();
            return;
        }
        closeOverlay();
        finishCloseEntry(st);
    }

    private void finishCloseEntry(EntryState st) {
        if (fabBtn != null) fabBtn.setVisibility(currentTab == 3 ? View.GONE : View.VISIBLE);
        refreshOverview();
        refreshDetail();
        // v34: entry opened from a calendar day returns to the calendar
        // (selected day kept, grid/summary/flow rebuilt from fresh data).
        if (st.returnToCalendar) showCalendarPage();
    }

    /** v34: open the full-screen entry page preset to a calendar day. */
    private void showEntryForCalendarDay(long dayStart) {
        calSelectedDay = dayStart;
        entryPresetDayStart = dayStart;
        showTxDialog(null);
    }

    private TextView epText(String s, int sp, int color, boolean bold) {
        TextView t = text(s, sp, color, bold);
        return t;
    }

    /** Top bar shared by entry subpages: left icon, centred title/tabs, right slot. */
    private FrameLayout epTopBar(View left, View center, View right) {
        return epTopBar(left, center, right, 48);
    }
    private FrameLayout epTopBar(View left, View center, View right, int rightWDp) {
        FrameLayout bar = new FrameLayout(this);
        bar.setBackgroundColor(EP_BG);
        if (left != null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(48), dp(48));
            lp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            lp.leftMargin = dp(4);
            bar.addView(left, lp);
        }
        if (center != null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.CENTER;
            bar.addView(center, lp);
        }
        if (right != null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(rightWDp), dp(48));
            lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            lp.rightMargin = dp(4);
            bar.addView(right, lp);
        }
        return bar;
    }

    /** 支出/收入 tabs: selected white + white underline, unselected gray. */
    private View epDirectionTabs(boolean income, java.util.function.Consumer<Boolean> onPick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"支出", "收入"};
        for (int i = 0; i < 2; i++) {
            final boolean inc = i == 1;
            boolean sel = inc == income;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView tv = epText(names[i], 16, sel ? Color.WHITE : EP_GRAY, sel);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(16), dp(10), dp(16), dp(4));
            cell.addView(tv);
            View line = new View(this);
            line.setBackgroundColor(sel ? Color.WHITE : Color.TRANSPARENT);
            cell.addView(line, new LinearLayout.LayoutParams(dp(30), dp(2)));
            cell.setClickable(true); cell.setFocusable(true);
            cell.setContentDescription(names[i]);
            cell.setMinimumHeight(dp(48));
            cell.setOnClickListener(v -> onPick.accept(inc));
            row.addView(cell);
        }
        return row;
    }

    private void renderEntryMain(final EntryState st) {
        st.subpage = 0;
        st.root.removeAllViews();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(EP_BG);

        View close = iconTouch(IconView.CLOSE, Color.WHITE, "关闭");
        close.setOnClickListener(v -> closeEntry(st));
        // right: rounded-square + (category management)
        FrameLayout plusBox = new FrameLayout(this);
        plusBox.setBackground(rippleBg(Color.TRANSPARENT, DesignTokens.ENTRY_DISABLED, DesignTokens.BADGE_RADIUS_DP));
        IconView plusIcon = new IconView(this, IconView.PLUS, Color.WHITE);
        FrameLayout.LayoutParams piLp = new FrameLayout.LayoutParams(dp(20), dp(20));
        piLp.gravity = Gravity.CENTER;
        plusBox.addView(plusIcon, piLp);
        FrameLayout plusTouch = new FrameLayout(this);
        FrameLayout.LayoutParams pbLp = new FrameLayout.LayoutParams(dp(36), dp(36));
        pbLp.gravity = Gravity.CENTER;
        plusTouch.addView(plusBox, pbLp);
        plusTouch.setClickable(true); plusTouch.setFocusable(true);
        plusTouch.setContentDescription("分类管理（自定义）");
        plusTouch.setOnClickListener(v -> {
            st.manageIncome = st.income;
            EntryPageLogic.Group g = EntryPageLogic.groupForStored(
                    entryGroups(st.income), st.category);
            st.manageExpanded = g == null ? null : g.name;
            renderCategoryManage(st);
        });
        col.addView(epTopBar(close,
                epDirectionTabs(st.income, inc -> {
                    if (inc == st.income) return;
                    st.income = inc;
                    if (!"报销".equals(st.txType) && !"转账".equals(st.txType)
                            && !"信用卡还款".equals(st.txType))
                        st.txType = inc ? "收入" : "支出";
                    List<String> recent = UiLogic.recentCategories(recentCategoryHistory(inc),
                            inc ? CategoryLogic.incomeCategories()
                                    : CategoryLogic.expenseCategories(), 1);
                    st.category = !recent.isEmpty() ? recent.get(0)
                            : inc ? CategoryLogic.DEFAULT_INCOME : "餐饮-午餐";
                    EntryPageLogic.Group g = EntryPageLogic.groupForStored(
                            entryGroups(inc), st.category);
                    st.expandedGroup = g != null && g.hasSubs() ? g.name : null;
                    st.gridScrollY = 0;
                    renderEntryMain(st);
                }), plusTouch),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        // ---- category grid (upper half, scrollable, deep-gray) ----
        final ScrollView gridScroll = new ScrollView(this);
        gridScroll.setBackgroundColor(Color.TRANSPARENT); // v37 paper grid
        gridScroll.setVerticalScrollBarEnabled(false);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(6), dp(8), dp(6), dp(14));
        List<EntryPageLogic.Group> groups = entryGroups(st.income);
        EntryPageLogic.Group selGroup = EntryPageLogic.groupForStored(groups, st.category);
        // v26: recent categories first, so 午餐/生活费 are one tap
        // without hunting the 27-group grid.
        List<String> recentCats = UiLogic.recentCategories(
                recentCategoryHistory(st.income),
                st.income ? CategoryLogic.incomeCategories()
                        : CategoryLogic.expenseCategories(), 6);
        if (!recentCats.isEmpty()) {
            HorizontalScrollView recentScroll = new HorizontalScrollView(this);
            recentScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout recentRow = new LinearLayout(this);
            recentRow.setOrientation(LinearLayout.HORIZONTAL);
            recentRow.setGravity(Gravity.CENTER_VERTICAL);
            recentRow.setPadding(dp(6), dp(8), dp(6), dp(8)); // 32 visual + 16 = 48 touch
            TextView recentLab = epText("常用", 13, EP_GRAY, false);
            recentLab.setPadding(dp(4), 0, dp(8), 0);
            recentRow.addView(recentLab);
            for (String rc : recentCats) {
                final String pick = rc;
                boolean selRc = pick.equals(st.category);
                Button rb = baseButton(EntryPageLogic.shortCategory(
                        st.income, pick, customCatsText(st.income),
                        catOrderText(st.income)));
                rb.setTextSize(13);
                rb.setTextColor(selRc ? Color.WHITE : EP_GRAY);
                rb.setMinHeight(dp(32));
                rb.setPadding(dp(14), 0, dp(14), 0);
                rb.setBackground(rippleBg(selRc ? DesignTokens.NIGHT.primary : Color.TRANSPARENT,
                        selRc ? 0 : DesignTokens.NIGHT.border, DesignTokens.RADIUS_CONTROL_DP));
                rb.setContentDescription("常用分类" + rb.getText());
                rb.setOnClickListener(v -> {
                    st.category = pick;
                    EntryPageLogic.Group g = EntryPageLogic.groupForStored(groups, pick);
                    st.expandedGroup = g != null && g.hasSubs() ? g.name : null;
                    renderEntryMain(st);
                });
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
                rlp.rightMargin = dp(8);
                recentRow.addView(rb, rlp);
            }
            recentScroll.addView(recentRow);
            grid.addView(recentScroll);
        }
        for (int r = 0; r * 5 < groups.size(); r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            int expandedIdxInRow = -1;
            EntryPageLogic.Group expanded = null;
            for (int c = 0; c < 5; c++) {
                int idx = r * 5 + c;
                if (idx >= groups.size()) {
                    row.addView(new View(this),
                            new LinearLayout.LayoutParams(0, dp(DesignTokens.CATEGORY_CELL_DP), 1));
                    continue;
                }
                final EntryPageLogic.Group gr = groups.get(idx);
                boolean sel = selGroup != null && gr.name.equals(selGroup.name);
                if (gr.name.equals(st.expandedGroup) && gr.hasSubs()) {
                    expandedIdxInRow = c;
                    expanded = gr;
                }
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                FrameLayout iconBox = new FrameLayout(this);
                if (sel) iconBox.setBackground(oval(EP_SEL_BG));
                IconView iv = new IconView(this, iconTypeForKey(gr.icon),
                        sel ? EP_BLUE : EP_ICON_GRAY);
                FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(26), dp(26));
                ivLp.gravity = Gravity.CENTER;
                iconBox.addView(iv, ivLp);
                // v37: no 6dp sub-dot; expanded strip shows subs.
                cell.addView(iconBox, new LinearLayout.LayoutParams(dp(DesignTokens.CATEGORY_ICON_DP), dp(DesignTokens.CATEGORY_ICON_DP)));
                TextView nm = epText(groupLabel(st.income, gr), 13,
                        sel ? EP_BLUE : EP_GRAY, sel);
                nm.setSingleLine(true);
                nm.setEllipsize(TextUtils.TruncateAt.END);
                nm.setGravity(Gravity.CENTER);
                cell.addView(nm, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                cell.setClickable(true); cell.setFocusable(true);
                cell.setContentDescription("分类" + gr.name);
                cell.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
                cell.setOnClickListener(v -> {
                    st.gridScrollY = gridScroll.getScrollY();
                    if (gr.hasSubs()) {
                        boolean already = gr.name.equals(st.expandedGroup);
                        st.expandedGroup = already && sel ? null : gr.name;
                        if (!sel) st.category = gr.defaultStored();
                    } else {
                        st.category = gr.storedSingle;
                        st.expandedGroup = null;
                    }
                    haptic(v, HapticFeedbackConstants.CLOCK_TICK);
                    renderEntryMain(st);
                });
                row.addView(cell, new LinearLayout.LayoutParams(0, dp(DesignTokens.CATEGORY_CELL_DP), 1));
            }
            grid.addView(row);
            if (expanded != null) grid.addView(buildSubStrip(st, expanded, expandedIdxInRow, gridScroll));
        }
        gridScroll.addView(grid);
        col.addView(gridScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        if (st.gridScrollY > 0) gridScroll.post(() -> gridScroll.scrollTo(0, st.gridScrollY));

        // ---- amount row: remark left, big amount right ----
        LinearLayout amtRow = new LinearLayout(this);
        amtRow.setOrientation(LinearLayout.HORIZONTAL);
        amtRow.setGravity(Gravity.CENTER_VERTICAL);
        amtRow.setPadding(dp(16), dp(6), dp(16), dp(2));
        final EditText etNote = new EditText(this);
        etNote.setHint("点此输入备注...");
        etNote.setHintTextColor(EP_GRAY);
        etNote.setText(st.note);
        etNote.setTextSize(15);
        etNote.setTextColor(Color.WHITE);
        etNote.setBackground(null);
        boolean wrap = settingBool("kb_wrap", EntryPageLogic.kbDefault("kb_wrap"));
        etNote.setSingleLine(!wrap);
        etNote.setMaxLines(wrap ? 3 : 1);
        etNote.setImeOptions(EditorInfo.IME_ACTION_DONE);
        etNote.setMinHeight(dp(48));
        etNote.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { st.note = s.toString(); }
        });
        amtRow.addView(etNote, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final TextView amtTv = epText(EntryPageLogic.displayAmount(st.expr), 28,
                st.income ? EP_BLUE : EP_PINK, true);
        amtTv.setSingleLine(true); // amount never ellipsizes; size steps down
        amtTv.setGravity(Gravity.END);
        amtRow.addView(amtTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(amtRow);

        // ---- toolbar capsules + gear ----
        col.addView(buildEntryToolbar(st));

        // ---- keypad: 1 2 3 ⌫ / 4 5 6 − / 7 8 9 + / 再记 0 . 保存 ----
        LinearLayout keypad = new LinearLayout(this);
        keypad.setOrientation(LinearLayout.VERTICAL);
        keypad.setPadding(dp(8), dp(2), dp(8), dp(10));
        String[][] keys = {{"1", "2", "3", "⌫"}, {"4", "5", "6", "-"},
                {"7", "8", "9", "+"}, {"再记", "0", ".", "保存"}};
        for (String[] rowKeys : keys) {
            LinearLayout kr = new LinearLayout(this);
            kr.setOrientation(LinearLayout.HORIZONTAL);
            for (String k : rowKeys) {
                final String key = k;
                Button kb = baseButton(k);
                boolean isSave = "保存".equals(k);
                kb.setTextSize(isSave || "再记".equals(k) ? 15 : 20);
                kb.setTextColor(isSave ? Color.WHITE
                        : ("再记".equals(k) && !st.isNew) ? DesignTokens.ENTRY_DISABLED : Color.WHITE);
                if (isSave) kb.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                kb.setBackground(rippleBg(isSave ? (st.income ? DesignTokens.NIGHT.primary : EP_PINK) : EP_KEY, 0, DesignTokens.KEY_RADIUS_DP));
                kb.setContentDescription(isSave ? "保存" : "再记".equals(k) ? "保存并再记一笔" : "输入" + k);
                kb.setOnClickListener(v -> {
                    if (isSave) { saveEntry(st, false); return; }
                    if ("再记".equals(key)) {
                        if (!st.isNew) { toast("编辑时不能再记"); return; }
                        saveEntry(st, true);
                        return;
                    }
                    st.expr = EntryPageLogic.appendAmountKey(st.expr, key);
                    amtTv.setText(EntryPageLogic.displayAmount(st.expr));
                    amtTv.setTextSize(st.expr.length() > 12 ? 20 : 28);
                    haptic(v, HapticFeedbackConstants.CLOCK_TICK);
                });
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, dp(DesignTokens.KEY_HEIGHT_DP), 1);
                klp.setMargins(dp(4), dp(4), dp(4), dp(4));
                kr.addView(kb, klp);
            }
            keypad.addView(kr);
        }
        col.addView(keypad);
        st.root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Black rounded strip under the expanded row, triangle pointing at the group. */
    private View buildSubStrip(final EntryState st, final EntryPageLogic.Group gr,
                               int idxInRow, final ScrollView gridScroll) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout triRow = new LinearLayout(this);
        triRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int c = 0; c < 5; c++) {
            TextView tri = epText(c == idxInRow ? "▲" : "", 10, EP_BG, false);
            tri.setGravity(Gravity.CENTER);
            triRow.addView(tri, new LinearLayout.LayoutParams(0, dp(12), 1));
        }
        wrap.addView(triRow);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setBackground(rounded(EP_BG, 0, DesignTokens.RADIUS_CONTROL_DP));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(6), dp(4), dp(6), dp(4));
        for (final EntryPageLogic.Sub sub : gr.subs) {
            boolean sel = sub.stored.equals(st.category);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            IconView iv = new IconView(this, iconTypeForKey(sub.icon),
                    sel ? EP_BLUE : EP_ICON_GRAY);
            cell.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView nm = epText(subLabel(st.income, sub), 13,
                    sel ? EP_BLUE : EP_GRAY, sel);
            nm.setSingleLine(true);
            nm.setEllipsize(TextUtils.TruncateAt.END);
            nm.setGravity(Gravity.CENTER);
            cell.addView(nm, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            cell.setClickable(true); cell.setFocusable(true);
            cell.setContentDescription("子类" + sub.name);
            cell.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            cell.setOnClickListener(v -> {
                st.gridScrollY = gridScroll.getScrollY();
                st.category = sub.stored;
                renderEntryMain(st);
            });
            row.addView(cell, new LinearLayout.LayoutParams(
                    dp(EntryPageLogic.subStripCellDp(subLabel(st.income, sub))), dp(56)));
        }
        hs.addView(row);
        LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsLp.setMargins(dp(8), 0, dp(8), dp(6));
        wrap.addView(hs, hsLp);
        return wrap;
    }

    private Map<String, Boolean> kbSettingsMap() {
        Map<String, Boolean> m = new LinkedHashMap<>();
        for (String k : EntryPageLogic.KB_KEYS)
            m.put(k, settingBool(k, EntryPageLogic.kbDefault(k)));
        return m;
    }

    private Button epCapsule(String label, boolean active) {
        Button b = baseButton(label);
        b.setTextSize(13);
        b.setTextColor(active ? EP_BLUE : Color.WHITE);
        if (active) b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setBackground(rippleBg(active ? EP_SEL_BG : Color.TRANSPARENT,
                active ? 0 : DesignTokens.NIGHT.border, DesignTokens.RADIUS_CONTROL_DP));
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setMinHeight(dp(32));
        return b;
    }

    private View buildEntryToolbar(final EntryState st) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        row.setMinimumHeight(dp(48)); // 32 visual + 16 = 48 touch
        List<String> tools = EntryPageLogic.visibleTools(kbSettingsMap());
        // pending fill needs the counterparty field even if hidden in settings
        if (st.wasPending && !tools.contains("kb_title")) tools.add("kb_title");
        for (String tool : tools) {
            Button cap = null;
            switch (tool) {
                case "kb_book":
                    cap = epCapsule(bookName(st.bookId), false);
                    cap.setOnClickListener(v -> {
                        List<String> items = new ArrayList<>();
                        for (Map<String, String> b : db.queryRows("books", null, null, "id ASC"))
                            items.add(b.get("name"));
                        pickFromList("选择账本", items, pick -> {
                            for (Map<String, String> b : db.queryRows("books", null, null, "id ASC"))
                                if (pick.equals(b.get("name"))) st.bookId = parseLongSafe(b.get("id"));
                            renderEntryMain(st);
                        });
                    });
                    break;
                case "kb_date":
                    cap = epCapsule(EntryPageLogic.dateCapsuleLabel(
                            st.ts, System.currentTimeMillis()), false);
                    cap.setOnClickListener(v -> showEntryDateDialog(st));
                    break;
                case "kb_time":
                    cap = epCapsule(DF_HM.format(new Date(st.ts)), false);
                    cap.setOnClickListener(v -> {
                        Calendar c = Calendar.getInstance();
                        c.setTimeInMillis(st.ts);
                        new android.app.TimePickerDialog(this, (tpv, hh, mm) -> {
                            Calendar picked = Calendar.getInstance();
                            picked.setTimeInMillis(st.ts);
                            picked.set(Calendar.HOUR_OF_DAY, hh);
                            picked.set(Calendar.MINUTE, mm);
                            st.ts = picked.getTimeInMillis();
                            renderEntryMain(st);
                        }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show();
                    });
                    break;
                case "kb_reimburse": {
                    boolean on = "报销".equals(st.txType) || st.reimburseStatus > 0;
                    cap = epCapsule(on ? "✓ 报销" : "报销", on);
                    cap.setOnClickListener(v -> {
                        if (on) {
                            st.txType = st.income ? "收入" : "支出";
                            st.reimburseStatus = 0;
                        } else {
                            st.txType = "报销";
                            if (st.reimburseStatus == 0) st.reimburseStatus = 1;
                        }
                        renderEntryMain(st);
                    });
                    break;
                }
                case "kb_image": {
                    boolean has = st.image != null && !st.image.isEmpty();
                    cap = epCapsule(has ? "✓ 图片" : "图片", has);
                    cap.setOnClickListener(v -> {
                        if (has) {
                            List<String> items = new ArrayList<>();
                            items.add("更换图片"); items.add("移除图片");
                            pickFromList("账单图片", items, pick -> {
                                if ("移除图片".equals(pick)) {
                                    st.image = "";
                                    renderEntryMain(st);
                                } else {
                                    pickImage(path -> { st.image = path; renderEntryMain(st); });
                                }
                            });
                        } else {
                            pickImage(path -> { st.image = path; renderEntryMain(st); });
                        }
                    });
                    break;
                }
                case "kb_flag": {
                    boolean on = st.flags != 0;
                    cap = epCapsule(on ? "⚑ 已标记" : "⚑ 标记", on);
                    cap.setOnClickListener(v -> showEntryMarkDialog(st));
                    break;
                }
                case "kb_asset":
                    cap = epCapsule(accountName(st.accountId), false);
                    cap.setOnClickListener(v -> pickAccount(name -> {
                        st.accountId = accountIdByName(name);
                        renderEntryMain(st);
                    }));
                    break;
                case "kb_discount":
                    cap = epCapsule(st.discountCents > 0
                            ? "优惠 " + money(st.discountCents) : "优惠", st.discountCents > 0);
                    cap.setOnClickListener(v -> promptText("优惠金额（元）", "如 5.00",
                            st.discountCents > 0
                                    ? String.format(Locale.CHINA, "%.2f", st.discountCents / 100.0) : "",
                            true, val -> {
                                long c = val.trim().isEmpty() ? 0 : parseCents(val);
                                if (c < 0) { toast("优惠金额不对"); return; }
                                st.discountCents = c;
                                renderEntryMain(st);
                            }));
                    break;
                case "kb_source":
                    cap = epCapsule("来源·" + st.source, false);
                    cap.setOnClickListener(v -> {
                        List<String> items = new ArrayList<>();
                        for (String s : SOURCES) items.add(s);
                        pickFromList("选择来源", items, pick -> {
                            st.source = pick;
                            renderEntryMain(st);
                        });
                    });
                    break;
                case "kb_tags":
                    cap = epCapsule(st.tags.isEmpty() ? "标签" : "#" + st.tags, !st.tags.isEmpty());
                    cap.setOnClickListener(v -> promptText("标签（逗号分隔）", "如 出差,聚餐",
                            st.tags, false, val -> { st.tags = val; renderEntryMain(st); }));
                    break;
                case "kb_title":
                    cap = epCapsule(st.income ? "付款方" : "收款方", st.wasPending);
                    cap.setOnClickListener(v -> promptText(
                            st.income ? "付款方 / 标题" : "收款方 / 标题",
                            "如 食堂午餐、张三",
                            UiLogic.isPending(st.title) ? "" : st.title, false,
                            val -> { if (!val.isEmpty()) st.title = val; renderEntryMain(st); }));
                    break;
                default:
                    break;
            }
            if (cap != null) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
                lp.rightMargin = dp(8);
                row.addView(cap, lp);
            }
        }
        // gear: keyboard settings (always reachable)
        FrameLayout gear = new FrameLayout(this);
        gear.setBackground(rippleBg(Color.TRANSPARENT, DesignTokens.NIGHT.border, DesignTokens.RADIUS_CONTROL_DP));
        IconView gearIcon = new IconView(this, IconView.SETTINGS, EP_ICON_GRAY);
        FrameLayout.LayoutParams giLp = new FrameLayout.LayoutParams(dp(20), dp(20));
        giLp.gravity = Gravity.CENTER;
        gear.addView(gearIcon, giLp);
        gear.setClickable(true); gear.setFocusable(true);
        gear.setContentDescription("记账键盘设置");
        gear.setOnClickListener(v -> renderKeyboardSettings(st));
        row.addView(gear, new LinearLayout.LayoutParams(dp(48), dp(32)));
        hs.addView(row);
        return hs;
    }

    /** Calendar card date picker: month grid, today blue circle, 今/昨/前 shortcuts. */
    private void showEntryDateDialog(final EntryState st) {
        final Calendar shown = Calendar.getInstance();
        shown.setTimeInMillis(st.ts);
        final long[] picked = {st.ts};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(EP_CARD, 0, DesignTokens.RADIUS_DIALOG_DP));
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        final AlertDialog dialog = new AlertDialog.Builder(this).setView(box).create();
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            box.removeAllViews();
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            Button prev = baseButton("‹");
            prev.setTextColor(Color.WHITE); prev.setTextSize(20);
            prev.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            prev.setOnClickListener(v -> { shown.add(Calendar.MONTH, -1); rebuild[0].run(); });
            head.addView(prev, new LinearLayout.LayoutParams(dp(48), dp(48)));
            TextView title = epText(shown.get(Calendar.YEAR) + "年"
                    + (shown.get(Calendar.MONTH) + 1) + "月", 16, Color.WHITE, true);
            title.setGravity(Gravity.CENTER);
            head.addView(title, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Button next = baseButton("›");
            next.setTextColor(Color.WHITE); next.setTextSize(20);
            next.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            next.setOnClickListener(v -> { shown.add(Calendar.MONTH, 1); rebuild[0].run(); });
            head.addView(next, new LinearLayout.LayoutParams(dp(48), dp(48)));
            box.addView(head);
            String[] wk = {"一", "二", "三", "四", "五", "六", "日"};
            LinearLayout wkRow = new LinearLayout(this);
            wkRow.setOrientation(LinearLayout.HORIZONTAL);
            for (String w : wk) {
                TextView tv = epText(w, 12, EP_GRAY, false);
                tv.setGravity(Gravity.CENTER);
                wkRow.addView(tv, new LinearLayout.LayoutParams(0, dp(28), 1));
            }
            box.addView(wkRow);
            int year = shown.get(Calendar.YEAR);
            int month = shown.get(Calendar.MONTH) + 1;
            int[] cells = EntryPageLogic.monthCells(year, month);
            Calendar today = Calendar.getInstance();
            Calendar pickedCal = Calendar.getInstance();
            pickedCal.setTimeInMillis(picked[0]);
            for (int r = 0; r < 6; r++) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int c = 0; c < 7; c++) {
                    int day = cells[r * 7 + c];
                    FrameLayout cell = new FrameLayout(this);
                    if (day > 0) {
                        boolean isToday = year == today.get(Calendar.YEAR)
                                && month == today.get(Calendar.MONTH) + 1
                                && day == today.get(Calendar.DAY_OF_MONTH);
                        boolean isPicked = year == pickedCal.get(Calendar.YEAR)
                                && month == pickedCal.get(Calendar.MONTH) + 1
                                && day == pickedCal.get(Calendar.DAY_OF_MONTH);
                        TextView tv = epText(String.valueOf(day), 15,
                                isToday || isPicked ? Color.WHITE : Color.WHITE, isToday);
                        tv.setGravity(Gravity.CENTER);
                        if (isToday) tv.setBackground(oval(EP_BLUE));
                        else if (isPicked) tv.setBackground(rounded(EP_SEL_BG, EP_BLUE, DesignTokens.RADIUS_PILL_DP));
                        FrameLayout.LayoutParams tvLp = new FrameLayout.LayoutParams(dp(40), dp(40));
                        tvLp.gravity = Gravity.CENTER;
                        cell.addView(tv, tvLp);
                        cell.setClickable(true); cell.setFocusable(true);
                        cell.setContentDescription(year + "年" + month + "月" + day + "日");
                        final int fDay = day;
                        cell.setOnClickListener(v -> {
                            picked[0] = EntryPageLogic.withDate(st.ts, year, month, fDay);
                            rebuild[0].run();
                        });
                    }
                    row.addView(cell, new LinearLayout.LayoutParams(0, dp(48), 1));
                }
                box.addView(row);
            }
            LinearLayout foot = new LinearLayout(this);
            foot.setOrientation(LinearLayout.HORIZONTAL);
            foot.setGravity(Gravity.CENTER_VERTICAL);
            foot.setPadding(0, dp(8), 0, 0);
            String[] shortcuts = {"今", "昨", "前"};
            for (int i = 0; i < 3; i++) {
                final int back = i;
                Button b = epCapsule(shortcuts[i], false);
                b.setOnClickListener(v -> {
                    Calendar c = Calendar.getInstance();
                    c.add(Calendar.DAY_OF_MONTH, -back);
                    picked[0] = EntryPageLogic.withDate(st.ts, c.get(Calendar.YEAR),
                            c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
                    shown.setTimeInMillis(picked[0]);
                    rebuild[0].run();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(52), dp(36));
                lp.rightMargin = dp(8);
                foot.addView(b, lp);
            }
            View spacer = new View(this);
            foot.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
            Button cancel = baseButton("取消");
            cancel.setTextColor(EP_GRAY);
            cancel.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            cancel.setOnClickListener(v -> dialog.dismiss());
            foot.addView(cancel, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
            Button ok = baseButton("确定");
            ok.setTextColor(EP_BLUE);
            ok.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            ok.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            ok.setOnClickListener(v -> {
                st.ts = picked[0];
                dialog.dismiss();
                renderEntryMain(st);
            });
            foot.addView(ok, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
            box.addView(foot);
        };
        rebuild[0].run();
        dialog.show();
        if (dialog.getWindow() != null)
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
    }

    /** v27 generic calendar-card date picker (same look as the entry
     *  page date card), for subscription renewal / recurring / savings
     *  instead of typing yyyy-MM-dd or counting days. */
    private void showDatePickDialog(String title, long initialTs,
                                    java.util.function.LongConsumer onPick) {
        final Calendar shown = Calendar.getInstance();
        shown.setTimeInMillis(initialTs > 0 ? initialTs : System.currentTimeMillis());
        final long[] picked = {initialTs > 0 ? initialTs : System.currentTimeMillis()};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(C_CARD, 0, DesignTokens.RADIUS_DIALOG_DP));
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        final AlertDialog dialog = new AlertDialog.Builder(this).setView(box).create();
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            box.removeAllViews();
            TextView ttl = text(title, 16, C_INK, true);
            ttl.setGravity(Gravity.CENTER);
            box.addView(ttl);
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            Button prev = baseButton("‹");
            prev.setTextColor(C_INK); prev.setTextSize(20);
            prev.setContentDescription("上个月");
            prev.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            prev.setOnClickListener(v -> { shown.add(Calendar.MONTH, -1); rebuild[0].run(); });
            head.addView(prev, new LinearLayout.LayoutParams(dp(48), dp(48)));
            TextView mt = text(shown.get(Calendar.YEAR) + "年"
                    + (shown.get(Calendar.MONTH) + 1) + "月", 16, C_INK, true);
            mt.setGravity(Gravity.CENTER);
            head.addView(mt, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Button next = baseButton("›");
            next.setTextColor(C_INK); next.setTextSize(20);
            next.setContentDescription("下个月");
            next.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            next.setOnClickListener(v -> { shown.add(Calendar.MONTH, 1); rebuild[0].run(); });
            head.addView(next, new LinearLayout.LayoutParams(dp(48), dp(48)));
            box.addView(head);
            String[] wk = {"一", "二", "三", "四", "五", "六", "日"};
            LinearLayout wkRow = new LinearLayout(this);
            wkRow.setOrientation(LinearLayout.HORIZONTAL);
            for (String w : wk) {
                TextView tv = text(w, 12, C_MUTED, false);
                tv.setGravity(Gravity.CENTER);
                wkRow.addView(tv, new LinearLayout.LayoutParams(0, dp(28), 1));
            }
            box.addView(wkRow);
            int year = shown.get(Calendar.YEAR);
            int month = shown.get(Calendar.MONTH) + 1;
            int[] cells = EntryPageLogic.monthCells(year, month);
            Calendar today = Calendar.getInstance();
            Calendar pickedCal = Calendar.getInstance();
            pickedCal.setTimeInMillis(picked[0]);
            for (int r = 0; r < 6; r++) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int c = 0; c < 7; c++) {
                    int day = cells[r * 7 + c];
                    FrameLayout cell = new FrameLayout(this);
                    if (day > 0) {
                        boolean isToday = year == today.get(Calendar.YEAR)
                                && month == today.get(Calendar.MONTH) + 1
                                && day == today.get(Calendar.DAY_OF_MONTH);
                        boolean isPicked = year == pickedCal.get(Calendar.YEAR)
                                && month == pickedCal.get(Calendar.MONTH) + 1
                                && day == pickedCal.get(Calendar.DAY_OF_MONTH);
                        TextView tv = text(String.valueOf(day), 15, C_INK, isToday);
                        tv.setGravity(Gravity.CENTER);
                        if (isToday) tv.setBackground(oval(C_PRIMARY_TEXT));
                        else if (isPicked) tv.setBackground(rounded(C_TRACK, C_PRIMARY_TEXT, DesignTokens.RADIUS_PILL_DP));
                        FrameLayout.LayoutParams tvLp = new FrameLayout.LayoutParams(dp(40), dp(40));
                        tvLp.gravity = Gravity.CENTER;
                        cell.addView(tv, tvLp);
                        cell.setClickable(true); cell.setFocusable(true);
                        cell.setContentDescription(year + "年" + month + "月" + day + "日");
                        final int fDay = day;
                        cell.setOnClickListener(v -> {
                            picked[0] = EntryPageLogic.withDate(picked[0], year, month, fDay);
                            rebuild[0].run();
                        });
                    }
                    row.addView(cell, new LinearLayout.LayoutParams(0, dp(48), 1));
                }
                box.addView(row);
            }
            LinearLayout foot = new LinearLayout(this);
            foot.setOrientation(LinearLayout.HORIZONTAL);
            foot.setGravity(Gravity.CENTER_VERTICAL);
            foot.setPadding(0, dp(8), 0, 0);
            Button todayBtn = chip("今天", false);
            todayBtn.setOnClickListener(v -> {
                picked[0] = System.currentTimeMillis();
                shown.setTimeInMillis(picked[0]);
                rebuild[0].run();
            });
            foot.addView(todayBtn);
            View spacer = new View(this);
            foot.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
            Button cancel = baseButton("取消");
            cancel.setTextColor(C_MUTED);
            cancel.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            cancel.setOnClickListener(v -> dialog.dismiss());
            foot.addView(cancel, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
            Button ok = baseButton("确定");
            ok.setTextColor(C_PRIMARY_TEXT);
            ok.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            ok.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            ok.setOnClickListener(v -> { dialog.dismiss(); onPick.accept(picked[0]); });
            foot.addView(ok, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
            box.addView(foot);
        };
        rebuild[0].run();
        dialog.show();
        if (dialog.getWindow() != null)
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
    }

    /** Mark dialog: master switch + 不计入收支 / 不计入预算 checkboxes. */
    private void showEntryMarkDialog(final EntryState st) {
        final boolean[] master = {st.flags != 0};
        final boolean[] noCount = {(st.flags & EntryPageLogic.FLAG_NO_COUNT) != 0};
        final boolean[] noBudget = {(st.flags & EntryPageLogic.FLAG_NO_BUDGET) != 0};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(EP_CARD, 0, DesignTokens.RADIUS_DIALOG_DP));
        box.setPadding(dp(16), dp(14), dp(16), dp(12));
        final AlertDialog dialog = new AlertDialog.Builder(this).setView(box).create();
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            box.removeAllViews();
            box.addView(epText("账单标记", 16, Color.WHITE, true));
            box.addView(epSwitchRow("账单标记", master[0], on -> {
                master[0] = on;
                if (!on) { noCount[0] = false; noBudget[0] = false; }
                rebuild[0].run();
            }));
            box.addView(epCheckRow("不计入收支", noCount[0], master[0], on -> {
                noCount[0] = on;
                if (on) master[0] = true;
                rebuild[0].run();
            }));
            box.addView(epCheckRow("不计入预算", noBudget[0], master[0], on -> {
                noBudget[0] = on;
                if (on) master[0] = true;
                rebuild[0].run();
            }));
            LinearLayout foot = new LinearLayout(this);
            foot.setOrientation(LinearLayout.HORIZONTAL);
            foot.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            Button cancel = baseButton("取消");
            cancel.setTextColor(EP_GRAY);
            cancel.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            cancel.setOnClickListener(v -> dialog.dismiss());
            foot.addView(cancel, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
            Button ok = baseButton("确定");
            ok.setTextColor(EP_BLUE);
            ok.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            ok.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            ok.setOnClickListener(v -> {
                int f = 0;
                if (master[0]) f |= EntryPageLogic.FLAG_MARKED;
                if (noCount[0]) f |= EntryPageLogic.FLAG_NO_COUNT | EntryPageLogic.FLAG_MARKED;
                if (noBudget[0]) f |= EntryPageLogic.FLAG_NO_BUDGET | EntryPageLogic.FLAG_MARKED;
                st.flags = f;
                dialog.dismiss();
                renderEntryMain(st);
            });
            foot.addView(ok, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
            box.addView(foot);
        };
        rebuild[0].run();
        dialog.show();
        if (dialog.getWindow() != null)
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
    }

    private View epSwitchRow(String label, boolean on,
                             java.util.function.Consumer<Boolean> onToggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.addView(epText(label, 15, Color.WHITE, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button sw = baseButton(on ? "●  " : "  ●");
        sw.setTextSize(15);
        sw.setTextColor(Color.WHITE);
        sw.setGravity(on ? Gravity.END | Gravity.CENTER_VERTICAL
                : Gravity.START | Gravity.CENTER_VERTICAL);
        sw.setPadding(dp(6), 0, dp(6), 0);
        sw.setBackground(rippleBg(on ? EP_BLUE : EP_KEY, 0, DesignTokens.RADIUS_DIALOG_DP));
        sw.setContentDescription(label + (on ? "开" : "关"));
        sw.setOnClickListener(v -> onToggle.accept(!on));
        row.addView(sw, new LinearLayout.LayoutParams(dp(DesignTokens.SWITCH_W_DP), dp(DesignTokens.SWITCH_H_DP)));
        return row;
    }

    private View epCheckRow(String label, boolean checked, boolean enabled,
                            java.util.function.Consumer<Boolean> onToggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        TextView boxTv = epText(checked ? "✓" : "", 15, Color.WHITE, true);
        boxTv.setGravity(Gravity.CENTER);
        boxTv.setBackground(rounded(checked ? EP_BLUE : Color.TRANSPARENT,
                checked ? 0 : EP_GRAY, DesignTokens.RADIUS_CONTROL_DP));
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(dp(26), dp(26));
        boxLp.rightMargin = dp(12);
        row.addView(boxTv, boxLp);
        row.addView(epText(label, 15, enabled || checked ? Color.WHITE : EP_GRAY, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.setClickable(true); row.setFocusable(true);
        row.setContentDescription(label + (checked ? "已勾选" : "未勾选"));
        row.setOnClickListener(v -> onToggle.accept(!checked));
        return row;
    }

    private void saveEntry(final EntryState st, boolean again) {
        double amtVal = EntryPageLogic.evaluateAmount(st.expr);
        if (Double.isNaN(amtVal)) { haptic(st.root, HapticFeedbackConstants.REJECT); toast("请填金额"); return; }
        long cents = Math.round(amtVal * 100);
        if (st.discountCents > 0) cents = EntryPageLogic.applyDiscount(cents, st.discountCents);
        if (cents <= 0) { haptic(st.root, HapticFeedbackConstants.REJECT); toast("金额要大于 0"); return; }
        String note = st.note == null ? "" : st.note.trim();
        String title = st.title == null ? "" : st.title.trim();
        if (st.wasPending && UiLogic.isPending(title)) {
            if (!note.isEmpty()) { title = note; note = ""; }
            else { haptic(st.root, HapticFeedbackConstants.REJECT); toast("请在备注或收款方里填上对方名字"); return; }
        }
        if (title.isEmpty() || (st.isNew && "手动记录".equals(title))) {
            title = !note.isEmpty() ? note
                    : EntryPageLogic.shortCategory(st.income, st.category,
                            customCatsText(st.income), catOrderText(st.income));
        }
        if (st.discountCents > 0) {
            String d = "优惠" + money(st.discountCents);
            note = note.isEmpty() ? d : note + "（" + d + "）";
        }
        if (st.isNew) {
            boolean dup = false;
            for (DbHelper.Tx x : db.list(null, 10000)) {
                if (x.amountCents == cents && Math.abs(x.ts - st.ts) < 60000
                        && x.title.equals(title)) { dup = true; break; }
            }
            if (dup && "skip".equals(setting("dup_mode", "ask"))) {
                toast("疑似重复账单，已自动跳过");
                if (!again) closeEntry(st);
                return;
            }
            if (dup) toast("提醒：有一笔很像的账单，已保存");
        }
        DbHelper.Tx t = st.t;
        t.source = st.source;
        t.amountCents = cents;
        t.direction = st.income ? DbHelper.DIR_IN : DbHelper.DIR_OUT;
        t.title = title;
        t.ts = st.ts;
        t.category = st.category;
        t.note = note;
        t.bookId = st.bookId;
        t.accountId = st.accountId;
        t.tags = st.tags;
        t.flags = st.flags;
        t.txType = st.txType;
        t.reimburseStatus = st.reimburseStatus;
        t.imagePath = st.image;
        if (st.isNew) {
            insertTxFull(t);
            List<DbHelper.Tx> latest = db.list(null, 1);
            if (!latest.isEmpty()) t.id = latest.get(0).id;
        } else db.update(t);
        pendingImagePath = "";
        for (String tagName : st.tags.split("[,，]")) {
            String tn = tagName.trim();
            if (!tn.isEmpty()) {
                android.content.ContentValues tv = new android.content.ContentValues();
                tv.put("name", tn);
                db.rawDb().insertWithOnConflict("tags", null, tv,
                        android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE);
            }
        }
        recordRecentCategory(st.income, st.category);
        haptic(st.root, HapticFeedbackConstants.CONFIRM);
        if (again) {
            toast("已保存，再记一笔");
            st.t = new DbHelper.Tx();
            st.t.source = DbHelper.SRC_MANUAL;
            st.t.direction = st.income ? DbHelper.DIR_IN : DbHelper.DIR_OUT;
            st.t.ts = st.returnToCalendar
                    ? CalendarLogic.presetEntryTs(st.presetDayStart,
                            System.currentTimeMillis())
                    : System.currentTimeMillis();
            st.ts = st.t.ts;
            st.expr = "";
            st.note = "";
            st.title = "";
            st.image = "";
            st.discountCents = 0;
            st.flags = 0;
            if ("报销".equals(st.txType)) st.reimburseStatus = 1;
            refreshOverview();
            refreshDetail();
            renderEntryMain(st);
            return;
        }
        // pending queue: after filling one, open the next oldest
        DbHelper.Tx nextPending = null;
        int pendingLeft = 0;
        if (st.wasPending && !UiLogic.isPending(title)) {
            for (DbHelper.Tx x : db.list(null, 500)) {
                if (UiLogic.isPending(x.title)) { pendingLeft++; nextPending = x; }
            }
        }
        highlightTxId = t.id;
        String fb = UsabilityLogic.saveFeedback(st.income,
                EntryPageLogic.shortCategory(st.income, st.category,
                        customCatsText(st.income), catOrderText(st.income)),
                cents, st.isNew);
        toast(pendingLeft > 0 ? fb + "，还有 " + pendingLeft + " 笔待填" : fb);
        closeEntry(st);
        if (nextPending == null && !st.returnToCalendar) {
            showTab(0);
            scrollToHighlight();
        }
        if (nextPending != null) showTxDialog(nextPending); // no artificial delay
    }

    /** Bottom detail card when tapping a flow row: 详情/复制/退款/修改/删除. */
    private void showTxDetailCard(DbHelper.Tx existing) {
        final DbHelper.Tx t = db.getById(existing.id);
        if (t == null) return;
        boolean income = DbHelper.DIR_IN.equals(t.direction);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundedTop(EP_CARD, DesignTokens.RADIUS_DIALOG_DP));
        box.setPadding(dp(20), dp(10), dp(20), dp(22));
        View handle = new View(this);
        handle.setBackground(rounded(EP_GRAY, 0, DesignTokens.RADIUS_PILL_DP));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(40), dp(5));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(8);
        box.addView(handle, handleLp);
        final AlertDialog dialog = new AlertDialog.Builder(this).setView(box).create();
        // v27: no more tab-lookalike actions. Info first, then one
        // explicit action row: 修改 primary, 复制/退款/删除 labelled
        // buttons (删除 red). Actions are appended after the info rows
        // below via detailActionRow(dialog, t).
        TextView amt = epText((income ? "+" : "-") + money(t.amountCents), 30,
                income ? EP_BLUE : EP_PINK, true);
        amt.setPadding(0, dp(14), 0, dp(8));
        box.addView(amt);
        String catDisplay = EntryPageLogic.displayCategory(income, t.category,
                customCatsText(income), catOrderText(income));
        box.addView(epDetailRow("分类", catDisplay));
        box.addView(epDetailRow("时间", DF_FULL.format(new Date(t.ts))));
        if (t.title != null && !t.title.isEmpty()) box.addView(epDetailRow("标题", t.title));
        box.addView(epDetailRow("来源", t.source + " · " + bookName(t.bookId)
                + (t.accountId > 0 ? " · " + accountName(t.accountId) : "")));
        if (t.note != null && !t.note.trim().isEmpty())
            box.addView(epDetailRow("备注", t.note.trim()));
        if (t.tags != null && !t.tags.isEmpty()) box.addView(epDetailRow("标签", t.tags));
        StringBuilder marks = new StringBuilder();
        if ((t.flags & EntryPageLogic.FLAG_NO_COUNT) != 0) marks.append("不计入收支 ");
        if ((t.flags & EntryPageLogic.FLAG_NO_BUDGET) != 0) marks.append("不计入预算 ");
        if ((t.flags & EntryPageLogic.FLAG_MARKED) != 0) marks.append("已标记 ");
        if (t.reimburseStatus == 1) marks.append("待报销 ");
        if (t.reimburseStatus == 2) marks.append("已报销 ");
        if (t.imagePath != null && !t.imagePath.isEmpty()) marks.append("已附图片");
        if (marks.length() > 0) box.addView(epDetailRow("标记", marks.toString().trim()));
        box.addView(detailActionRow(dialog, t));
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams wlp = dialog.getWindow().getAttributes();
            wlp.gravity = Gravity.BOTTOM;
            wlp.width = WindowManager.LayoutParams.MATCH_PARENT;
            dialog.getWindow().setAttributes(wlp);
        }
    }

    /** v27 detail-card action row: 修改 (primary) + 复制/退款/删除. */
    private View detailActionRow(final AlertDialog dialog, final DbHelper.Tx t) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(16), 0, 0);
        Button edit = primaryButton("修改");
        edit.setContentDescription("修改这笔账");
        edit.setOnClickListener(v -> { dialog.dismiss(); showTxDialog(t); });
        row.addView(edit, new LinearLayout.LayoutParams(0, dp(48), 2));
        String[] labels = {"复制", "退款", "删除"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Button b = idx == 2 ? dangerButton(labels[i]) : secondaryButton(labels[i]);
            b.setContentDescription(labels[i] + "这笔账");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
            lp.leftMargin = dp(8);
            b.setOnClickListener(v -> {
                dialog.dismiss();
                if (idx == 0) {
                    DbHelper.Tx copy = copyTx(t);
                    copy.ts = System.currentTimeMillis();
                    insertTxFull(copy);
                    toast("已复制一笔");
                    refreshOverview(); refreshDetail();
                } else if (idx == 1) {
                    DbHelper.Tx refund = copyTx(t);
                    refund.direction = EntryPageLogic.refundDirection(t.direction);
                    refund.txType = refund.direction;
                    refund.category = EntryPageLogic.refundCategory(t.direction);
                    refund.title = EntryPageLogic.refundTitle(t.title);
                    refund.note = "退款：" + (t.title == null ? "" : t.title);
                    refund.ts = System.currentTimeMillis();
                    refund.reimburseStatus = 0;
                    insertTxFull(refund);
                    toast("已生成退款记录");
                    refreshOverview(); refreshDetail();
                } else {
                    confirmDelete(t);
                }
            });
            row.addView(b, lp);
        }
        return row;
    }

    private View epDetailRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(40));
        TextView l = epText(label, 13, EP_GRAY, false);
        row.addView(l, new LinearLayout.LayoutParams(dp(52),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = epText(value, 15, Color.WHITE, false);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(v, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private DbHelper.Tx copyTx(DbHelper.Tx t) {
        DbHelper.Tx c = new DbHelper.Tx();
        c.source = t.source;
        c.amountCents = t.amountCents;
        c.direction = t.direction;
        c.title = t.title;
        c.ts = t.ts;
        c.category = t.category;
        c.note = t.note;
        c.bookId = t.bookId;
        c.accountId = t.accountId;
        c.tags = t.tags;
        c.flags = t.flags;
        c.reimburseStatus = t.reimburseStatus;
        c.imagePath = t.imagePath;
        c.txType = t.txType;
        return c;
    }

    // ---- category management (right-top + on entry page) ----
    private void renderCategoryManage(final EntryState st) {
        st.subpage = 1;
        st.root.removeAllViews();
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(EP_BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        View back = iconTouch(IconView.BACK, Color.WHITE, "返回");
        back.setOnClickListener(v -> renderEntryMain(st));
        View help = iconTouch(IconView.HELP, EP_GRAY, "帮助");
        help.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("分类管理")
                .setMessage("长按一级或二级分类可进行排序，单击可修改。\n"
                        + "点一级分类展开二级，点「+ 添加子类」新增子类；"
                        + "右下 + 新增一级分类。新增分类会立刻出现在记账页。")
                .setPositiveButton("知道了", null).show());
        col.addView(epTopBar(back,
                epDirectionTabs(st.manageIncome, inc -> {
                    st.manageIncome = inc;
                    st.manageExpanded = null;
                    renderCategoryManage(st);
                }), help),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        TextView hint = epText("长按一级或二级分类可进行排序，单击可修改", 12, EP_GRAY, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(16), dp(4), dp(16), dp(10));
        col.addView(hint);
        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(8), 0, dp(8), dp(96));
        final boolean income = st.manageIncome;
        List<EntryPageLogic.Group> groups = entryGroups(income);
        for (final EntryPageLogic.Group gr : groups) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), 0, dp(4), 0);
            row.setMinimumHeight(dp(56));
            row.setBackground(rippleBg(EP_BG, 0, DesignTokens.RADIUS_CONTROL_DP));
            IconView iv = new IconView(this, iconTypeForKey(gr.icon), EP_ICON_GRAY);
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(24), dp(24));
            ivLp.rightMargin = dp(14);
            row.addView(iv, ivLp);
            TextView nm = epText(groupLabel(income, gr), 15, Color.WHITE, false);
            nm.setSingleLine(true);
            nm.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(nm, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (gr.hasSubs()) {
                TextView cnt = epText(gr.subs.size() + " 个子类", 12, EP_GRAY, false);
                row.addView(cnt);
            }
            View more = iconTouch(IconView.MORE, EP_GRAY, gr.name + "更多操作");
            more.setOnClickListener(v -> showGroupMenu(st, gr));
            row.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
            row.setClickable(true); row.setFocusable(true);
            row.setContentDescription("一级分类" + gr.name);
            row.setOnClickListener(v -> {
                st.manageExpanded = gr.name.equals(st.manageExpanded) ? null : gr.name;
                renderCategoryManage(st);
            });
            row.setOnLongClickListener(v -> {
                haptic(v, HapticFeedbackConstants.LONG_PRESS);
                showSortMenu(st, gr.name);
                return true;
            });
            list.addView(row);
            if (gr.name.equals(st.manageExpanded)) {
                list.addView(buildManageSubs(st, gr));
            }
            View div = new View(this);
            div.setBackgroundColor(EP_KEY);
            list.addView(div, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        Button addFirst = epCapsule("+ 添加一级分类", true);
        addFirst.setContentDescription("添加一级分类");
        addFirst.setOnClickListener(v -> {
            st.addIncome = income;
            st.addParent = null;
            st.addName = "";
            st.addBatch = false;
            st.addIconGroup = EntryPageLogic.iconGroupForCategory(null, income);
            st.addIcon = EntryPageLogic.defaultIconForCategory(null, income);
            st.addIconQuery = "";
            renderAddCategory(st);
        });
        LinearLayout.LayoutParams afLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        afLp.setMargins(dp(8), dp(14), dp(8), dp(8));
        list.addView(addFirst, afLp);
        sv.addView(list);
        col.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        frame.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Button fab = new Button(this);
        fab.setText("+");
        fab.setTextSize(20);
        fab.setTextColor(Color.WHITE);
        fab.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        fab.setAllCaps(false);
        fab.setStateListAnimator(null);
        fab.setMinWidth(0); fab.setMinHeight(0);
        fab.setPadding(0, 0, 0, 0);
        fab.setBackground(rippleBg(DesignTokens.NIGHT.primary, 0, DesignTokens.RADIUS_PILL_DP));
        fab.setElevation(dp(6));
        fab.setContentDescription("新增一级分类");
        fab.setOnClickListener(v -> {
            st.addIncome = income;
            st.addParent = null;
            st.addName = "";
            st.addBatch = false;
            st.addIconGroup = EntryPageLogic.iconGroupForCategory(null, income);
            st.addIcon = EntryPageLogic.defaultIconForCategory(null, income);
            st.addIconQuery = "";
            renderAddCategory(st);
        });
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(56), dp(56));
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.setMargins(0, 0, dp(16), dp(28));
        frame.addView(fab, fabLp);
        st.root.addView(frame, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private View buildManageSubs(final EntryState st, final EntryPageLogic.Group gr) {
        final boolean income = st.manageIncome;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(46), dp(4), dp(12), dp(12));
        List<View> chips = new ArrayList<>();
        for (final EntryPageLogic.Sub sub : gr.subs) {
            Button chip = epCapsule(subLabel(income, sub), false);
            chip.setOnClickListener(v -> renameSubDialog(st, gr, sub));
            chip.setOnLongClickListener(v -> {
                haptic(v, HapticFeedbackConstants.LONG_PRESS);
                if (!sub.custom) { toast("内置子类不能删除，可单击改名"); return true; }
                new AlertDialog.Builder(this)
                        .setTitle("删除子类「" + sub.name + "」？")
                        .setMessage("已有账单的分类不会被改动。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (d, w) -> {
                            String key = income ? EntryPageLogic.KEY_CUSTOM_IN
                                    : EntryPageLogic.KEY_CUSTOM_OUT;
                            setSetting(key, EntryPageLogic.removeCustom(
                                    customCatsText(income), gr.name, sub.name));
                            toast("已删除");
                            renderCategoryManage(st);
                        }).show();
                return true;
            });
            chips.add(chip);
        }
        Button add = epCapsule("+ 添加子类", true);
        add.setOnClickListener(v -> {
            st.addIncome = income;
            st.addParent = gr.name;
            st.addName = "";
            st.addBatch = false;
            st.addIconGroup = EntryPageLogic.iconGroupForCategory(gr.name, income);
            st.addIcon = EntryPageLogic.defaultIconForCategory(gr.name, income);
            st.addIconQuery = "";
            renderAddCategory(st);
        });
        chips.add(add);
        LinearLayout row = null;
        for (int i = 0; i < chips.size(); i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                box.addView(row);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            lp.setMargins(0, dp(4), dp(8), dp(4));
            row.addView(chips.get(i), lp);
        }
        return box;
    }

    private void showSortMenu(final EntryState st, final String groupName) {
        List<String> items = new ArrayList<>();
        items.add("上移"); items.add("下移");
        pickFromList("排序「" + groupName + "」", items, pick -> {
            List<EntryPageLogic.Group> groups = entryGroups(st.manageIncome);
            String order = EntryPageLogic.moveGroup(groups, groupName,
                    "上移".equals(pick) ? -1 : 1);
            if (order == null) { toast("已经到边了"); return; }
            setSetting(st.manageIncome ? EntryPageLogic.KEY_ORDER_IN
                    : EntryPageLogic.KEY_ORDER_OUT, order);
            renderCategoryManage(st);
        });
    }

    private void showGroupMenu(final EntryState st, final EntryPageLogic.Group gr) {
        final boolean income = st.manageIncome;
        List<String> items = new ArrayList<>();
        items.add("修改名称");
        items.add("添加子类");
        items.add("上移");
        items.add("下移");
        if (gr.custom) items.add("删除一级分类");
        pickFromList(gr.name, items, pick -> {
            if ("修改名称".equals(pick)) {
                promptText("修改名称", "分类名称", groupLabel(income, gr), false, val -> {
                    String nn = EntryPageLogic.cleanName(val);
                    if (nn.isEmpty()) { toast("名称不能为空"); return; }
                    if (gr.custom) {
                        String updated = EntryPageLogic.renameCustom(
                                customCatsText(income), gr.name, "", nn);
                        if (updated == null) { toast("已有同名分类"); return; }
                        setSetting(income ? EntryPageLogic.KEY_CUSTOM_IN
                                : EntryPageLogic.KEY_CUSTOM_OUT, updated);
                        renameStoredPrefix(gr.name, nn);
                        if (gr.name.equals(st.manageExpanded)) st.manageExpanded = nn;
                    } else {
                        setSetting(income ? EntryPageLogic.KEY_ALIAS_IN
                                        : EntryPageLogic.KEY_ALIAS_OUT,
                                EntryPageLogic.setAlias(setting(income
                                        ? EntryPageLogic.KEY_ALIAS_IN
                                        : EntryPageLogic.KEY_ALIAS_OUT, ""), gr.name, nn));
                    }
                    renderCategoryManage(st);
                });
            } else if ("添加子类".equals(pick)) {
                st.addIncome = income;
                st.addParent = gr.name;
                st.addName = "";
                st.addBatch = false;
                st.addIconGroup = EntryPageLogic.iconGroupForCategory(gr.name, income);
                st.addIcon = EntryPageLogic.defaultIconForCategory(gr.name, income);
                st.addIconQuery = "";
                renderAddCategory(st);
            } else if ("上移".equals(pick) || "下移".equals(pick)) {
                String order = EntryPageLogic.moveGroup(entryGroups(income), gr.name,
                        "上移".equals(pick) ? -1 : 1);
                if (order == null) { toast("已经到边了"); return; }
                setSetting(income ? EntryPageLogic.KEY_ORDER_IN
                        : EntryPageLogic.KEY_ORDER_OUT, order);
                renderCategoryManage(st);
            } else if ("删除一级分类".equals(pick)) {
                new AlertDialog.Builder(this)
                        .setTitle("删除一级分类「" + gr.name + "」？")
                        .setMessage("其子类一并删除；已有账单的分类不会被改动。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (d, w) -> {
                            String text = customCatsText(income);
                            for (EntryPageLogic.Sub sub : gr.subs)
                                if (sub.custom)
                                    text = EntryPageLogic.removeCustom(text, gr.name, sub.name);
                            text = EntryPageLogic.removeCustom(text, gr.name, "");
                            setSetting(income ? EntryPageLogic.KEY_CUSTOM_IN
                                    : EntryPageLogic.KEY_CUSTOM_OUT, text);
                            if (gr.name.equals(st.manageExpanded)) st.manageExpanded = null;
                            toast("已删除");
                            renderCategoryManage(st);
                        }).show();
            }
        });
    }

    private void renameSubDialog(final EntryState st, final EntryPageLogic.Group gr,
                                 final EntryPageLogic.Sub sub) {
        final boolean income = st.manageIncome;
        promptText("修改子类名称", "子类名称", subLabel(income, sub), false, val -> {
            String nn = EntryPageLogic.cleanName(val);
            if (nn.isEmpty()) { toast("名称不能为空"); return; }
            if (sub.custom) {
                String updated = EntryPageLogic.renameCustom(
                        customCatsText(income), gr.name, sub.name, nn);
                if (updated == null) { toast("已有同名子类"); return; }
                setSetting(income ? EntryPageLogic.KEY_CUSTOM_IN
                        : EntryPageLogic.KEY_CUSTOM_OUT, updated);
                renameStoredExact(sub.stored, gr.storedPrefix + "-" + nn);
            } else {
                setSetting(income ? EntryPageLogic.KEY_ALIAS_IN
                                : EntryPageLogic.KEY_ALIAS_OUT,
                        EntryPageLogic.setAlias(setting(income
                                ? EntryPageLogic.KEY_ALIAS_IN
                                : EntryPageLogic.KEY_ALIAS_OUT, ""), sub.stored, nn));
            }
            renderCategoryManage(st);
        });
    }

    private void renameStoredPrefix(String oldPrefix, String newPrefix) {
        for (DbHelper.Tx t : db.list(null, 10000)) {
            if (t.category == null) continue;
            if (t.category.equals(oldPrefix)) {
                t.category = newPrefix;
                db.update(t);
            } else if (t.category.startsWith(oldPrefix + "-")) {
                t.category = newPrefix + t.category.substring(oldPrefix.length());
                db.update(t);
            }
        }
    }

    private void renameStoredExact(String oldStored, String newStored) {
        for (DbHelper.Tx t : db.list(null, 10000)) {
            if (oldStored.equals(t.category)) {
                t.category = newStored;
                db.update(t);
            }
        }
    }

    // ---- add category page (icon library) ----
    private void renderAddCategory(final EntryState st) {
        st.subpage = 3;
        st.root.removeAllViews();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(EP_BG);
        View back = iconTouch(IconView.BACK, Color.WHITE, "返回");
        back.setOnClickListener(v -> renderCategoryManage(st));
        TextView title = epText(st.addParent == null ? "添加一级分类" : "添加二级分类",
                16, Color.WHITE, true);
        final Button save = baseButton("保存");
        save.setTextSize(15);
        save.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        save.setPadding(0, 0, 0, 0);
        save.setMinWidth(0); save.setMinHeight(dp(48));
        save.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
        save.setContentDescription("保存分类");
        save.setOnClickListener(v -> saveNewCategory(st));
        col.addView(epTopBar(back, title, save, EntryPageLogic.ADD_TOP_SAVE_W_DP),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        if (st.addParent != null) {
            TextView parent = epText("上级分类：" + st.addParent, 13, EP_GRAY, false);
            parent.setPadding(dp(16), 0, dp(16), dp(4));
            col.addView(parent);
        }
        // name row: icon circle + input
        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        nameRow.setPadding(dp(16), dp(8), dp(16), dp(8));
        FrameLayout iconCircle = new FrameLayout(this);
        iconCircle.setBackground(oval(EP_SEL_BG));
        IconView selIcon = new IconView(this, iconTypeForKey(st.addIcon), EP_BLUE);
        FrameLayout.LayoutParams siLp = new FrameLayout.LayoutParams(dp(24), dp(24));
        siLp.gravity = Gravity.CENTER;
        iconCircle.addView(selIcon, siLp);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        icLp.rightMargin = dp(12);
        nameRow.addView(iconCircle, icLp);
        final EditText etName = new EditText(this);
        etName.setHint(st.addBatch ? "输入多个名称，用逗号分隔" : "分类名称");
        etName.setHintTextColor(EP_GRAY);
        etName.setText(st.addName);
        etName.setTextSize(15);
        etName.setTextColor(Color.WHITE);
        etName.setBackground(rounded(EP_CARD, DesignTokens.NIGHT.border, DesignTokens.RADIUS_CONTROL_DP));
        etName.setPadding(dp(14), dp(10), dp(14), dp(10));
        etName.setSingleLine(true);
        etName.setMinHeight(dp(48));
        etName.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                st.addName = s.toString();
                updateAddSaveButtons(st, save, st.addSaveBtn);
            }
        });
        nameRow.addView(etName, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        col.addView(nameRow);
        if (st.addParent != null) {
            LinearLayout batchRow = new LinearLayout(this);
            batchRow.setOrientation(LinearLayout.HORIZONTAL);
            batchRow.setGravity(Gravity.CENTER_VERTICAL);
            batchRow.setPadding(dp(16), 0, dp(16), 0);
            batchRow.addView(epText("批量添加", 15, Color.WHITE, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Button sw = baseButton(st.addBatch ? "●  " : "  ●");
            sw.setTextSize(15);
            sw.setTextColor(Color.WHITE);
            sw.setGravity(st.addBatch ? Gravity.END | Gravity.CENTER_VERTICAL
                    : Gravity.START | Gravity.CENTER_VERTICAL);
            sw.setPadding(dp(6), 0, dp(6), 0);
            sw.setBackground(rippleBg(st.addBatch ? EP_BLUE : EP_KEY, 0, DesignTokens.RADIUS_DIALOG_DP));
            sw.setContentDescription("批量添加" + (st.addBatch ? "开" : "关"));
            sw.setOnClickListener(v -> { st.addBatch = !st.addBatch; renderAddCategory(st); });
            batchRow.addView(sw, new LinearLayout.LayoutParams(dp(DesignTokens.SWITCH_W_DP), dp(DesignTokens.SWITCH_H_DP)));
            batchRow.setMinimumHeight(dp(48));
            col.addView(batchRow);
        }
        // icon search
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(dp(16), dp(6), dp(16), dp(8));
        final EditText etSearch = new EditText(this);
        etSearch.setHint("搜索图标，如 餐饮、宠物");
        etSearch.setHintTextColor(EP_GRAY);
        etSearch.setText(st.addIconQuery);
        etSearch.setTextSize(15);
        etSearch.setTextColor(Color.WHITE);
        etSearch.setBackground(rounded(EP_CARD, DesignTokens.NIGHT.border, DesignTokens.RADIUS_CONTROL_DP));
        etSearch.setPadding(dp(14), dp(8), dp(14), dp(8));
        etSearch.setSingleLine(true);
        etSearch.setMinHeight(dp(44));
        etSearch.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        etSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                String q = s.toString();
                if (!q.equals(st.addIconQuery)) {
                    st.addIconQuery = q;
                    // rebuild only the icon grid below via full re-render,
                    // keeping focus by re-requesting it
                    renderAddCategory(st);
                    View focused = st.root.findFocus();
                    if (focused == null) {
                        // find search field again by tag
                        View sf = st.root.findViewWithTag("icon_search");
                        if (sf != null) {
                            sf.requestFocus();
                            if (sf instanceof EditText)
                                ((EditText) sf).setSelection(((EditText) sf).getText().length());
                        }
                    }
                }
            }
        });
        etSearch.setTag("icon_search");
        searchRow.addView(etSearch, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        col.addView(searchRow);
        // body: left group list + right icon grid
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        ScrollView leftScroll = new ScrollView(this);
        leftScroll.setVerticalScrollBarEnabled(false);
        leftScroll.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout leftList = new LinearLayout(this);
        leftList.setOrientation(LinearLayout.VERTICAL);
        for (final String grp : EntryPageLogic.ICON_GROUPS) {
            boolean sel = grp.equals(st.addIconGroup) && st.addIconQuery.trim().isEmpty();
            TextView tv = epText(grp, 14, sel ? EP_BLUE : EP_GRAY, sel);
            tv.setGravity(Gravity.CENTER);
            tv.setMinHeight(dp(48));
            tv.setBackground(rippleBg(sel ? EP_SEL_BG : Color.TRANSPARENT, 0, 0));
            tv.setClickable(true); tv.setFocusable(true);
            tv.setContentDescription("图标分组" + grp);
            tv.setOnClickListener(v -> {
                st.addIconGroup = grp;
                st.addIconQuery = "";
                renderAddCategory(st);
            });
            leftList.addView(tv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        }
        leftScroll.addView(leftList);
        body.addView(leftScroll, new LinearLayout.LayoutParams(dp(84),
                ViewGroup.LayoutParams.MATCH_PARENT));
        ScrollView rightScroll = new ScrollView(this);
        rightScroll.setVerticalScrollBarEnabled(false);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(8), dp(8), dp(8), dp(24));
        List<String> icons = st.addIconQuery.trim().isEmpty()
                ? EntryPageLogic.iconsForGroup(st.addIconGroup)
                : EntryPageLogic.searchIcons(st.addIconQuery);
        if (icons.isEmpty()) {
            TextView empty = epText("没有匹配的图标，换个词试试", 13, EP_GRAY, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(30), 0, 0);
            grid.addView(empty);
        }
        for (int r = 0; r * 4 < icons.size(); r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 4; c++) {
                int idx = r * 4 + c;
                if (idx >= icons.size()) {
                    row.addView(new View(this), new LinearLayout.LayoutParams(0, dp(68), 1));
                    continue;
                }
                final String key = icons.get(idx);
                boolean sel = key.equals(st.addIcon);
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                FrameLayout iconBox = new FrameLayout(this);
                if (sel) iconBox.setBackground(oval(EP_SEL_BG));
                IconView iv = new IconView(this, iconTypeForKey(key),
                        sel ? EP_BLUE : EP_ICON_GRAY);
                FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(24), dp(24));
                ivLp.gravity = Gravity.CENTER;
                iconBox.addView(iv, ivLp);
                cell.addView(iconBox, new LinearLayout.LayoutParams(dp(42), dp(42)));
                TextView nm = epText(EntryPageLogic.iconLabel(key), 11,
                        sel ? EP_BLUE : EP_GRAY, sel);
                nm.setGravity(Gravity.CENTER);
                nm.setSingleLine(true);
                cell.addView(nm);
                cell.setClickable(true); cell.setFocusable(true);
                cell.setContentDescription("图标" + EntryPageLogic.iconLabel(key));
                cell.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
                cell.setOnClickListener(v -> { st.addIcon = key; renderAddCategory(st); });
                row.addView(cell, new LinearLayout.LayoutParams(0, dp(68), 1));
            }
            grid.addView(row);
        }
        rightScroll.addView(grid);
        body.addView(rightScroll, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        col.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        // v36: bottom fixed save bar — always visible, keyboard or not.
        LinearLayout saveBar = new LinearLayout(this);
        saveBar.setOrientation(LinearLayout.VERTICAL);
        saveBar.setBackgroundColor(EP_BG);
        saveBar.setPadding(dp(16), dp(10), dp(16), dp(14));
        final Button saveBtn = baseButton("保存");
        saveBtn.setTextSize(15);
        saveBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        saveBtn.setPadding(0, 0, 0, 0);
        saveBtn.setContentDescription("保存分类");
        saveBtn.setOnClickListener(v -> saveNewCategory(st));
        st.addSaveBtn = saveBtn;
        saveBar.addView(saveBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(EntryPageLogic.ADD_SAVE_BTN_DP)));
        col.addView(saveBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(EntryPageLogic.ADD_SAVE_BAR_DP)));
        updateAddSaveButtons(st, save, saveBtn);
        st.root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Empty name: both saves disabled with the reason on the button. */
    private void updateAddSaveButtons(EntryState st, Button top, Button bottom) {
        boolean on = EntryPageLogic.addSaveEnabled(st.addName, st.addBatch);
        if (top != null) {
            top.setEnabled(on);
            top.setTextColor(on ? EP_BLUE : EP_GRAY);
            top.setAlpha(on ? 1f : 0.45f);
        }
        if (bottom != null) {
            bottom.setEnabled(on);
            bottom.setText(on ? "保存" : "先填名称，再保存");
            bottom.setTextColor(on ? Color.WHITE : EP_GRAY);
            bottom.setBackground(rippleBg(on ? EP_BLUE : EP_CARD, 0, DesignTokens.RADIUS_CONTROL_DP));
        }
    }

    private void saveNewCategory(final EntryState st) {
        boolean income = st.addIncome;
        String key = income ? EntryPageLogic.KEY_CUSTOM_IN : EntryPageLogic.KEY_CUSTOM_OUT;
        String text = customCatsText(income);
        if (st.addParent == null) {
            String name = EntryPageLogic.cleanName(st.addName);
            if (name.isEmpty()) { toast("请填分类名称"); return; }
            for (EntryPageLogic.Group gr : entryGroups(income))
                if (gr.name.equals(name)) { toast("已有同名一级分类"); return; }
            String updated = EntryPageLogic.addCustom(text, name, "", st.addIcon);
            if (updated == null) { toast("已有同名一级分类"); return; }
            setSetting(key, updated);
            st.manageIncome = income;
            st.manageExpanded = name;
            toast("已添加「" + name + "」");
            renderCategoryManage(st);
            return;
        }
        List<String> names = st.addBatch
                ? EntryPageLogic.parseBatchNames(st.addName)
                : new ArrayList<>();
        if (!st.addBatch) {
            String name = EntryPageLogic.cleanName(st.addName);
            if (!name.isEmpty()) names.add(name);
        }
        if (names.isEmpty()) { toast("请填分类名称"); return; }
        int added = 0, dup = 0;
        java.util.Set<String> existing = new java.util.HashSet<>();
        for (EntryPageLogic.Group gr : entryGroups(income))
            if (gr.name.equals(st.addParent))
                for (EntryPageLogic.Sub sub : gr.subs) existing.add(sub.name);
        for (String name : names) {
            if (existing.contains(EntryPageLogic.cleanName(name))) { dup++; continue; }
            String updated = EntryPageLogic.addCustom(text, st.addParent, name, st.addIcon);
            if (updated == null) dup++;
            else { text = updated; added++; }
        }
        if (added == 0) { toast("已有同名子类"); return; }
        setSetting(key, text);
        st.manageIncome = income;
        st.manageExpanded = st.addParent;
        toast(dup > 0 ? "已添加 " + added + " 个，跳过重复 " + dup + " 个"
                : "已添加 " + added + " 个子类");
        renderCategoryManage(st);
    }

    // ---- keyboard settings (gear on entry page) ----
    private void renderKeyboardSettings(final EntryState st) {
        st.subpage = 2;
        st.root.removeAllViews();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(EP_BG);
        View back = iconTouch(IconView.BACK, Color.WHITE, "返回");
        back.setOnClickListener(v -> renderEntryMain(st));
        col.addView(epTopBar(back, epText("记账键盘", 16, Color.WHITE, true), null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(6), dp(16), dp(40));
        TextView previewLabel = epText("工具条预览", 13, EP_GRAY, true);
        previewLabel.setPadding(dp(4), dp(6), 0, dp(6));
        box.addView(previewLabel);
        LinearLayout preview = new LinearLayout(this);
        preview.setOrientation(LinearLayout.VERTICAL);
        preview.setBackground(rounded(EP_CARD, 0, DesignTokens.RADIUS_DIALOG_DP));
        preview.setPadding(dp(6), dp(6), dp(6), dp(6));
        FrameLayout previewFrame = new FrameLayout(this);
        previewFrame.addView(buildEntryToolbar(st));
        View previewBlock = new View(this);
        previewBlock.setClickable(true);
        previewBlock.setContentDescription("工具条预览");
        previewFrame.addView(previewBlock, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        preview.addView(previewFrame);
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        previewLp.bottomMargin = dp(14);
        box.addView(preview, previewLp);
        for (int i = 0; i < EntryPageLogic.KB_KEYS.length; i++) {
            final String key = EntryPageLogic.KB_KEYS[i];
            String label = EntryPageLogic.KB_LABELS[i];
            boolean on = settingBool(key, EntryPageLogic.kbDefault(key));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(4), dp(14), dp(4));
            row.setMinimumHeight(dp(54));
            row.setBackgroundColor(Color.TRANSPARENT); // v37 paper row
            row.addView(epText(label, 15, Color.WHITE, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Button sw = baseButton(on ? "●  " : "  ●");
            sw.setTextSize(15);
            sw.setTextColor(Color.WHITE);
            sw.setGravity(on ? Gravity.END | Gravity.CENTER_VERTICAL
                    : Gravity.START | Gravity.CENTER_VERTICAL);
            sw.setPadding(dp(6), 0, dp(6), 0);
            sw.setBackground(rippleBg(on ? EP_BLUE : EP_KEY, 0, DesignTokens.RADIUS_DIALOG_DP));
            sw.setContentDescription(label + (on ? "开" : "关"));
            sw.setOnClickListener(v -> {
                setSetting(key, on ? "0" : "1");
                renderKeyboardSettings(st);
            });
            row.addView(sw, new LinearLayout.LayoutParams(dp(DesignTokens.SWITCH_W_DP), dp(DesignTokens.SWITCH_H_DP)));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(8);
            box.addView(row, rowLp);
        }
        TextView note = epText("开关控制记账页工具条胶囊的显隐；"
                + "资产管理、账单时间、优惠、来源、标签、收款方/标题打开后会多出对应胶囊。",
                12, EP_GRAY, false);
        note.setPadding(dp(4), dp(6), dp(4), 0);
        note.setLineSpacing(0, 1.35f);
        box.addView(note);
        sv.addView(box);
        col.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        st.root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void styleTab(Button b, boolean selected) {
        b.setTextColor(selected ? C_PRIMARY_TEXT : C_MUTED);
        b.setTypeface(selected ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT);
        b.setTextSize(17);
        if (selected) {
            android.graphics.drawable.LayerDrawable layers =
                    new android.graphics.drawable.LayerDrawable(
                            new android.graphics.drawable.Drawable[]{
                                    rounded(Color.TRANSPARENT, 0, 0),
                                    rounded(C_PRIMARY_TEXT, 0, DesignTokens.RADIUS_PILL_DP)});
            layers.setLayerInset(1, dp(16), dp(44), dp(16), 0);
            b.setBackground(layers);
        } else {
            b.setBackground(rippleBg(Color.TRANSPARENT, 0, 0));
        }
    }
    private void styleSeg(Button b, boolean selected, int color) {
        if (selected) {
            b.setTextColor(Color.WHITE);
            b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            b.setBackground(rippleBg(color, 0, DesignTokens.RADIUS_CONTROL_DP));
        } else {
            b.setTextColor(C_MUTED);
            b.setTypeface(Typeface.DEFAULT);
            b.setBackground(rippleBg(Color.TRANSPARENT, C_BORDER, DesignTokens.RADIUS_CONTROL_DP));
        }
    }

    private interface CategoryPickCallback { void onPick(String category); }

    /** Grouped two-level category picker (scrollable dialog). */
    private void showCategoryPicker(boolean income, String current, CategoryPickCallback cb) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(8), dp(16), dp(12));
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(income ? "选择收入分类" : "选择支出分类")
                .create();

        // legacy/current category not in the new taxonomy stays selectable
        if (current != null && !current.isEmpty()
                && !CategoryLogic.isValidForDirection(current, income)) {
            list.addView(categoryRow(current + "（当前）", current, true, dialog, cb));
            list.addView(divider());
        }

        java.util.List<String> recentCats = UiLogic.recentCategories(
                recentCategoryHistory(income),
                income ? CategoryLogic.incomeCategories()
                        : CategoryLogic.expenseCategories(),
                UiLogic.RECENT_CATEGORY_LIMIT);
        if (!recentCats.isEmpty()) {
            TextView recentHead = text("最近使用", 13, C_MUTED, true);
            recentHead.setPadding(dp(4), dp(6), 0, dp(4));
            list.addView(recentHead);
            for (String c : recentCats) {
                list.addView(categoryRow(
                        EntryPageLogic.displayCategory(income, c,
                                customCatsText(income), catOrderText(income)),
                        c, c.equals(current), dialog, cb));
            }
            list.addView(divider());
        }

        // v23: picker follows the display taxonomy (27 expense / 14 income
        // groups incl. custom), stored values unchanged underneath.
        for (EntryPageLogic.Group group : entryGroups(income)) {
            if (!group.hasSubs()) {
                list.addView(categoryRow(groupLabel(income, group), group.storedSingle,
                        group.storedSingle.equals(current), dialog, cb));
            } else {
                TextView head = text(groupLabel(income, group), 13, C_MUTED, true);
                head.setPadding(dp(4), dp(14), 0, dp(4));
                list.addView(head);
                for (EntryPageLogic.Sub sub : group.subs) {
                    list.addView(categoryRow(sub.name, sub.stored,
                            sub.stored.equals(current), dialog, cb));
                }
            }
        }
        TextView specialHead = text("不计入收支（转账类）", 13, C_MUTED, true);
        specialHead.setPadding(dp(4), dp(14), 0, dp(4));
        list.addView(specialHead);
        for (String c : CategoryLogic.SPECIAL_CATEGORIES) {
            list.addView(categoryRow(c, c, c.equals(current), dialog, cb));
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        dialog.setView(sv);
        dialog.show();
    }

    private View categoryRow(String label, final String stored, boolean selected,
                             final AlertDialog dialog, final CategoryPickCallback cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        row.setMinimumHeight(dp(56));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(rippleBg(selected ? C_PRIMARY_SOFT : Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
        row.addView(iconCircle(stored, 34));
        TextView name = text(label, 15, selected ? C_PRIMARY_TEXT : C_INK, selected);
        name.setPadding(dp(11), 0, 0, 0);
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (selected) row.addView(text("✓", 16, C_PRIMARY_TEXT, true));
        row.setOnClickListener(v -> { cb.onPick(stored); dialog.dismiss(); });
        return row;
    }

    // ---------------- 导入 ----------------

    /** v27 collapsible import group: header row toggles the cards. */
    private View importGroup(String title, String subtitle, View... cards) {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(dp(52));
        head.setPadding(dp(4), dp(6), dp(4), 0);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 16, C_INK, true));
        texts.addView(text(subtitle, 12, C_MUTED, false));
        head.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final boolean[] open = {UsabilityLogic.importGroupDefaultExpanded(title)};
        final TextView arrow = text(open[0] ? "收起 ⌃" : "展开 ⌄", 13, C_PRIMARY_TEXT, false);
        head.addView(arrow);
        head.setClickable(true); head.setFocusable(true);
        head.setContentDescription(title + (open[0] ? "，点此收起" : "，点此展开"));
        group.addView(head);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        for (View c : cards) body.addView(c);
        body.setVisibility(open[0] ? View.VISIBLE : View.GONE);
        group.addView(body);
        head.setOnClickListener(v -> {
            open[0] = !open[0];
            body.setVisibility(open[0] ? View.VISIBLE : View.GONE);
            arrow.setText(open[0] ? "收起 ⌃" : "展开 ⌄");
            head.setContentDescription(title + (open[0] ? "，点此收起" : "，点此展开"));
        });
        return group;
    }

    private View buildImportPage() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(C_BG);
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(16), dp(8), dp(16), dp(DesignTokens.FAB_CLEARANCE_DP));
        sv.addView(ll);

        // status card (v6): is auto-recording actually on?
        LinearLayout statusCard = card();
        statusCard.addView(sectionTitle("自动记录状态"));
        statusNotif = text("", 15, C_INK, false);
        statusCard.addView(statusNotif);
        statusNotifBtn = primaryButton("去开启通知使用权");
        statusNotifBtn.setOnClickListener(v -> openNotifListenerSettings());
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = dp(8);
        statusNotifBtn.setLayoutParams(btnLp);
        statusCard.addView(statusNotifBtn);
        statusBattery = text("", 15, C_INK, false);
        statusBattery.setPadding(0, dp(10), 0, 0);
        statusCard.addView(statusBattery);
        statusBatteryBtn = secondaryButton("申请电池不限制（系统弹窗点允许）");
        statusBatteryBtn.setOnClickListener(v -> openBatterySettings());
        LinearLayout.LayoutParams btnLp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp2.topMargin = dp(8);
        statusBatteryBtn.setLayoutParams(btnLp2);
        statusCard.addView(statusBatteryBtn);
        TextView autostart = text(StatusLogic.AUTOSTART_GUIDANCE,
                13, C_MUTED, false);
        autostart.setPadding(0, dp(10), 0, 0);
        autostart.setLineSpacing(0, 1.35f);
        statusCard.addView(autostart);
        statusLogLine = text("", 13, C_MUTED, false);
        statusLogLine.setPadding(0, dp(8), 0, 0);
        statusLogLine.setLineSpacing(0, 1.35f);
        statusCard.addView(statusLogLine);
        statusListenerLine = text("", 13, C_MUTED, false);
        statusListenerLine.setPadding(0, dp(8), 0, 0);
        statusListenerLine.setLineSpacing(0, 1.35f);
        statusCard.addView(statusListenerLine);

        // ① notification auto-recording
        LinearLayout notifCard = card();
        notifCard.addView(sectionTitle("① 通知自动记录"));
        TextView t1 = text("开好三件事，付款收款就会自动记：\n"
                + "· 上面状态卡两项变绿（通知使用权 + 电池不限制）；\n"
                + "· 微信开「通知显示消息详情」，支付宝允许通知；\n"
                + "· OPPO 耗电管理里自启动/关联启动/后台活动都开。\n"
                + "通知不带对方名字时先标「待填」，银行卡动账通知或月底导入账单会自动补上，不会重复记。",
                14, C_INK, false);
        t1.setLineSpacing(0, 1.4f);
        notifCard.addView(t1);
        Button bNotif = secondaryButton("打开通知使用权设置");
        bNotif.setOnClickListener(v -> openNotifListenerSettings());
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = dp(12);
        bNotif.setLayoutParams(lp1);
        notifCard.addView(bNotif);

        // ② bill file import
        LinearLayout fileCard = card();
        fileCard.addView(sectionTitle("② 导入历史账单文件"));
        TextView t2 = text("③ 账单文件（字段最全最准，适合月底补全）\n"
                + "微信导出：我 → 服务 → 钱包 → 账单 → 右上角「常见问题」→ 下载账单 → 选时间范围 → 邮箱收文件；\n"
                + "支付宝导出：我的 → 账单 → 右上角「…」→ 开具交易流水证明/下载账单 → 选时间范围。\n"
                + "拿到文件后：点下面按钮选 .csv/.zip，或在文件管理器/邮箱里长按文件「分享 → 聚合账单」直达导入。\n"
                + "微信 zip 带解压密码（微信会单独发密码）：App 解不了带密码的 zip，先解压再选里面的 csv；无密码 zip 可直导。\n"
                + "导入时同来源、同金额、同方向、15 分钟内的「待填」记录会被账单里的名字补全，不会多记一笔。",
                14, C_INK, false);
        t2.setLineSpacing(0, 1.4f);
        fileCard.addView(t2);
        Button bFile = primaryButton("选择账单文件导入（.csv / .zip）");
        importBtn = bFile;
        bFile.setOnClickListener(v -> {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("*/*");
            try {
                startActivityForResult(it, REQ_PICK_FILE);
            } catch (Exception e) {
                toast("无法打开文件选择器");
            }
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(12);
        bFile.setLayoutParams(lp2);
        fileCard.addView(bFile);
        importResult = text("", 14, C_PRIMARY_TEXT, false);
        importResult.setVisibility(View.GONE);
        importResult.setTextIsSelectable(true);
        importResult.setPadding(0, dp(12), 0, 0);
        importResult.setLineSpacing(0, 1.35f);
        fileCard.addView(importResult);

        // ③ notification log
        LinearLayout logCard = card();
        logCard.addView(sectionTitle("③ 自动记账记录（出问题时看）"));
        TextView t3 = text("最近 50 条，含没识别出金额的，每条带来源 App 包名。"
                + "如果某笔收付没自动记上，把这里的原文发我，我按真实格式校准解析规则。",
                13, C_MUTED, false);
        t3.setLineSpacing(0, 1.35f);
        logCard.addView(t3);
        LinearLayout logBtns = new LinearLayout(this);
        logBtns.setOrientation(LinearLayout.HORIZONTAL);
        logBtns.setPadding(0, dp(10), 0, dp(4));
        Button bRefreshLog = secondaryButton("刷新日志");
        bRefreshLog.setOnClickListener(v -> { refreshLog(); refreshStatus(); });
        logBtns.addView(bRefreshLog, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        View gap = new View(this);
        logBtns.addView(gap, new LinearLayout.LayoutParams(dp(10), 1));
        Button bClearLog = secondaryButton("清空日志");
        bClearLog.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("清空通知日志？")
                .setMessage("清空后无法恢复，校准解析规则要靠这些原文。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    PayNotificationListener.clearLog(this);
                    refreshLog(); refreshStatus(); toast("已清空");
                }).show());
        logBtns.addView(bClearLog, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        logCard.addView(logBtns);
        notifLog = text("", 12, C_MUTED, false);
        notifLog.setTypeface(Typeface.MONOSPACE);
        notifLog.setPadding(0, dp(8), 0, dp(4));
        notifLog.setLineSpacing(0, 1.3f);
        notifLog.setTextIsSelectable(true);
        logCard.addView(notifLog);

        // ④ accessibility recognition prototype (v9)
        LinearLayout a11yCard = card();
        a11yCard.addView(sectionTitle("④ 补收款方（可选，进阶）"));
        a11yStatus = text("", 15, C_INK, false);
        a11yStatus.setLineSpacing(0, 1.35f);
        a11yCard.addView(a11yStatus);
        a11yBtn = primaryButton("去开启无障碍识别");
        a11yBtn.setOnClickListener(v -> openAccessibilitySettings());
        LinearLayout.LayoutParams lpA = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpA.topMargin = dp(8);
        a11yBtn.setLayoutParams(lpA);
        a11yCard.addView(a11yBtn);
        TextView t4 = text("微信/支付宝付款通知不带收款方，只能先记金额标「待填收款方」。"
                + "这个原型只读微信/支付宝支付成功页上的商户名和金额，自动补上收款方和分类"
                + "（分类先按你以前给这个商户改过的来，没有再按商户名推断）。\n"
                + "· 只能你本人在系统无障碍设置里开启，我替你开不了；\n"
                + "· 只看微信和支付宝，只认带「支付成功」等信号的页面，不读聊天内容，"
                + "密码页不解析、不存原文，也不模拟点击；\n"
                + "· 数据只存本机。微信可能屏蔽支付页的无障碍读取，这正是原型要验证的："
                + "付一笔后在成功页停留两秒，回来看看明细和下面诊断日志。",
                14, C_INK, false);
        t4.setLineSpacing(0, 1.4f);
        t4.setPadding(0, dp(10), 0, 0);
        a11yCard.addView(t4);
        LinearLayout a11yBtns = new LinearLayout(this);
        a11yBtns.setOrientation(LinearLayout.HORIZONTAL);
        a11yBtns.setPadding(0, dp(10), 0, dp(4));
        Button bRefreshA11y = secondaryButton("刷新诊断日志");
        bRefreshA11y.setOnClickListener(v -> refreshA11y());
        a11yBtns.addView(bRefreshA11y, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        View gapA = new View(this);
        a11yBtns.addView(gapA, new LinearLayout.LayoutParams(dp(10), 1));
        Button bClearA11y = secondaryButton("清空诊断日志");
        bClearA11y.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("清空诊断日志？")
                .setMessage("清空后无法恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    PayAccessibilityService.clearLog(this);
                    refreshA11y(); toast("已清空");
                }).show());
        a11yBtns.addView(bClearA11y, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        a11yCard.addView(a11yBtns);
        a11yLog = text("", 12, C_MUTED, false);
        a11yLog.setTypeface(Typeface.MONOSPACE);
        a11yLog.setPadding(0, dp(8), 0, dp(4));
        a11yLog.setLineSpacing(0, 1.3f);
        a11yLog.setTextIsSelectable(true);
        a11yCard.addView(a11yLog);

        // ⑤ v32 bill-page accessibility scan (main route)
        LinearLayout scanCard = card();
        scanCard.addView(sectionTitle("⑤ 账单页扫描（推荐）"));
        TextView t5 = text(BillScanParser.ROUTES_TEXT + "\n\n"
                + "怎么用：① 点下面开启扫描模式（默认关）；② 无障碍没开的话去系统设置手动开启"
                + "「聚合账单支付识别」（只能你本人开，我替你开不了）；"
                + "③ 打开微信「服务→钱包→账单」或支付宝「我的→账单」列表，慢慢手动下滑；"
                + "④ 回到这里看预览，逐行核对后确认入库。\n"
                + "边界说清：只在扫描模式开着、且你在微信/支付宝时才读当前页文字；"
                + "不模拟点击滑动（下滑要你手动），密码页跳过，不读聊天，诊断只记节点数和行数。"
                + "页面若屏蔽无障碍（节点 0）会如实提示，改用截图或文件。扫完记得关扫描模式。",
                14, C_INK, false);
        t5.setLineSpacing(0, 1.4f);
        scanCard.addView(t5);
        scanStatus = text("", 14, C_INK, false);
        scanStatus.setLineSpacing(0, 1.35f);
        scanStatus.setPadding(0, dp(10), 0, 0);
        scanCard.addView(scanStatus);
        scanToggleBtn = primaryButton("开启账单扫描模式");
        scanToggleBtn.setOnClickListener(v -> {
            boolean on = !ScanStore.isEnabled(this);
            ScanStore.setEnabled(this, on);
            refreshScanStatus();
            toast(on ? "扫描模式已开：去微信/支付宝账单列表手动下滑"
                    : "扫描模式已关");
        });
        LinearLayout.LayoutParams lpS = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpS.topMargin = dp(12);
        scanToggleBtn.setLayoutParams(lpS);
        scanCard.addView(scanToggleBtn);
        LinearLayout scanBtns = new LinearLayout(this);
        scanBtns.setOrientation(LinearLayout.HORIZONTAL);
        scanBtns.setPadding(0, dp(10), 0, dp(4));
        scanPreviewBtn = secondaryButton("看扫描预览");
        scanPreviewBtn.setOnClickListener(v -> showScanPreview());
        scanBtns.addView(scanPreviewBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        View gapS = new View(this);
        scanBtns.addView(gapS, new LinearLayout.LayoutParams(dp(10), 1));
        Button bClearScan = secondaryButton("清空待确认");
        bClearScan.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("清空扫描待确认？")
                .setMessage("只清还没入库的扫描预览，已入库账单不受影响。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    ScanStore.clear(this); refreshScanStatus(); toast("已清空");
                }).show());
        scanBtns.addView(bClearScan, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        scanCard.addView(scanBtns);

        // ⑥ v33 screenshot entry: bundled offline OCR (PP-OCRv4 +
        // ONNX Runtime, MIT/Apache only; see 关于→第三方许可）.
        LinearLayout shotCard = card();
        shotCard.addView(sectionTitle("⑥ 截图录入（离线 OCR）"));
        TextView t6 = text("选微信/支付宝账单截图（可多选），或在相册里「分享 → 聚合账单」，"
                + "软件会在本机离线识别截图文字，解析成账单行进预览页逐行核对入库；"
                + "识别全程不联网，截图不出手机。\n"
                + "识别可能出错：缺时间/方向不明的行会标黄，入库前请核对。"
                + "也可以把识别文字粘贴到下面手动解析（比如微信长按图片提取文字后复制）。",
                14, C_INK, false);
        t6.setLineSpacing(0, 1.4f);
        shotCard.addView(t6);
        Button bShots = primaryButton("选择账单截图（可多选）");
        bShots.setOnClickListener(v -> {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("image/*");
            it.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try { startActivityForResult(it, REQ_PICK_SHOTS); }
            catch (Exception e) { toast("无法打开图片选择器"); }
        });
        LinearLayout.LayoutParams lp6 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp6.topMargin = dp(12);
        bShots.setLayoutParams(lp6);
        shotCard.addView(bShots);
        shotPreviewBox = new LinearLayout(this);
        shotPreviewBox.setOrientation(LinearLayout.VERTICAL);
        shotPreviewBox.setPadding(0, dp(10), 0, 0);
        shotCard.addView(shotPreviewBox);
        shotTextInput = input("粘贴识别文字，一行一笔：商户 -12.00 12月18日 12:30", "");
        shotTextInput.setSingleLine(false);
        shotTextInput.setMinLines(3);
        shotTextInput.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams lp6b = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp6b.topMargin = dp(12);
        shotTextInput.setLayoutParams(lp6b);
        shotCard.addView(shotTextInput);
        LinearLayout shotBtns = new LinearLayout(this);
        shotBtns.setOrientation(LinearLayout.HORIZONTAL);
        shotBtns.setPadding(0, dp(10), 0, dp(4));
        Button bParseShot = secondaryButton("解析文字到预览（微信）");
        bParseShot.setOnClickListener(v -> parseShotText(BillScanParser.SRC_WECHAT));
        shotBtns.addView(bParseShot, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        View gap6 = new View(this);
        shotBtns.addView(gap6, new LinearLayout.LayoutParams(dp(10), 1));
        Button bParseShot2 = secondaryButton("解析文字到预览（支付宝）");
        bParseShot2.setOnClickListener(v -> parseShotText(BillScanParser.SRC_ALIPAY));
        shotBtns.addView(bParseShot2, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        shotCard.addView(shotBtns);

        // ⑦ v35 suspect-duplicate cleanup + missed-entry self-check.
        // Born from the 2026-12-21 screenshot: one ¥60.30 payment
        // recorded four times under 服务通知/群名/正在加载 titles.
        LinearLayout dupCard = card();
        dupCard.addView(sectionTitle("⑦ 疑似重复清理 / 漏记自查"));
        TextView t7 = text("同一笔付款被无障碍在不同页面重复识别时，会出现同日同额多笔、"
                + "标题是「服务通知」「正在加载」或群名的假账。这里按同日同额分组列出，"
                + "标好建议保留的一笔，其余一键删除（可撤销）；不会自动删任何账。"
                + "同额短时间内的第二次识别现在先进「疑似重复待确认」，真付了第二笔在这里点保留入账。\n"
                + "漏记自查把最近通知日志和账单逐条对照：哪条没记、为什么没记，一眼能看清。",
                14, C_INK, false);
        t7.setLineSpacing(0, 1.4f);
        dupCard.addView(t7);
        LinearLayout dupBtns = new LinearLayout(this);
        dupBtns.setOrientation(LinearLayout.HORIZONTAL);
        dupBtns.setPadding(0, dp(10), 0, dp(4));
        Button bDup = primaryButton("疑似重复清理");
        bDup.setOnClickListener(v -> showDupCleanup());
        dupBtns.addView(bDup, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        View gap7 = new View(this);
        dupBtns.addView(gap7, new LinearLayout.LayoutParams(dp(10), 1));
        Button bMiss = secondaryButton("漏记自查");
        bMiss.setOnClickListener(v -> showMissCheck());
        dupBtns.addView(bMiss, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        dupCard.addView(dupBtns);

        // v27: fold the import page into three groups so first-time
        // users see 状态 + 导入, and logs/tools stay one tap away.
        ll.addView(importGroup("自动记账状态", "开没开、还活着没",
                statusCard, notifCard));
        ll.addView(importGroup("扫描录入", "账单页扫描 / 截图 / 历史账单文件",
                scanCard, shotCard, fileCard));
        ll.addView(importGroup("日志工具", "出问题时看，平时不用管",
                dupCard, logCard, a11yCard));

        return sv;
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            toast("打开设置失败，请到系统设置→无障碍里手动开启「聚合账单支付识别（原型）」");
        }
    }

    private void refreshA11y() {
        if (a11yStatus == null) return;
        boolean on = StatusLogic.isComponentEnabled(
                Settings.Secure.getString(getContentResolver(), "enabled_accessibility_services"),
                getPackageName(), PayAccessibilityService.class.getName());
        a11yStatus.setText(StatusLogic.accessibilityLineText(on));
        a11yStatus.setTextColor(on ? C_INCOME : C_WARN);
        if (a11yBtn != null) {
            a11yBtn.setVisibility(on ? View.GONE : View.VISIBLE);
            a11yBtn.setEnabled(!on);
        }
        if (a11yLog != null) a11yLog.setText(PayAccessibilityService.logAsText(this));
    }

    // ---------------- v32 账单扫描录入 ----------------

    private void refreshScanStatus() {
        if (scanStatus == null) return;
        boolean a11yOn = StatusLogic.isComponentEnabled(
                Settings.Secure.getString(getContentResolver(), "enabled_accessibility_services"),
                getPackageName(), PayAccessibilityService.class.getName());
        scanStatus.setText(ScanStore.statusText(this, a11yOn));
        boolean on = ScanStore.isEnabled(this);
        scanStatus.setTextColor(on && a11yOn ? C_INCOME : C_WARN);
        if (scanToggleBtn != null) {
            scanToggleBtn.setText(on ? "关闭账单扫描模式" : "开启账单扫描模式");
        }
        if (scanPreviewBtn != null) {
            scanPreviewBtn.setText("看扫描预览（" + ScanStore.rows(this).size() + " 笔）");
        }
    }

    private void parseShotText(String source) {
        String raw = shotTextInput == null ? "" : shotTextInput.getText().toString();
        if (raw.trim().isEmpty()) { toast("先粘贴识别文字，或对照截图手打几行"); return; }
        String src = BillScanParser.guessSource(raw);
        if (src == null) src = source;
        List<BillScanParser.Row> found = BillScanParser.parseOcrText(
                raw, src, System.currentTimeMillis());
        if (found.isEmpty()) {
            toast("没解析出账单行：每行要有商户和带符号金额，如「第二餐厅 -12.00 12月18日 12:30」");
            return;
        }
        int added = ScanStore.merge(this, found);
        refreshScanStatus();
        toast("解析 " + found.size() + " 笔，新增待确认 " + added + " 笔");
        showScanPreview();
    }

    // ---------------- v35 疑似重复清理 / 漏记自查 ----------------

    private List<MergeLogic.Entry> allEntriesForDup() {
        List<MergeLogic.Entry> out = new ArrayList<>();
        for (DbHelper.Tx t : db.list(null, 0)) {
            MergeLogic.Entry e = new MergeLogic.Entry(t.source, t.amountCents,
                    t.direction, t.title, t.ts, t.category, t.note);
            e.id = t.id;
            out.add(e);
        }
        return out;
    }

    private String dupRowText(MergeLogic.Entry e, boolean keeper) {
        return (keeper ? "保留 · " : "删除 · ")
                + (e.title == null || e.title.isEmpty() ? "（无标题）" : e.title)
                + "\n" + DF_FULL.format(new Date(e.ts)) + " · " + e.source
                + " · " + e.direction + " " + money(e.amountCents)
                + (e.category == null || e.category.isEmpty()
                        ? "" : " · " + e.category);
    }

    /** Delete entries, offer undo restoring every deleted row. */
    private void deleteEntriesWithUndo(List<MergeLogic.Entry> victims,
                                       String msg) {
        List<DbHelper.Tx> backups = new ArrayList<>();
        for (MergeLogic.Entry e : victims) {
            DbHelper.Tx t = db.getById(e.id);
            if (t != null) backups.add(copyTx(t));
        }
        for (DbHelper.Tx t : backups) db.delete(t.id);
        refreshOverview(); refreshDetail();
        long deletedAt = System.currentTimeMillis();
        showUndoBar(msg, () -> {
            if (!UsabilityLogic.undoStillValid(deletedAt,
                    System.currentTimeMillis())) return;
            for (DbHelper.Tx t : backups) insertTxFull(t);
            refreshOverview(); refreshDetail();
            toast("已恢复 " + backups.size() + " 笔");
            showDupCleanup();
        });
    }

    private void showDupCleanup() {
        List<DupGuardLogic.Group> groups =
                DupGuardLogic.suspectGroups(allEntriesForDup());
        List<MergeLogic.Entry> pending = PendingDupStore.rows(this);
        LinearLayout box = new LinearLayout(this);

        LinearLayout head = card();
        head.addView(sectionTitle("疑似重复 " + groups.size() + " 组"
                + (pending.isEmpty() ? "" : " · 待确认 " + pending.size() + " 笔")));
        TextView intro = text(groups.isEmpty() && pending.isEmpty()
                ? "没发现疑似重复：同日同额多笔且标题像服务通知/群名/正在加载的，"
                        + "或同额三笔以上的，才会列在这里。正常同额两笔不会被误报。"
                : "每组标了建议保留的一笔（真商户、分类具体的优先），其余是疑似假账。"
                        + "删除前请核对；删错了点撤销条能恢复。不会自动删任何账。",
                14, C_INK, false);
        intro.setLineSpacing(0, 1.4f);
        head.addView(intro);
        if (!groups.isEmpty()) {
            Button bAll = primaryButton("一键清理全部疑似组（每组保留一笔）");
            LinearLayout.LayoutParams lpAll = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lpAll.topMargin = dp(12);
            bAll.setLayoutParams(lpAll);
            bAll.setOnClickListener(v -> {
                List<MergeLogic.Entry> victims = new ArrayList<>();
                for (DupGuardLogic.Group g : groups) {
                    for (MergeLogic.Entry e : g.entries) {
                        if (e != g.keeper) victims.add(e);
                    }
                }
                new AlertDialog.Builder(this)
                        .setTitle("清理 " + victims.size() + " 笔疑似假账？")
                        .setMessage("每组保留标「保留」的一笔，其余删除。删完可撤销。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("清理", (d, w) -> {
                            deleteEntriesWithUndo(victims,
                                    "已清理 " + victims.size() + " 笔疑似假账");
                            showDupCleanup();
                        }).show();
            });
            head.addView(bAll);
        }
        box.addView(head);

        for (DupGuardLogic.Group g : groups) {
            LinearLayout c = card();
            c.addView(sectionTitle(g.source + " " + g.direction + " "
                    + money(g.amountCents) + " × " + g.entries.size() + " 笔"));
            for (MergeLogic.Entry e : g.entries) {
                boolean keeper = e == g.keeper;
                TextView row = text(dupRowText(e, keeper), 14,
                        keeper ? C_INCOME : C_WARN, false);
                row.setLineSpacing(0, 1.35f);
                row.setPadding(0, dp(4), 0, dp(4));
                c.addView(row);
            }
            Button bClean = secondaryButton("保留一笔，删其余 "
                    + (g.entries.size() - 1) + " 笔");
            LinearLayout.LayoutParams lpC = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lpC.topMargin = dp(8);
            bClean.setLayoutParams(lpC);
            bClean.setOnClickListener(v -> {
                List<MergeLogic.Entry> victims = new ArrayList<>();
                for (MergeLogic.Entry e : g.entries) {
                    if (e != g.keeper) victims.add(e);
                }
                deleteEntriesWithUndo(victims,
                        "已删 " + victims.size() + " 笔疑似假账");
                showDupCleanup();
            });
            c.addView(bClean);
            box.addView(c);
        }

        if (!pending.isEmpty()) {
            LinearLayout c = card();
            c.addView(sectionTitle("疑似重复待确认（未入账）"));
            TextView note = text("同额短时间内已有一笔，这些第二次识别先没入账。"
                    + "多半是同一笔在不同页面被重复看到，点忽略；"
                    + "若真付了第二笔同额，点保留入账。",
                    13, C_MUTED, false);
            note.setLineSpacing(0, 1.35f);
            c.addView(note);
            for (int i = 0; i < pending.size(); i++) {
                final int idx = i;
                MergeLogic.Entry e = pending.get(i);
                TextView row = text(dupRowText(e, false).substring(5), 14,
                        C_WARN, false);
                row.setLineSpacing(0, 1.35f);
                row.setPadding(0, dp(8), 0, dp(2));
                c.addView(row);
                LinearLayout btns = new LinearLayout(this);
                btns.setOrientation(LinearLayout.HORIZONTAL);
                Button bKeep = secondaryButton("保留入账");
                bKeep.setOnClickListener(v -> {
                    List<MergeLogic.Entry> cur = PendingDupStore.rows(this);
                    if (idx < cur.size()) {
                        MergeLogic.Entry p = cur.remove(idx);
                        PendingDupStore.save(this, cur);
                        db.insert(p.source, p.amountCents, p.direction,
                                p.title, p.ts, p.category,
                                (p.note == null ? "" : p.note)
                                        + "（疑似重复待确认中手动保留）");
                        refreshOverview(); refreshDetail();
                        toast("已入账 " + money(p.amountCents));
                    }
                    showDupCleanup();
                });
                btns.addView(bKeep, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                View gap = new View(this);
                btns.addView(gap, new LinearLayout.LayoutParams(dp(10), 1));
                Button bIgnore = secondaryButton("忽略");
                bIgnore.setOnClickListener(v -> {
                    List<MergeLogic.Entry> cur = PendingDupStore.rows(this);
                    if (idx < cur.size()) cur.remove(idx);
                    PendingDupStore.save(this, cur);
                    showDupCleanup();
                });
                btns.addView(bIgnore, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                c.addView(btns);
            }
            Button bIgnoreAll = textButton("全部忽略待确认");
            bIgnoreAll.setOnClickListener(v -> {
                PendingDupStore.clear(this);
                toast("已忽略全部待确认");
                showDupCleanup();
            });
            c.addView(bIgnoreAll);
            box.addView(c);
        }
        showOverlay("疑似重复清理", scrollBox(box));
    }

    /** 漏记自查： recent notification log vs ledger, per-entry verdict. */
    private void showMissCheck() {
        List<PayNotificationListener.LogEntry> logs =
                PayNotificationListener.logEntries(this);
        List<DbHelper.Tx> txs = db.list(null, 0);
        LinearLayout box = new LinearLayout(this);
        LinearLayout head = card();
        head.addView(sectionTitle("漏记自查（最近 " + logs.size() + " 条通知）"));
        TextView intro = text(logs.isEmpty()
                ? "通知日志是空的：监听可能没开或被系统杀了，先看导入页状态卡。"
                        + "日志里没有的付款，软件从没收到过通知，"
                        + "只能靠账单文件导入或手动补。"
                : "逐条对照：通知到了没、识别成交易没、账单里对得上没。"
                        + "「未记账」的把原文发我校准；日志里根本没有的，"
                        + "是通知没到（微信在前台时可能不发系统通知、"
                        + "或监听被杀），用账单文件导入补全最稳。",
                14, C_INK, false);
        intro.setLineSpacing(0, 1.4f);
        head.addView(intro);
        box.addView(head);
        for (PayNotificationListener.LogEntry le : logs) {
            boolean matched = false;
            if (le.cents > 0) {
                for (DbHelper.Tx t : txs) {
                    if (t.amountCents == le.cents
                            && Math.abs(t.ts - le.ts) <= 20L * 60 * 1000) {
                        matched = true;
                        break;
                    }
                }
            }
            LinearLayout c = card();
            String verdict = DupGuardLogic.missReason(le.status, le.cents, matched);
            TextView row = text(DF_FULL.format(new Date(le.ts)) + " · "
                    + (le.label.isEmpty() ? le.source : le.label)
                    + (le.cents > 0 ? " · " + money(le.cents) : "")
                    + " · " + le.status + "\n" + verdict
                    + "\n原文：" + le.raw, 13,
                    matched ? C_INK : C_WARN, false);
            row.setLineSpacing(0, 1.35f);
            row.setTextIsSelectable(true);
            c.addView(row);
            box.addView(c);
        }
        showOverlay("漏记自查", scrollBox(box));
    }

    /** Preview/confirm overlay shared by scan + screenshot text. */
    private void showScanPreview() {
        final List<BillScanParser.Row> rows = ScanStore.rows(this);
        LinearLayout box = new LinearLayout(this);
        if (rows.isEmpty()) {
            LinearLayout c = card();
            c.addView(text("还没有待确认的扫描账单。\n"
                    + "开扫描模式后去微信/支付宝账单列表手动下滑，或在截图录入里粘贴识别文字解析。",
                    14, C_INK, false));
            box.addView(c);
            showOverlay("扫描预览", scrollBox(box));
            return;
        }
        long[] tot = BillScanParser.totals(rows);
        LinearLayout head = card();
        head.addView(sectionTitle("待确认 " + rows.size() + " 笔"));
        TextView sum = text("支出合计 " + money(tot[0]) + " · 收入合计 " + money(tot[1])
                + (tot[2] > 0 ? "\n其中 " + tot[2] + " 笔标黄：缺时间或方向不明，入库前请核对（点行可改）。"
                        : "\n逐行核对后确认入库；与通知「待填」同额同源 15 分钟内的会自动合并补对方，不重复记。"),
                14, tot[2] > 0 ? C_WARN : C_INK, false);
        sum.setLineSpacing(0, 1.4f);
        head.addView(sum);
        Button confirm = primaryButton("确认入库（" + rows.size() + " 笔）");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        confirm.setLayoutParams(lp);
        confirm.setOnClickListener(v -> confirmScanImport(rows));
        head.addView(confirm);
        box.addView(head);

        LinearLayout list = card();
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(
                "yyyy-MM-dd HH:mm", Locale.CHINA);
        for (int i = 0; i < rows.size(); i++) {
            final int idx = i;
            final BillScanParser.Row r = rows.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(56));
            row.setPadding(dp(8), dp(6), dp(8), dp(6));
            if (r.needsCheck()) {
                row.setBackground(rounded(C_DANGER_BG, C_WARN, DesignTokens.RADIUS_CONTROL_DP));
            }
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(text((r.needsCheck() ? "⚠ " : "") + r.title, 15, C_INK, true));
            texts.addView(text(r.source + " · " + r.direction + " · " + f.format(new Date(r.ts))
                    + (r.confidence == 0 ? " · 时间/方向待核对" : r.confidence == 1 ? " · 请核对" : ""),
                    12, C_MUTED, false));
            row.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            boolean income = BillScanParser.DIR_IN.equals(r.direction);
            row.addView(text((income ? "+" : "-") + money(r.amountCents), 15,
                    income ? C_INCOME : C_EXPENSE, true));
            Button del = secondaryButton("删");
            del.setMinWidth(dp(48));
            del.setOnClickListener(v -> {
                rows.remove(idx);
                ScanStore.saveRows(this, rows);
                refreshScanStatus();
                showScanPreview();
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.leftMargin = dp(8);
            del.setLayoutParams(dlp);
            row.addView(del);
            row.setClickable(true);
            row.setFocusable(true);
            row.setContentDescription("编辑扫描行 " + r.title);
            row.setOnClickListener(v -> editScanRow(rows, idx));
            list.addView(row);
            if (i < rows.size() - 1) list.addView(divider());
        }
        box.addView(list);
        showOverlay("扫描预览", scrollBox(box));
    }

    private void editScanRow(final List<BillScanParser.Row> rows, final int idx) {
        final BillScanParser.Row r = rows.get(idx);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(8));
        form.addView(fieldLabel("商户/对方"));
        final EditText etTitle = input("商户/对方", r.title);
        form.addView(etTitle);
        form.addView(fieldLabel("金额（元）"));
        final EditText etAmt = input("金额", String.format(Locale.CHINA, "%.2f", r.amountCents / 100.0));
        etAmt.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        form.addView(etAmt);
        form.addView(fieldLabel("方向（支出/收入）"));
        final EditText etDir = input("支出或收入", r.direction);
        form.addView(etDir);
        form.addView(fieldLabel("时间（yyyy-MM-dd HH:mm）"));
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(
                "yyyy-MM-dd HH:mm", Locale.CHINA);
        final EditText etTs = input("2026-12-18 12:30", f.format(new Date(r.ts)));
        form.addView(etTs);
        form.addView(fieldLabel("来源（微信/支付宝）"));
        final EditText etSrc = input("微信或支付宝", r.source);
        form.addView(etSrc);
        ScrollView sv = new ScrollView(this);
        sv.addView(form);
        new AlertDialog.Builder(this)
                .setTitle("改这一行")
                .setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    String title = etTitle.getText().toString().trim();
                    long cents = parseCents(etAmt.getText().toString());
                    if (title.isEmpty() || cents <= 0) { toast("商户和金额不能为空"); return; }
                    r.title = title;
                    r.amountCents = cents;
                    r.direction = BillScanParser.DIR_IN.equals(etDir.getText().toString().trim())
                            ? BillScanParser.DIR_IN : BillScanParser.DIR_OUT;
                    r.source = BillScanParser.SRC_ALIPAY.equals(etSrc.getText().toString().trim())
                            ? BillScanParser.SRC_ALIPAY : BillScanParser.SRC_WECHAT;
                    try {
                        r.ts = f.parse(etTs.getText().toString().trim()).getTime();
                    } catch (Exception e) { toast("时间格式不对，未改时间"); }
                    r.confidence = 2; // user checked it by hand
                    ScanStore.saveRows(this, rows);
                    refreshScanStatus();
                    showScanPreview();
                }).show();
    }

    private void confirmScanImport(List<BillScanParser.Row> rows) {
        int inserted = 0, merged = 0, dup = 0;
        for (BillScanParser.Row r : rows) {
            String cat = ImportMergeLogic.guessCategory(r.title, "", r.direction, r.ts);
            ImportMergeLogic.Outcome o = db.importBillRow(
                    r.source, r.amountCents, r.direction, r.title, r.ts, cat);
            if (o == ImportMergeLogic.Outcome.INSERTED) inserted++;
            else if (o == ImportMergeLogic.Outcome.MERGED_UPDATED) merged++;
            else dup++;
        }
        ScanStore.clear(this);
        refreshScanStatus();
        refreshOverview();
        refreshDetail();
        closeOverlay();
        showTab(2);
        toast("扫描入库：新增 " + inserted + " 笔，补全待填 " + merged
                + " 笔，重复跳过 " + dup + " 笔");
        if (importResult != null) {
            importResult.setVisibility(View.VISIBLE);
            importResult.setText("扫描入库完成：新增 " + inserted + " 笔，补全待填对方 "
                    + merged + " 笔，重复跳过 " + dup + " 笔。");
        }
    }

    /** Show picked/shared screenshots, then OCR them on-device. */
    private void showShotImages(List<Uri> uris) {
        if (shotPreviewBox == null || uris == null || uris.isEmpty()) return;
        shotPreviewBox.removeAllViews();
        shotPreviewBox.addView(text("已选 " + uris.size() + " 张截图，正在本机离线识别…"
                + "（第一次要加载模型，稍等几秒）", 13, C_MUTED, false));
        runOcrOnImages(new ArrayList<>(uris));
        for (Uri uri : uris) {
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                Bitmap bmp = BitmapFactory.decodeStream(in);
                if (in != null) in.close();
                if (bmp == null) continue;
                ImageView iv = new ImageView(this);
                iv.setImageBitmap(scaleToWidth(bmp, 720));
                iv.setAdjustViewBounds(true);
                iv.setContentDescription("账单截图预览");
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(8);
                iv.setLayoutParams(lp);
                shotPreviewBox.addView(iv);
            } catch (Exception ignored) { }
        }
    }

    /**
     * v33: offline OCR of picked/shared screenshots -> BillScanParser
     * -> same preview/confirm page as accessibility scan. Runs on a
     * background thread; no network is touched on this path.
     */
    private void runOcrOnImages(final List<Uri> uris) {
        new Thread(() -> {
            final List<String> allLines = new ArrayList<>();
            String error = null;
            for (Uri uri : uris) {
                try {
                    allLines.addAll(OcrEngine.recognizeUri(this, uri));
                } catch (Throwable e) {
                    // UnsatisfiedLinkError on non-arm64 lands here too:
                    // say OCR is unavailable, never fake a result.
                    error = String.valueOf(e.getMessage());
                }
            }
            final String err = error;
            runOnUiThread(() -> {
                if (allLines.isEmpty()) {
                    toast(err == null
                            ? "截图里没识别到文字，换一张清晰的账单截图试试"
                            : "离线 OCR 在这台设备上不可用（" + err
                                    + "），可用账单页扫描或粘贴识别文字");
                    if (shotPreviewBox != null) {
                        shotPreviewBox.removeAllViews();
                        shotPreviewBox.addView(text(err == null
                                ? "没识别到文字。可以对照截图把识别文字粘贴到下面解析。"
                                : "离线 OCR 不可用：" + err
                                        + "\n可用①账单页扫描，或对照截图粘贴识别文字解析。",
                                13, C_WARN, false));
                    }
                    return;
                }
                String joined = OcrTextClean.joinLines(allLines);
                if (shotTextInput != null) shotTextInput.setText(joined);
                String src = BillScanParser.guessSource(joined);
                if (src != null) {
                    finishOcrParse(joined, src);
                } else {
                    // Source not guessable from the screenshot text:
                    // ask, do not silently file it under the wrong one.
                    new AlertDialog.Builder(this)
                            .setTitle("这是哪家的账单截图？")
                            .setMessage("识别到 " + allLines.size()
                                    + " 行文字，但看不出是微信还是支付宝。")
                            .setPositiveButton("微信", (d, w) ->
                                    finishOcrParse(joined, BillScanParser.SRC_WECHAT))
                            .setNegativeButton("支付宝", (d, w) ->
                                    finishOcrParse(joined, BillScanParser.SRC_ALIPAY))
                            .setNeutralButton("先不解析", null)
                            .show();
                }
            });
        }).start();
    }

    private void finishOcrParse(String joined, String source) {
        List<BillScanParser.Row> found = BillScanParser.parseOcrText(
                joined, source, System.currentTimeMillis());
        if (found.isEmpty()) {
            toast("识别到了文字，但没解析出账单行；文字已填到输入框，可改后手动解析");
            return;
        }
        int added = ScanStore.merge(this, found);
        refreshScanStatus();
        toast("OCR 识别 " + found.size() + " 笔，新增待确认 " + added + " 笔");
        showScanPreview();
    }

    private void importSharedFile(Uri uri) {
        showTab(2);
        if (importResult != null) {
            importResult.setVisibility(View.VISIBLE);
            importResult.setText("正在导入分享的账单文件…");
        }
        new Thread(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                byte[] bytes = BillParser.readAll(in);
                if (in != null) in.close();
                BillParser.Result r = BillParser.importFile(db, bytes);
                runOnUiThread(() -> {
                    String msg = "分享文件导入完成：新增 " + r.imported + " 笔，补全对方 "
                            + r.merged + " 笔，跳过/重复 " + r.skipped + " 笔";
                    if (!r.message.isEmpty()) msg += "\n" + r.message;
                    if (importResult != null) importResult.setText(msg);
                    toast("新增 " + r.imported + " 笔，补全 " + r.merged + " 笔");
                    refreshOverview(); refreshDetail();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (importResult != null) importResult.setText(
                            "分享文件导入失败：" + e.getMessage()
                                    + "（微信 zip 带密码请先解压再分享 csv）");
                    toast("导入失败");
                });
            }
        }).start();
    }

    /** v32: ACTION_SEND / SEND_MULTIPLE from gallery, files, mail. */
    private void handleShareIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_SEND.equals(action)
                && !Intent.ACTION_SEND_MULTIPLE.equals(action)) return;
        String type = intent.getType() == null ? "" : intent.getType();
        try {
            if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
                ArrayList<Uri> uris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (uris != null && !uris.isEmpty()) {
                    showTab(2);
                    showShotImages(uris);
                    toast("已收到 " + uris.size() + " 张截图，正在离线识别");
                }
                return;
            }
            Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            String textExtra = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (type.startsWith("image/") && stream != null) {
                showTab(2);
                List<Uri> one = new ArrayList<>();
                one.add(stream);
                showShotImages(one);
                toast("已收到截图，正在离线识别");
            } else if (stream != null) {
                importSharedFile(stream);
            } else if (textExtra != null && !textExtra.trim().isEmpty()) {
                showTab(2);
                if (shotTextInput != null) shotTextInput.setText(textExtra);
                String src = BillScanParser.guessSource(textExtra);
                parseShotText(src == null ? BillScanParser.SRC_WECHAT : src);
            }
        } catch (Exception e) {
            toast("分享内容读不出来，换个方式导入试试");
        }
    }

    private void refreshLog() {
        if (notifLog == null) return;
        notifLog.setText(PayNotificationListener.logAsText(this));
    }

    // ---------------- 自动记录状态卡 (v6, v8 保活/文案修复) ----------------

    private String fmtStatusTs(long ts) {
        if (ts <= 0) return "";
        return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date(ts));
    }

    private void openNotifListenerSettings() {
        try {
            startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
        } catch (Exception e) {
            toast("打开设置失败，请到系统设置→通知→通知使用权里手动开启「聚合账单」");
        }
    }

    private void openBatterySettings() {
        // v8: ask for the whitelist directly. The old list page
        // (ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) on OPPO only
        // leads to an "允许后台使用" switch that does not set the
        // whitelist isIgnoringBatteryOptimizations reports, so the
        // status card stayed orange even with the switch on.
        try {
            Intent it = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            it.setData(Uri.parse("package:" + getPackageName()));
            startActivity(it);
            return;
        } catch (Exception ignored) { }
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            return;
        } catch (Exception ignored) { }
        try {
            Intent it = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            it.setData(Uri.parse("package:" + getPackageName()));
            startActivity(it);
        } catch (Exception e) {
            toast("打开设置失败，请到系统设置→应用→应用管理→聚合账单→耗电管理里手动开启三项");
        }
    }

    /**
     * v8 keep-alive: opening the app asks the system to rebind the
     * notification listener, so a process OPPO killed gets a chance to
     * come back. This is a revival attempt, not a guarantee: with
     * autostart off and no battery whitelist the system can kill it
     * again, and missed notifications are only recoverable by importing
     * the bill file later.
     */
    private void requestListenerRebind() {
        try {
            boolean notifOn = StatusLogic.isListenerEnabled(
                    Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners"),
                    getPackageName());
            if (!notifOn) return;
            NotificationListenerService.requestRebind(
                    new ComponentName(this, PayNotificationListener.class));
        } catch (Exception ignored) { }
    }

    private void refreshStatus() {
        if (statusNotif == null) return;
        boolean notifOn = StatusLogic.isListenerEnabled(
                Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners"),
                getPackageName());
        statusNotif.setText(notifOn
                ? "通知使用权：已开启 ✓（付款和收款到账能被记上）"
                : "通知使用权：未开启 ✗（不会自动记，先点下面按钮开启）");
        statusNotif.setTextColor(notifOn ? C_INCOME : C_WARN);
        statusNotifBtn.setVisibility(notifOn ? View.GONE : View.VISIBLE);
        statusNotifBtn.setEnabled(!notifOn);

        boolean batteryOk = false;
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            batteryOk = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception ignored) { }
        statusBattery.setText(StatusLogic.batteryLineText(batteryOk));
        statusBattery.setTextColor(batteryOk ? C_INCOME : C_WARN);
        boolean showBatteryBtn = StatusLogic.shouldShowBatteryButton(batteryOk);
        statusBatteryBtn.setVisibility(showBatteryBtn ? View.VISIBLE : View.GONE);
        statusBatteryBtn.setEnabled(showBatteryBtn);

        long now = System.currentTimeMillis();
        long latest = PayNotificationListener.latestLogTs(this);
        statusLogLine.setText(StatusLogic.logLineText(latest, now, fmtStatusTs(latest)));
        statusLogLine.setTextColor(
                StatusLogic.logFreshness(latest, now) == StatusLogic.LogFreshness.FRESH
                        ? C_MUTED : C_WARN);

        if (statusListenerLine != null) {
            long connected = PayNotificationListener.connectedTs(this);
            long disconnected = PayNotificationListener.disconnectedTs(this);
            statusListenerLine.setText(StatusLogic.listenerLineText(
                    connected, disconnected, fmtStatusTs(connected), fmtStatusTs(disconnected)));
            statusListenerLine.setTextColor(
                    disconnected > connected ? C_WARN : C_MUTED);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_WALLPAPER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    Bitmap bmp = BitmapFactory.decodeStream(in);
                    if (in != null) in.close();
                    if (bmp == null) throw new Exception("decode");
                    Bitmap scaled = scaleToWidth(bmp, WallpaperLogic.MAX_WIDTH);
                    File out = new File(getFilesDir(), "wallpaper-custom.jpg");
                    FileOutputStream fos = new FileOutputStream(out);
                    scaled.compress(Bitmap.CompressFormat.JPEG, 85, fos);
                    fos.close();
                    runOnUiThread(() -> {
                        setSetting("wallpaper_custom_path", out.getAbsolutePath());
                        setSetting("wallpaper_mode", WallpaperLogic.MODE_CUSTOM);
                        setSetting("wallpaper_source", "自定义图片");
                        toast("自定义壁纸已设置");
                        closeOverlay(); showTab(0);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> toast("这张图片读不出来，换一张试试"));
                }
            }).start();
            return;
        }
        if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try {
                getContentResolver().takePersistableUriPermission(data.getData(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) { }
            if (imagePickCallback != null) imagePickCallback.on(data.getData().toString());
            imagePickCallback = null;
            return;
        }
        if (requestCode == REQ_IMPORT_BACKUP && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try {
                InputStream in = getContentResolver().openInputStream(data.getData());
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while (in != null && (n = in.read(buf)) > 0) bos.write(buf, 0, n);
                if (in != null) in.close();
                importBackupJson(new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
            } catch (Exception e) { toast("读取备份失败"); }
            return;
        }
        if (requestCode == REQ_PICK_SHOTS && resultCode == RESULT_OK && data != null) {
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    Uri u = data.getClipData().getItemAt(i).getUri();
                    if (u != null) uris.add(u);
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (!uris.isEmpty()) {
                showTab(2);
                showShotImages(uris);
                toast("已选 " + uris.size() + " 张截图，对照粘贴识别文字解析");
            }
            return;
        }
        if (requestCode == REQ_PICK_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            importResult.setVisibility(View.VISIBLE);
            importResult.setText("正在导入…");
            if (importBtn != null) {
                importBtn.setEnabled(false);
                importBtn.setAlpha(0.55f);
                importBtn.setText("导入中…");
            }
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    byte[] bytes = BillParser.readAll(in);
                    if (in != null) in.close();
                    BillParser.Result r = BillParser.importFile(db, bytes);
                    runOnUiThread(() -> {
                        String msg = "导入完成：新增 " + r.imported + " 笔，补全对方 " + r.merged
                                + " 笔，跳过/重复 " + r.skipped + " 笔";
                        if (!r.message.isEmpty()) msg += "\n" + r.message;
                        importResult.setText(msg);
                        resetImportBtn();
                        haptic(importResult, HapticFeedbackConstants.CONFIRM);
                        toast("新增 " + r.imported + " 笔，补全对方 " + r.merged + " 笔，跳过 " + r.skipped + " 笔");
                        refreshOverview();
                        refreshDetail();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        importResult.setText("导入失败：" + e.getMessage());
                        resetImportBtn();
                        haptic(importResult, HapticFeedbackConstants.REJECT);
                        toast("导入失败");
                    });
                }
            }).start();
        }
    }

    private void resetImportBtn() {
        if (importBtn == null) return;
        importBtn.setEnabled(true);
        importBtn.setAlpha(1f);
        importBtn.setText("选择账单文件导入（.csv / .zip）");
    }

    // ---------------- 饭卡 ----------------

    private View buildCardPage() {
        // v11: one-screen layout. The v10 page stacked two long text cards
        // above a weighted WebView in a non-scrolling column, so on a real
        // phone (large font) the cards ate the whole screen, the auto-login
        // card was cut off and the WebView/login page sat off-screen with
        // no way to scroll. Now: compact action bar on top, WebView takes
        // all remaining height (weight 1), auto-login as a compact bottom
        // bar, long explanations moved into a dialog, grab preview as a
        // collapsible strip. Action bar + WebView + set-credentials button
        // are always on the same screen.
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(16), dp(8), dp(16), dp(8));

        // --- compact action bar: title row + one button row ---
        LinearLayout opCard = card();
        opCard.setPadding(0, dp(4), 0, dp(4));
        LinearLayout.LayoutParams opLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        opLp.bottomMargin = dp(8);
        opCard.setLayoutParams(opLp);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(text("学校饭卡", 16, C_INK, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView help = text("说明", 13, C_PRIMARY_TEXT, true);
        help.setPadding(dp(12), dp(4), dp(12), dp(4));
        help.setMinHeight(dp(DesignTokens.TOUCH_MIN_DP));
        help.setMinWidth(dp(DesignTokens.TOUCH_MIN_DP));
        help.setGravity(Gravity.CENTER);
        help.setBackground(rippleBg(Color.TRANSPARENT, C_BORDER, DesignTokens.RADIUS_CONTROL_DP));
        help.setClickable(true);
        help.setFocusable(true);
        help.setContentDescription("学校饭卡说明");
        help.setOnClickListener(v -> showCardHelpDialog());
        titleRow.addView(help);
        opCard.addView(titleRow);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);
        Button bReload = compactButton(secondaryButton("回账单页"));
        bReload.setOnClickListener(v -> { if (cardWeb != null) cardWeb.loadUrl(CARD_URL); });
        row.addView(bReload, new LinearLayout.LayoutParams(0, dp(DesignTokens.ICON_BUTTON_DP), 1));
        View gap = new View(this);
        row.addView(gap, new LinearLayout.LayoutParams(dp(8), 1));
        Button bGrab = compactButton(primaryButton("抓取本页账单"));
        grabBtn = bGrab;
        bGrab.setOnClickListener(v -> grabCardPage());
        row.addView(bGrab, new LinearLayout.LayoutParams(0, dp(DesignTokens.ICON_BUTTON_DP), 1.3f));
        View gap2 = new View(this);
        row.addView(gap2, new LinearLayout.LayoutParams(dp(8), 1));
        Button bDiag = compactButton(secondaryButton("导出结构"));
        bDiag.setOnClickListener(v -> exportCardDiagnostic());
        row.addView(bDiag, new LinearLayout.LayoutParams(0, dp(DesignTokens.ICON_BUTTON_DP), 0.9f));
        opCard.addView(row);
        ll.addView(opCard);

        // --- WebView: all remaining height, login form always visible ---
        LinearLayout webCard = new LinearLayout(this);
        webCard.setOrientation(LinearLayout.VERTICAL);
        webCard.setBackground(rounded(C_CARD, 0, DesignTokens.RADIUS_DIALOG_DP));
        webCard.setClipToOutline(true);
        webCard.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        LinearLayout.LayoutParams webLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        webLp.bottomMargin = dp(8);
        webCard.setLayoutParams(webLp);
        cardWeb = new WebView(this);
        // v13: the school site has no dark theme; system force-dark
        // inverted its login inputs into dark-gray blocks on a white
        // page. Turn WebView force-dark off (API 29+) and keep the
        // WebView itself white; JS_FORCE_LIGHT reinforces per page.
        cardWeb.setBackgroundColor(Color.WHITE);
        WebSettings ws = cardWeb.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        if (Build.VERSION.SDK_INT >= 29) {
            ws.setForceDark(WebSettings.FORCE_DARK_OFF);
        }
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(cardWeb, true);
        cardWeb.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                CookieManager.getInstance().flush();
                injectForceLight();
                // SPA may render the login form after load: poll at
                // ~0.5/1/2/4s. Attempts/stop state are NOT reset here —
                // a failed login reloading the page must not refill the
                // attempt budget.
                triggerAutoLoginPolls();
            }
        });
        webProgress = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        webProgress.setMax(100);
        webProgress.setProgressTintList(ColorStateList.valueOf(C_PRIMARY_TEXT));
        webProgress.setProgressBackgroundTintList(ColorStateList.valueOf(C_TRACK));
        webProgress.setVisibility(View.GONE);
        webCard.addView(webProgress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
        cardWeb.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int progress) {
                if (webProgress == null) return;
                webProgress.setProgress(progress);
                webProgress.setVisibility(progress >= 100 ? View.GONE : View.VISIBLE);
            }
        });
        cardWeb.loadUrl(CARD_URL);
        webCard.addView(cardWeb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ll.addView(webCard);

        // --- grab preview: collapsible strip, collapsed by default ---
        LinearLayout previewCard = card();
        previewCard.setPadding(0, dp(4), 0, dp(4));
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prevLp.bottomMargin = dp(8);
        previewCard.setLayoutParams(prevLp);
        cardPreviewToggle = text("抓取预览 ▸", 13, C_PRIMARY_TEXT, true);
        final TextView previewToggle = cardPreviewToggle;
        previewToggle.setPadding(dp(8), dp(2), dp(8), dp(2));
        previewToggle.setMinHeight(dp(DesignTokens.TOUCH_MIN_DP));
        previewToggle.setGravity(Gravity.CENTER_VERTICAL);
        previewToggle.setBackground(rippleBg(Color.TRANSPARENT, C_BORDER, DesignTokens.RADIUS_CONTROL_DP));
        previewToggle.setClickable(true);
        previewToggle.setFocusable(true);
        previewToggle.setContentDescription("展开或折叠抓取预览");
        previewCard.addView(previewToggle);
        cardPreview = text("登录后点「抓取本页账单」，逐笔结果会显示在这里。", 12, C_MUTED, false);
        cardPreview.setLineSpacing(0, 1.3f);
        cardPreview.setTextIsSelectable(true);
        cardPreviewScroll = new ScrollView(this);
        final ScrollView previewScroll = cardPreviewScroll;
        previewScroll.addView(cardPreview);
        previewScroll.setVisibility(View.GONE);
        previewCard.addView(previewScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(120)));
        previewToggle.setOnClickListener(v -> {
            boolean show = previewScroll.getVisibility() != View.VISIBLE;
            previewScroll.setVisibility(show ? View.VISIBLE : View.GONE);
            previewToggle.setText(show ? "抓取预览 ▾" : "抓取预览 ▸");
        });
        ll.addView(previewCard);

        // --- auto re-login: compact bottom bar, always on screen ---
        LinearLayout autoCard = card();
        autoCard.setOrientation(LinearLayout.VERTICAL);
        autoCard.setPadding(0, dp(4), 0, dp(4));
        LinearLayout.LayoutParams autoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        autoLp.bottomMargin = 0;
        autoCard.setLayoutParams(autoLp);
        autoCard.addView(text("自动重登", 14, C_INK, true));
        autoLoginStatus = text("", 12, C_MUTED, false);
        autoLoginStatus.setLineSpacing(0, 1.3f);
        autoLoginStatus.setMaxLines(4);
        autoLoginStatus.setEllipsize(TextUtils.TruncateAt.END);
        autoCard.addView(autoLoginStatus);
        // v13: one button row — 立即重登 (manual retry) / 重新设置 /
        // 删除凭据. Stacking them vertically made the bar eat WebView
        // height; a row keeps the one-screen layout intact.
        LinearLayout autoBtns = new LinearLayout(this);
        autoBtns.setOrientation(LinearLayout.HORIZONTAL);
        autoBtns.setPadding(0, dp(8), 0, 0);
        autoLoginRetryBtn = compactButton(primaryButton("立即重登"));
        autoLoginRetryBtn.setContentDescription("立即重新登录饭卡");
        autoLoginRetryBtn.setOnClickListener(v -> manualRetryAutoLogin());
        autoBtns.addView(autoLoginRetryBtn, new LinearLayout.LayoutParams(
                0, dp(DesignTokens.ICON_BUTTON_DP), 1));
        View autoGap1 = new View(this);
        autoBtns.addView(autoGap1, new LinearLayout.LayoutParams(dp(8), 1));
        autoLoginSetBtn = compactButton(secondaryButton("设置账号密码"));
        autoLoginSetBtn.setOnClickListener(v -> showCredentialDialog());
        autoBtns.addView(autoLoginSetBtn, new LinearLayout.LayoutParams(
                0, dp(DesignTokens.ICON_BUTTON_DP), 1));
        View autoGap2 = new View(this);
        autoBtns.addView(autoGap2, new LinearLayout.LayoutParams(dp(8), 1));
        autoLoginDeleteBtn = compactButton(dangerButton("删除凭据"));
        autoLoginDeleteBtn.setOnClickListener(v -> confirmDeleteCredentials());
        autoBtns.addView(autoLoginDeleteBtn, new LinearLayout.LayoutParams(
                0, dp(DesignTokens.ICON_BUTTON_DP), 1));
        autoCard.addView(autoBtns);
        ll.addView(autoCard);
        return ll;
    }

    /** Smaller single-line button for the compact card-page bars. */
    private Button compactButton(Button b) {
        b.setTextSize(13);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setPadding(dp(6), dp(6), dp(6), dp(6));
        b.setMinHeight(dp(44)); // visual 44, row keeps 48 touch
        return b;
    }

    /** Long meal-card explanations, kept off-screen until asked (v11). */
    private void showCardHelpDialog() {
        String msg = "饭卡页会直接打开账单列表。保存账号密码后先只填充、不自动提交，你在网页手动点「登录」"
                + "验证成功一次，以后会话过期 App 才会在学校官方登录页自动填好并提交（每份凭据只自动提交一次，"
                + "失败立刻停止并记住，避免错误次数过多锁号）；没设置的话，在网页里用自己的学号/身份证和密码手动登录。\n\n"
                + "点「抓取本页账单」按每一笔的商户、金额、时间逐笔导入，食堂消费按支付时间记为早餐/午餐/下午茶/晚餐/夜宵，充值不计入收支。"
                + "抓取结果点「抓取预览」展开看。「导出结构」是抓不准时把页面结构发给助手校准用的。\n\n"
                + "自动重登的密码用安卓钥匙串加密只存在这台手机里，不上传、助手也看不到；"
                + "只会在学校官方登录页自动填充。手机解锁时被他人拿到仍有风险，可随时删除已存凭据。"
                + "学校系统改版、加验证码或你改了密码时，需要重新设置。";
        new AlertDialog.Builder(this)
                .setTitle("学校饭卡说明")
                .setMessage(msg)
                .setPositiveButton("知道了", null)
                .show();
    }

    // ---------------- v10 自动重登 / v20 防锁修复 ----------------
    //
    // v20 root-cause fix for the 2026-12-18 lockout screenshot
    // (「由于账号密码错误次数过多，禁止登录10分钟」 while the bar still
    // said 提交中）: that banner matched none of the old stop needles,
    // the stop flag lived only in memory, and entering the card page
    // reset the 2-attempt budget — so every entry could resubmit a
    // wrong (or not-actually-filled) password until the school locked
    // the account. Now: full error-wording coverage, stop/attempts/
    // verified/pending-submit all persisted in CardCredentialStore,
    // unverified credentials are fill-only, one submit per credential,
    // and still-on-login-page 6s after that submit is a persisted stop.

    /** Mirror the persisted stop/verified state into the bottom bar. */
    private void syncAutoLoginStateFromStore() {
        if (credStore == null) return;
        autoLoginStopped = credStore.isStopped();
        if (!credStore.hasCredentials()) {
            autoLoginState = CardLoginLogic.AutoState.NOT_SET;
            return;
        }
        if (credStore.isStopped()) {
            autoLoginState = "LOCKED".equals(credStore.stopReasonName())
                    ? CardLoginLogic.AutoState.LOCKED
                    : CardLoginLogic.AutoState.WRONG_PASSWORD;
            if (!credStore.stopNote().isEmpty()) autoLoginNote = credStore.stopNote();
        } else if (!credStore.isVerified()) {
            if (autoLoginState != CardLoginLogic.AutoState.FILLING
                    && autoLoginState != CardLoginLogic.AutoState.SUCCESS
                    && autoLoginState != CardLoginLogic.AutoState.CAPTCHA) {
                autoLoginState = CardLoginLogic.AutoState.UNVERIFIED;
            }
        }
    }

    private void refreshAutoLoginCard() {
        if (autoLoginStatus == null || credStore == null) return;
        autoLoginStopped = credStore.isStopped();
        StringBuilder sb = new StringBuilder();
        if (credStore.hasCredentials()) {
            sb.append("已加密保存 ").append(credStore.maskedAccount())
                    .append(" · ").append(CardLoginLogic.statusText(autoLoginState));
            autoLoginSetBtn.setText("重新设置");
            autoLoginDeleteBtn.setVisibility(View.VISIBLE);
            if (autoLoginRetryBtn != null) {
                autoLoginRetryBtn.setVisibility(View.VISIBLE);
            }
        } else {
            sb.append(CardLoginLogic.statusText(CardLoginLogic.AutoState.NOT_SET));
            autoLoginSetBtn.setText("设置账号密码");
            autoLoginDeleteBtn.setVisibility(View.GONE);
            if (autoLoginRetryBtn != null) {
                autoLoginRetryBtn.setVisibility(View.GONE);
            }
        }
        if (!autoLoginNote.isEmpty()) sb.append("\n").append(autoLoginNote);
        autoLoginStatus.setText(sb.toString());
    }

    /** Set the diagnosable state (+ optional detail) and repaint the bar. */
    private void setAutoState(CardLoginLogic.AutoState state, String note) {
        autoLoginState = state;
        autoLoginNote = note == null ? "" : note;
        refreshAutoLoginCard();
    }

    /**
     * Persist a hard stop: no fill/submit on any later page entry or app
     * restart until the user re-saves credentials or confirms 立即重登.
     * Polls keep observing so a manual login success can clear it.
     */
    private void persistAutoLoginStop(String reasonName,
                                      CardLoginLogic.AutoState state, String note) {
        credStore.setStopped(reasonName, note);
        autoLoginStopped = true;
        manualSubmitArmed = false;
        // A failed verification must not later mark this credential
        // verified when the user logs in by typing a corrected
        // password themselves. (NO_BUTTON re-arms it explicitly: the
        // filled credential itself is what the user then submits.)
        pendingVerification = false;
        submittingInFlight = false;
        setAutoState(state, note);
    }

    /** Keep the school page in its own light styling (see JS_FORCE_LIGHT). */
    private void injectForceLight() {
        if (cardWeb == null) return;
        if (!CardLoginLogic.isOfficialUrl(cardWeb.getUrl())) return;
        cardWeb.evaluateJavascript(JS_FORCE_LIGHT, null);
    }

    /**
     * Manual 立即重登. In a persisted-stop state (or with an unverified
     * credential) it first asks for explicit confirmation, because one
     * wrong submit can re-lock the account. Confirmed = exactly one
     * submit; failure re-persists the stop.
     */
    private void manualRetryAutoLogin() {
        if (credStore == null || !credStore.hasCredentials()) {
            toast("先设置账号密码");
            return;
        }
        long pendingTs = credStore.submitPendingTs();
        if (pendingTs > 0
                && System.currentTimeMillis() - pendingTs
                        < CardLoginLogic.SUBMIT_OBSERVE_MS) {
            toast("刚提交过，正在等结果，先别重复点");
            return;
        }
        if (credStore.isStopped() || !credStore.isVerified()) {
            new AlertDialog.Builder(this)
                    .setTitle("确认重新登录？")
                    .setMessage("请确认已核对密码，错误提交可能再次锁定。"
                            + "确认后只会提交这一次，失败会再次停止自动重登。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("已核对，提交一次",
                            (d, w) -> doManualRetryAutoLogin())
                    .show();
            return;
        }
        doManualRetryAutoLogin();
    }

    private void doManualRetryAutoLogin() {
        credStore.clearStopped();
        credStore.setAttempts(0);
        credStore.setSubmitPendingTs(0);
        autoLoginStopped = false;
        fillOnlyDone = false;
        captchaFilled = false;
        manualSubmitArmed = true;
        pendingVerification = true;
        setAutoState(CardLoginLogic.AutoState.WAITING,
                "正在打开账单页，只提交这一次验证…");
        if (cardWeb != null) cardWeb.loadUrl(CARD_URL);
        triggerAutoLoginPolls();
    }

    private void showCredentialDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        TextView note = text("账号密码只在这台手机上加密保存（安卓钥匙串），不上传。"
                + "保存后只会填充、不会自动提交：请先在网页里手动点「登录」验证一次，"
                + "验证成功后以后会话过期才会自动重登。", 13, C_MUTED, false);
        note.setLineSpacing(0, 1.35f);
        box.addView(note);
        box.addView(fieldLabel("学号/工号"));
        EditText accInput = input("输入学号/工号", null);
        accInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        accInput.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        box.addView(accInput);
        box.addView(fieldLabel("密码"));
        EditText pwdInput = input("输入一卡通密码", null);
        pwdInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pwdInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        box.addView(pwdInput);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("设置饭卡账号密码")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("加密保存", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String account = accInput.getText().toString().trim();
                    String password = pwdInput.getText().toString();
                    if (account.isEmpty() || password.isEmpty()) {
                        toast("账号和密码都要填");
                        return;
                    }
                    try {
                        // save() marks the credential unverified and
                        // clears any persisted stop/attempts.
                        credStore.save(account, password);
                    } catch (Exception e) {
                        toast("加密保存失败，请重试");
                        return;
                    }
                    pwdInput.setText("");
                    dialog.dismiss();
                    autoLoginStopped = false;
                    fillOnlyDone = false;
                    captchaFilled = false;
                    manualSubmitArmed = false;
                    pendingVerification = false;
                    setAutoState(CardLoginLogic.AutoState.UNVERIFIED,
                            "已保存未验证：只填充不自动提交。请在网页手动点「登录」验证一次，"
                                    + "或点「立即重登」确认后提交一次。");
                    if (cardWeb != null) cardWeb.loadUrl(CARD_URL);
                    triggerAutoLoginPolls();
                }));
        dialog.show();
    }

    private void confirmDeleteCredentials() {
        new AlertDialog.Builder(this)
                .setTitle("删除已存凭据？")
                .setMessage("会删掉加密保存的账号密码和钥匙串密钥。之后会话过期需要手动登录，"
                        + "或重新设置自动重登。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    credStore.delete();
                    autoLoginStopped = false;
                    fillOnlyDone = false;
                    captchaFilled = false;
                    manualSubmitArmed = false;
                    pendingVerification = false;
                    setAutoState(CardLoginLogic.AutoState.NOT_SET, "已删除已存凭据。");
                    toast("已删除已存凭据");
                })
                .show();
    }

    /**
     * Start (or restart) the 0.5/1/2/4s poll chain. Polls run even in a
     * persisted-stop state: they never fill/submit then, but they do
     * observe a manual login success (which clears the stop) and fresh
     * lockout wording. One chain only.
     */
    private void triggerAutoLoginPolls() {
        if (credStore == null || !credStore.hasCredentials()) return;
        autoLoginPollIndex = 0;
        scheduleAutoLoginCheck(CardLoginLogic.nextPollDelayMs(0));
    }

    private void scheduleAutoLoginCheck(long delayMs) {
        if (delayMs < 0) return;
        autoLoginHandler.removeCallbacks(autoLoginRunnable);
        autoLoginHandler.postDelayed(autoLoginRunnable, delayMs);
    }

    /** Page not ready yet: advance the poll chain or give up quietly. */
    private void pollAgainOrWait() {
        autoLoginPollIndex++;
        long delay = CardLoginLogic.nextPollDelayMs(autoLoginPollIndex);
        if (delay >= 0) {
            scheduleAutoLoginCheck(delay);
        } else if (autoLoginState == CardLoginLogic.AutoState.WAITING) {
            setAutoState(CardLoginLogic.AutoState.WAITING,
                    "还没检测到登录表单，可点「立即重登」再试。");
        } else if (autoLoginState == CardLoginLogic.AutoState.UNVERIFIED
                && !fillOnlyDone) {
            setAutoState(CardLoginLogic.AutoState.UNVERIFIED,
                    "还没检测到登录表单。未验证凭据只填充不自动提交，"
                            + "到登录页后请手动点网页「登录」验证。");
        }
    }

    /**
     * Inspect the current meal-card page. v20 gates, in order: official
     * host → logged-in success (clears failure state; marks verified
     * only when this login was the pending verification) → login page
     * handling in onLoginPageDetected. Every outcome lands in the
     * bottom-bar state so failures are diagnosable from a screenshot,
     * and a stopped state never displays 提交中.
     */
    private void checkAutoLogin() {
        if (cardWeb == null || credStore == null) return;
        if (!credStore.hasCredentials()) return;
        cardWeb.evaluateJavascript(JS_LOGIN_PROBE, value -> {
            String url = "", text = "", placeholders = "";
            boolean hasPassword = false;
            try {
                JSONObject o = new JSONObject(decodeJsString(value));
                url = o.optString("url");
                text = o.optString("text");
                placeholders = o.optString("placeholders");
                hasPassword = o.optBoolean("hasPassword");
            } catch (Exception ignored) { }
            // Hard gate: credentials only ever go to the official host.
            if (!CardLoginLogic.isOfficialUrl(url)) {
                pollAgainOrWait();
                return;
            }
            injectForceLight();
            if (CardLoginLogic.isLoginPage(text, placeholders, hasPassword)) {
                onLoginPageDetected(text, placeholders);
                return;
            }
            if (CardLoginLogic.isLoggedInPage(url, text, placeholders, hasPassword)) {
                boolean wasPending = pendingVerification || manualSubmitArmed
                        || credStore.submitPendingTs() > 0;
                boolean wasVerified = credStore.isVerified();
                credStore.clearFailureState();
                if (wasPending) credStore.setVerified(true);
                autoLoginStopped = false;
                fillOnlyDone = false;
                captchaFilled = false;
                manualSubmitArmed = false;
                pendingVerification = false;
                submittingInFlight = false;
                setAutoState(CardLoginLogic.AutoState.SUCCESS,
                        wasPending
                                ? "验证成功，以后会话过期自动重登。"
                                : (wasVerified ? ""
                                        : "会话有效；已存密码尚未验证，过期时只填充不自动提交。"));
                CookieManager.getInstance().flush();
                return;
            }
            // Neither login form nor logged-in page yet (SPA still
            // rendering, redirect in flight): keep polling briefly.
            // A stopped/filling state is left exactly as it is.
            if (autoLoginState != CardLoginLogic.AutoState.FILLING
                    && !credStore.isStopped()) {
                setAutoState(credStore.isVerified()
                        ? CardLoginLogic.AutoState.WAITING
                        : CardLoginLogic.AutoState.UNVERIFIED, autoLoginNote);
            }
            pollAgainOrWait();
        });
    }

    private void onLoginPageDetected(String text, String placeholders) {
        // 1) Error/lockout wording anywhere on the page: hard stop,
        //    persisted, no fill, no submit — even if already stopped,
        //    refresh the note with the freshest reason/wait.
        CardLoginLogic.StopReason stop =
                CardLoginLogic.stopReason(text + "\n" + placeholders);
        if (CardLoginLogic.isHardStop(stop)) {
            persistAutoLoginStop(stop.name(), CardLoginLogic.stateForStop(stop),
                    CardLoginLogic.stopMessage(stop,
                            CardLoginLogic.lockWaitMinutes(text)));
            return;
        }
        // 2) A submit is already out: observe only. Still on the login
        //    page after the 6s window = failure, persisted stop, and
        //    never a second submit for this credential.
        long pendingTs = credStore.submitPendingTs();
        long now = System.currentTimeMillis();
        if (pendingTs > 0) {
            if (CardLoginLogic.submitFailedStillOnLogin(pendingTs, now, true)) {
                persistAutoLoginStop("SUBMIT_FAILED",
                        CardLoginLogic.AutoState.CAP_REACHED,
                        "已提交一次仍停留在登录页，已停止自动重登，"
                                + "请核对密码后重新设置。");
            } else {
                setAutoState(CardLoginLogic.AutoState.FILLING,
                        "已提交，正在等结果（只提交这一次）…");
                scheduleAutoLoginCheck(
                        CardLoginLogic.SUBMIT_OBSERVE_MS - (now - pendingTs) + 200);
            }
            return;
        }
        // 3) Persisted stop: observe only (manual success is caught in
        //    checkAutoLogin), never fill or submit.
        if (credStore.isStopped()) {
            syncAutoLoginStateFromStore();
            refreshAutoLoginCard();
            return;
        }
        // 4) Captcha: fill only, user types it and clicks 登录 manually.
        if (stop == CardLoginLogic.StopReason.CAPTCHA) {
            manualSubmitArmed = false;
            if (!fillOnlyDone) {
                fillOnlyDone = true;
                pendingVerification = true;
                fillCredentials(false);
            }
            setAutoState(CardLoginLogic.AutoState.CAPTCHA,
                    CardLoginLogic.stopMessage(stop));
            return;
        }
        // 5) Unverified credential: fill only, prompt manual verification.
        if (CardLoginLogic.shouldFillOnly(credStore.isVerified(), false)
                && !manualSubmitArmed) {
            if (!fillOnlyDone) {
                fillOnlyDone = true;
                pendingVerification = true;
                fillCredentials(false);
            }
            setAutoState(CardLoginLogic.AutoState.UNVERIFIED,
                    "已填充但未提交：请核对后手动点网页「登录」验证；"
                            + "成功后以后才会自动重登。");
            return;
        }
        // 6) The single allowed submit (verified auto, or user-confirmed
        //    manual verification).
        if (submittingInFlight) return;
        if (!CardLoginLogic.canAutoSubmit(
                credStore.isVerified() || manualSubmitArmed,
                credStore.isStopped(), credStore.attempts())) {
            persistAutoLoginStop("CAP_REACHED",
                    CardLoginLogic.AutoState.CAP_REACHED,
                    "这份凭据已提交过一次仍未登录，已停止自动重登，"
                            + "请核对密码后重新设置。");
            return;
        }
        setAutoState(CardLoginLogic.AutoState.FILLING,
                manualSubmitArmed
                        ? "正在提交验证（只提交这一次）…"
                        : "检测到会话过期，正在自动登录（只提交这一次）…");
        fillCredentials(true);
    }

    private void fillCredentials(boolean submit) {
        String[] cred = credStore.load();
        if (cred == null) {
            if (credStore.lastLoadFailed()) {
                autoLoginStopped = false;
                manualSubmitArmed = false;
                setAutoState(CardLoginLogic.AutoState.DECRYPT_FAILED,
                        "已存凭据无法解密（钥匙串密钥失效），已清除，请重新设置账号密码。");
            }
            return;
        }
        // Re-verify the host at injection time, not just at check time.
        String currentUrl = cardWeb.getUrl();
        if (!CardLoginLogic.isOfficialUrl(currentUrl)) return;
        if (submit) {
            // Record the pending submit BEFORE injecting the click, so
            // an app kill mid-submit cannot resubmit on restart.
            submittingInFlight = true;
            credStore.setSubmitPendingTs(System.currentTimeMillis());
        }
        String js = CardLoginLogic.buildFillJs(cred[0], cred[1], submit);
        // Never log js: it contains the credential literals.
        cardWeb.evaluateJavascript(js, value -> {
            boolean filled = false, submitted = false;
            int accLen = -1, pwdLen = -1, expAccLen = -1, expPwdLen = -1;
            String reason = "";
            try {
                JSONObject o = new JSONObject(decodeJsString(value));
                filled = o.optBoolean("filled");
                submitted = o.optBoolean("submitted");
                accLen = o.optInt("accLen", -1);
                pwdLen = o.optInt("pwdLen", -1);
                expAccLen = o.optInt("expAccLen", -1);
                expPwdLen = o.optInt("expPwdLen", -1);
                reason = o.optString("reason");
            } catch (Exception ignored) { }
            boolean lenOk = CardLoginLogic.lengthsOk(
                    accLen, pwdLen, expAccLen, expPwdLen);
            if (!filled || !lenOk) {
                // Strong pre-submit gate failed: the password (or
                // account) is not actually in the form model. Never
                // click, persist the stop, say exactly that.
                credStore.setSubmitPendingTs(0);
                boolean pwdBad = expPwdLen > 0 && pwdLen != expPwdLen;
                persistAutoLoginStop("FILL_FAILED",
                        CardLoginLogic.AutoState.FILL_FAILED,
                        (pwdBad ? "密码未填入，已停止提交。"
                                : "账号未填入，已停止提交。")
                                + "页面表单没接住填充（" + reason + "），"
                                + "请手动登录确认，并把页面截图发助手校准（别截到密码）。");
                return;
            }
            if (submit && submitted) {
                credStore.setAttempts(credStore.attempts() + 1);
                manualSubmitArmed = false;
                submittingInFlight = false;
                pendingVerification = true;
                setAutoState(CardLoginLogic.AutoState.FILLING,
                        "已提交，正在等结果（只提交这一次）…");
                scheduleAutoLoginCheck(CardLoginLogic.SUBMIT_OBSERVE_MS + 200);
            } else if (submit) {
                // Filled but no login button: do not loop. The user
                // clicks 登录 manually; success then verifies.
                credStore.setSubmitPendingTs(0);
                persistAutoLoginStop("NO_BUTTON",
                        CardLoginLogic.AutoState.NO_BUTTON,
                        "已填充账号密码，但没找到「登录」按钮，已停止自动提交。"
                                + "请手动点一下登录，成功后以后才会自动重登。");
                pendingVerification = true;
            }
            // Fill-only success: caller already set UNVERIFIED/CAPTCHA.
        });
    }

    private List<CardParser.Entry> parseExtracted(String jsValue) {
        List<CardParser.Entry> out = new ArrayList<>();
        String json = decodeJsString(jsValue);
        lastCardJson = json == null ? "[]" : json;
        try {
            JSONArray arr = new JSONArray(lastCardJson);
            long now = System.currentTimeMillis();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                CardParser.Entry e = CardParser.normalize(
                        o.optString("title"), o.optString("amount"), o.optString("method"),
                        o.optString("timeText"), o.optString("rawBlockText"), now);
                if (e != null) out.add(e);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void setGrabBusy(boolean busy) {
        if (grabBtn == null) return;
        grabBtn.setEnabled(!busy);
        grabBtn.setAlpha(busy ? 0.55f : 1f);
        grabBtn.setText(busy ? "抓取中…" : "抓取本页账单");
    }

    private void grabCardPage() {
        if (cardWeb == null) return;
        setGrabBusy(true);
        if (cardPreviewScroll != null && cardPreviewScroll.getVisibility() != View.VISIBLE) {
            cardPreviewScroll.setVisibility(View.VISIBLE);
            if (cardPreviewToggle != null) cardPreviewToggle.setText("抓取预览 ▾");
        }
        ensureBillPage(() -> {
            cardPreview.setText("正在自动下滑加载更多账单…");
            autoScrollThenGrab(6);
        });
    }

    // ---- v4: if still on the meal-card homepage, auto-click 账单 first ----

    private void ensureBillPage(final Runnable onReady) {
        if (cardWeb == null) return;
        cardWeb.evaluateJavascript(JS_STATE, value -> {
            String url = "", text = "";
            try {
                JSONObject o = new JSONObject(decodeJsString(value));
                url = o.optString("url");
                text = o.optString("text");
            } catch (Exception ignored) { }
            if (!CardPageLogic.isWrongPage(url, text)) {
                onReady.run();
                return;
            }
            boolean chart = CardPageLogic.isStatisticsPage(url, text);
            cardPreview.setText(chart
                    ? "检测到你在统计页，正在自动点左下角「账单」进账单列表页…"
                    : "检测到你还在饭卡首页，正在自动点「账单」进账单列表页…");
            clickBillCandidate(0, System.currentTimeMillis(), onReady,
                    chart, chart ? MSG_CHART_PAGE : MSG_STILL_HOME);
        });
    }

    private void clickBillCandidate(final int idx, final long startTs, final Runnable onReady,
                                    final boolean preferBottom, final String failMsg) {
        if (cardWeb == null) return;
        String js = String.format(Locale.US, JS_CLICK_BILL, idx, preferBottom ? 1 : 0);
        cardWeb.evaluateJavascript(js, value -> {
            int count = 0;
            boolean clicked = false;
            try {
                JSONObject o = new JSONObject(decodeJsString(value));
                count = o.optInt("count");
                clicked = o.optBoolean("clicked");
            } catch (Exception ignored) { }
            if (!clicked) {
                failStillHome(failMsg);
                return;
            }
            pollBillPage(0, idx, count, startTs, onReady, preferBottom, failMsg);
        });
    }

    private void pollBillPage(final int polls, final int idx, final int count,
                              final long startTs, final Runnable onReady,
                              final boolean preferBottom, final String failMsg) {
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (cardWeb == null) return;
            cardWeb.evaluateJavascript(JS_STATE, value -> {
                String text = "";
                try {
                    JSONObject o = new JSONObject(decodeJsString(value));
                    text = o.optString("text");
                } catch (Exception ignored) { }
                if (CardPageLogic.hasBillList(text)) {
                    onReady.run();
                    return;
                }
                if (System.currentTimeMillis() - startTs > 5000) {
                    failStillHome(failMsg);
                    return;
                }
                if (polls >= 2 && idx + 1 < count) {
                    clickBillCandidate(idx + 1, startTs, onReady, preferBottom, failMsg);
                } else {
                    pollBillPage(polls + 1, idx, count, startTs, onReady, preferBottom, failMsg);
                }
            });
        }, 500);
    }

    private void failStillHome(String failMsg) {
        setGrabBusy(false);
        cardPreview.setText(failMsg
                + "\n（自动点「账单」没能进到账单列表，所以这次没有抓取/导出，避免抓到首页/统计页的错误数据。）");
        toast("还没进账单列表页，先手动点「账单」");
    }

    /** Scroll to bottom ~6 times (600ms apart) to lazy-load older entries, then extract. */
    private void autoScrollThenGrab(final int roundsLeft) {
        if (cardWeb == null) return;
        if (roundsLeft <= 0) {
            extractCardPage();
            return;
        }
        cardWeb.evaluateJavascript(JS_SCROLL, v ->
                new android.os.Handler(android.os.Looper.getMainLooper())
                        .postDelayed(() -> autoScrollThenGrab(roundsLeft - 1), 600));
    }

    private void extractCardPage() {
        if (cardWeb == null) return;
        // Hard guard: never import from the statistics page.
        cardWeb.evaluateJavascript(JS_STATE, stateValue -> {
            String url = "", text = "";
            try {
                JSONObject o = new JSONObject(decodeJsString(stateValue));
                url = o.optString("url");
                text = o.optString("text");
            } catch (Exception ignored) { }
            if (CardPageLogic.isStatisticsPage(url, text)) {
                setGrabBusy(false);
                cardPreview.setText(MSG_CHART_PAGE
                        + "\n（已中止抓取：统计页的排行榜和月度汇总不是逐笔账单。）");
                toast("在统计页，已中止抓取");
                return;
            }
            doExtractCardPage();
        });
    }

    private void doExtractCardPage() {
        if (cardWeb == null) return;
        cardWeb.evaluateJavascript(JS_EXTRACT, value -> {
            List<CardParser.Entry> entries = parseExtracted(value);
            setGrabBusy(false);
            if (entries.isEmpty()) {
                cardPreview.setText("（没有识别到逐笔记录。" + MSG_STILL_HOME + "如果已经在账单列表页、等列表加载完再抓取；或点「导出本页结构」把页面发我校准。）\n原始提取：" + lastCardJson);
                return;
            }
            BillParser.CardImportResult r = BillParser.importCampusStructured(db, entries);
            StringBuilder sb = new StringBuilder();
            sb.append("共找到 ").append(entries.size()).append(" 笔（已自动下滑加载）：\n");
            for (CardParser.Entry e : entries) {
                sb.append(DF_FULL.format(new Date(e.ts))).append(" | ")
                        .append(e.title).append(" | ")
                        .append(e.income ? "+" : "-").append(DbHelper.fmt(e.amountCents))
                        .append(" | ").append(e.category)
                        .append(e.timeConfirmed ? "" : "（时间待确认）").append("\n");
            }
            sb.append("\n—— 识别结果：新增 ").append(r.imported).append(" 笔，跳过/重复 ").append(r.skipped).append(" 笔");
            cardPreview.setText(sb.toString());
            haptic(cardPreview, HapticFeedbackConstants.CONFIRM);
            toast("饭卡：新增 " + r.imported + " 笔，跳过 " + r.skipped + " 笔");
            refreshOverview();
            refreshDetail();
        });
    }

    private void exportCardDiagnostic() {
        if (cardWeb == null) return;
        ensureBillPage(this::doExportCardDiagnostic);
    }

    private void doExportCardDiagnostic() {
        if (cardWeb == null) return;
        cardWeb.evaluateJavascript(JS_STATE, stateValue -> {
            String url = "", text = "";
            try {
                JSONObject o = new JSONObject(decodeJsString(stateValue));
                url = o.optString("url");
                text = o.optString("text");
            } catch (Exception ignored) { }
            if (CardPageLogic.isStatisticsPage(url, text)) {
                cardPreview.setText(MSG_CHART_PAGE
                        + "\n（已中止导出：要导的是账单列表页的结构，不是统计页。）");
                toast("在统计页，已中止导出");
                return;
            }
            if (CardLoginLogic.isLoginPage(text)) {
                // v10: never export the login page — its HTML could carry
                // the filled account value.
                cardPreview.setText("你还在登录页，已中止导出。先登录进账单列表页再导出诊断。");
                toast("在登录页，已中止导出");
                return;
            }
            doExportCardDiagnosticChecked();
        });
    }

    private void doExportCardDiagnosticChecked() {
        if (cardWeb == null) return;
        cardWeb.evaluateJavascript(JS_EXTRACT, v1 -> {
            parseExtracted(v1); // refresh lastCardJson
            cardWeb.evaluateJavascript(JS_DIAG, v2 -> {
                String diagJson = decodeJsString(v2);
                String url = "", html = "", text = "";
                try {
                    JSONObject o = new JSONObject(diagJson);
                    url = o.optString("url");
                    html = o.optString("html");
                    text = o.optString("text");
                } catch (Exception ignored) { }
                // v4 privacy: mask 8+ digit runs (student ID / card numbers)
                String content = "聚合账单 · 饭卡账单页结构诊断\n时间：" + DF_FULL.format(new Date())
                        + "\nURL：" + CardPageLogic.redact(url)
                        + "\n（已自动遮盖 8 位以上连续数字，如学号/卡号，仅保留首尾各 2 位；金额和日期不受影响）"
                        + "\n\n===== 结构化提取 JSON =====\n" + CardPageLogic.redact(lastCardJson)
                        + "\n\n===== 页面文本 innerText =====\n" + CardPageLogic.redact(text)
                        + "\n\n===== 页面 HTML outerHTML =====\n" + CardPageLogic.redact(html) + "\n";
                String path = "";
                try {
                    File dir = getExternalFilesDir(null);
                    if (dir == null) dir = getFilesDir();
                    File f = new File(dir, "card_diag_" + System.currentTimeMillis() + ".txt");
                    FileOutputStream fos = new FileOutputStream(f);
                    fos.write(content.getBytes("UTF-8"));
                    fos.close();
                    path = f.getAbsolutePath();
                } catch (Exception e) {
                    path = "（文件保存失败：" + e.getMessage() + "）";
                }
                cardPreview.setText("诊断文件已保存：\n" + path + "\n\n正在打开分享…把内容发我即可，我按真实结构校准抓取规则。");
                String shareText = content.length() > 60000
                        ? content.substring(0, 60000) + "\n…（分享文本已截断，完整版在上面路径的文件里）"
                        : content;
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_SUBJECT, "饭卡账单页结构诊断");
                share.putExtra(Intent.EXTRA_TEXT, shareText);
                try {
                    startActivity(Intent.createChooser(share, "把页面结构发给…"));
                } catch (Exception e) {
                    toast("无法打开分享，诊断文件已保存到上面的路径");
                }
            });
        });
    }

    private static String decodeJsString(String v) {
        if (v == null || "null".equals(v)) return "";
        try {
            return new JSONArray("[" + v + "]").getString(0);
        } catch (Exception e) {
            String s = v;
            if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
            return s.replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\");
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ================= v15 replica (钱迹类功能/UI, VIP 功能全部免费实现) =================
    private View overlayView;
    private View drawerPanel; // v37 drawer close animation
    private View drawerDim;
    private Runnable overlayBackHandler;
    private EntryState lastEntryState;
    private int homeMonthOffset = 0;
    private int calMonthOffset = 0;
    private int calMode = 0; // 0收&支 1结余 2收入 3支出
    private long calSelectedDay = -1;
    private long calLastTapMs = 0;
    private long calLastTapDay = -1;
    private long entryPresetDayStart = 0; // v34: consumed by showTxDialog
    private boolean reportYearMode = false;
    private int reportMonthOffset = 0;
    private int reportChartMode = 0; // 0支出 1收入 2全部
    private boolean reportCatIncome = false;
    private String pendingImagePath = "";
    private StrCallback imagePickCallback;
    private static final int REQ_PICK_IMAGE = 44;
    private static final int REQ_IMPORT_BACKUP = 45;

    private String setting(String k, String def) { return db.getSetting(k, def); }
    private void setSetting(String k, String v) { db.setSetting(k, v); }
    private boolean settingBool(String k, boolean def) {
        return "1".equals(db.getSetting(k, def ? "1" : "0"));
    }
    private long currentBookId() {
        try { return Long.parseLong(setting("current_book", "1")); }
        catch (Exception e) { return 1; }
    }
    private String bookName(long id) {
        if (id == 0) return "全部账本";
        for (Map<String,String> b : db.queryRows("books", null, null, "id ASC")) {
            if (String.valueOf(id).equals(b.get("id"))) return b.get("name");
        }
        return "日常账本";
    }
    private String accountName(long id) {
        if (id == 0) return "不选择账户";
        for (Map<String,String> a : db.queryRows("accounts", null, null, "id ASC")) {
            if (String.valueOf(id).equals(a.get("id"))) return a.get("name");
        }
        return "账户" + id;
    }
    private boolean counted(DbHelper.Tx t) {
        return EntryPageLogic.countedInStats(t.flags, t.txType, t.category);
    }
    /** Budget spent: expense rows counted toward budget （不计入预算 excluded). */
    private long budgetSpent(List<DbHelper.Tx> rows) {
        long out = 0;
        for (DbHelper.Tx t : rows) {
            if (DbHelper.DIR_IN.equals(t.direction)) continue;
            if (!EntryPageLogic.countedInBudget(t.flags, t.txType, t.category)) continue;
            out += t.amountCents;
        }
        return out;
    }
    private List<DbHelper.Tx> txsBetween(long start, long end, long bookId) {
        List<DbHelper.Tx> out = new ArrayList<>();
        for (DbHelper.Tx t : db.list(null, 10000)) {
            if (t.ts < start || t.ts >= end) continue;
            if (bookId > 0 && t.bookId != bookId) continue;
            out.add(t);
        }
        return out;
    }
    private long[] sums(List<DbHelper.Tx> rows) { // {out,in}
        long out = 0, in = 0;
        for (DbHelper.Tx t : rows) {
            if (!counted(t)) continue;
            if (DbHelper.DIR_IN.equals(t.direction)) in += t.amountCents;
            else out += t.amountCents;
        }
        return new long[]{out, in};
    }
    private long monthStartOffset(int offset) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.MONTH, offset);
        return c.getTimeInMillis();
    }
    private String money(long cents) {
        String sym = settingBool("show_currency_symbol", true) ? "¥" : "";
        String num = settingBool("thousands", true)
                ? String.format(Locale.CHINA, "%,.2f", Math.abs(cents) / 100.0)
                : String.format(Locale.CHINA, "%.2f", Math.abs(cents) / 100.0);
        return (cents < 0 ? "-" : "") + sym + num;
    }
    private long parseCents(String s) {
        try { return Math.round(Double.parseDouble(s.trim()) * 100); }
        catch (Exception e) { return -1; }
    }
    private String replicaDayLabel(long ts) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ts);
        Calendar today = Calendar.getInstance();
        String[] wk = {"周日","周一","周二","周三","周四","周五","周六"};
        String base = (c.get(Calendar.MONTH) + 1) + "月" + c.get(Calendar.DAY_OF_MONTH) + "日 "
                + wk[c.get(Calendar.DAY_OF_WEEK) - 1];
        long dayMs = 86400000L;
        long diff = (startOfDay(today.getTimeInMillis()) - startOfDay(ts)) / dayMs;
        if (diff == 0) return base + " 今天";
        if (diff == 1) return base + " 昨天";
        if (diff == 2) return base + " 前天";
        return base;
    }
    private long startOfDay(long ts) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private void closeOverlay() {
        overlayBackHandler = null;
        if (overlayView != null) {
            final View closing = overlayView;
            overlayView = null;
            if (closing == drawerDim && drawerPanel != null && animationsEnabled()) {
                // v37 drawer close: slide out, then detach. A new overlay
                // added meanwhile stacks above the departing drawer.
                final View panel = drawerPanel;
                drawerDim = null; drawerPanel = null;
                panel.animate().translationX(-panel.getWidth())
                        .setDuration(DesignTokens.ENTRY_EXIT_MS)
                        .withEndAction(() -> pageHost.removeView(closing)).start();
                closing.animate().alpha(0f)
                        .setDuration(DesignTokens.ENTRY_EXIT_MS).start();
            } else {
                if (closing == drawerDim) { drawerDim = null; drawerPanel = null; }
                pageHost.removeView(closing);
            }
        }
        if (fabBtn != null) fabBtn.setVisibility(currentTab == 3 ? View.GONE : View.VISIBLE);
    }
    private void showOverlay(String title, View content) {
        showOverlay(title, content, 0, null, null);
    }
    private void showOverlay(String title, View content, int rightIcon,
                             String rightDesc, Runnable rightAction) {
        showOverlayInternal(title, null, content, rightIcon, rightDesc,
                rightAction, null);
    }
    /** Overlay with optional centred custom view (v22 report 月|年 capsule)
     *  and optional back action (fullscreen chart returns to report). */
    private void showOverlayInternal(String title, View centerView, View content,
                                     int rightIcon, String rightDesc,
                                     Runnable rightAction, Runnable backAction) {
        closeOverlay();
        overlayBackHandler = backAction;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);
        FrameLayout bar = new FrameLayout(this);
        bar.setBackgroundColor(C_BG);
        View back = iconTouch(IconView.BACK, C_INK, "返回");
        back.setOnClickListener(v -> {
            if (backAction != null) backAction.run();
            else { closeOverlay(); refreshOverview(); refreshDetail(); }
        });
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(dp(48), dp(48));
        backLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        backLp.leftMargin = dp(6);
        bar.addView(back, backLp);
        if (centerView != null) {
            FrameLayout.LayoutParams centerLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            centerLp.gravity = Gravity.CENTER;
            bar.addView(centerView, centerLp);
        } else if (title != null) {
            TextView t = text(title, DesignTokens.PAGE_TITLE_SP, C_INK, true);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            titleLp.gravity = Gravity.CENTER;
            bar.addView(t, titleLp);
        }
        if (rightIcon != 0 && rightAction != null) {
            View right = iconTouch(rightIcon, C_INK, rightDesc == null ? "" : rightDesc);
            right.setOnClickListener(v -> rightAction.run());
            FrameLayout.LayoutParams rightLp = new FrameLayout.LayoutParams(dp(48), dp(48));
            rightLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            rightLp.rightMargin = dp(6);
            bar.addView(right, rightLp);
        }
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(DesignTokens.TOP_BAR_DP)));
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        overlayView = root;
        pageHost.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (fabBtn != null) fabBtn.setVisibility(View.GONE);
        if (animationsEnabled()) {
            root.setAlpha(0f);
            root.animate().alpha(1f)
                    .setDuration(DesignTokens.PAGE_TRANSITION_MS).start();
        }
    }
    private ScrollView scrollBox(LinearLayout box) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(C_BG);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(DesignTokens.PAGE_MARGIN_DP), dp(8), dp(DesignTokens.PAGE_MARGIN_DP), dp(DesignTokens.FAB_CLEARANCE_DP));
        sv.addView(box);
        return sv;
    }
    private int menuIconFor(String title) {
        if (title.contains("账本")) return IconView.BOOK;
        if (title.contains("报销")) return IconView.REIMBURSE;
        if (title.contains("搜索")) return IconView.SEARCH;
        if (title.contains("分期") || title.contains("周期")) return IconView.CYCLE;
        if (title.contains("存钱")) return IconView.PIGGY;
        if (title.contains("订阅")) return IconView.CYCLE;
        if (title.contains("AA") || title.contains("分账")) return IconView.REIMBURSE;
        if (title.contains("信用卡")) return IconView.CARD;
        if (title.contains("资产") || title.contains("账户")) return IconView.WALLET;
        if (title.contains("日历")) return IconView.CALENDAR;
        if (title.contains("报表")) return IconView.REPORT;
        if (title.contains("导入")) return IconView.IMPORT;
        if (title.contains("饭卡")) return IconView.CARD;
        if (title.contains("反馈")) return IconView.FEEDBACK;
        if (title.contains("设置") || title.contains("主题") || title.contains("封面")
                || title.contains("小部件") || title.contains("密码")
                || title.contains("语言") || title.contains("实验室")) return IconView.SETTINGS;
        if (title.contains("标签")) return IconView.TAG;
        if (title.contains("自动记账") || title.contains("日志")
                || title.contains("重复")) return IconView.SHIELD;
        if (title.contains("明细")) return IconView.LIST;
        return IconView.LIST;
    }
    private int menuColorFor(String title) {
        return DesignTokens.menuColor(title, darkMode, C_PRIMARY_TEXT, C_MUTED);
    }
    private View menuRow(String title, String sub, Runnable click) {
        return menuRow(title, sub, click, false);
    }
    private View menuRow(String title, String sub, Runnable click, boolean plain) {
        return menuRow(title, sub, "", click, plain);
    }
    /** v25 drawer row: coloured circle icon, name + sub, right status. */
    private View menuRow(String title, String sub, String status,
                         Runnable click, boolean plain) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // v37: every menu row is a plain paper row (plain param kept
        // for call-site compatibility); hairline separates rows.
        row.setPadding(0, dp(6), 0, dp(6));
        row.setMinimumHeight(dp(DesignTokens.DRAWER_ROW_DP));
        row.setBackground(rippleBg(Color.TRANSPARENT, 0,
                DesignTokens.RADIUS_CONTROL_DP));
        row.setClickable(true); row.setFocusable(true);
        row.setContentDescription(title);
        FrameLayout circle = circleIcon(menuIconFor(title), menuColorFor(title));
        LinearLayout.LayoutParams circleLp = (LinearLayout.LayoutParams) circle.getLayoutParams();
        circleLp.rightMargin = dp(12);
        circle.setLayoutParams(circleLp);
        row.addView(circle);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView mt = text(title, DesignTokens.ROW_TEXT_SP, C_INK, false);
        mt.setSingleLine(true); mt.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(mt);
        if (sub != null && !sub.isEmpty()) {
            TextView ms = text(sub, DesignTokens.SUB_TEXT_SP, C_MUTED, false);
            ms.setSingleLine(true); ms.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(ms);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (status != null && !status.isEmpty()) {
            TextView st = text(status, DesignTokens.SUB_TEXT_SP, C_MUTED, false);
            st.setSingleLine(true);
            st.setEllipsize(TextUtils.TruncateAt.END);
            st.setGravity(Gravity.END);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            stLp.leftMargin = dp(8);
            row.addView(st, stLp);
        }
        row.setOnClickListener(v -> { haptic(v, HapticFeedbackConstants.CLOCK_TICK); click.run(); });
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(row);
        wrap.addView(insetDivider());
        wrap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }
    private interface StrCallback { void on(String s); }
    private void promptText(String title, String hint, String initial, boolean numeric, StrCallback cb) {
        EditText et = input(hint, initial == null ? "" : initial);
        if (numeric) et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        box.addView(et);
        new AlertDialog.Builder(this).setTitle(title).setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> cb.on(et.getText().toString().trim()))
                .show();
    }
    private void pickFromList(String title, List<String> items, StrCallback cb) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(8), dp(16), dp(12));
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).create();
        for (String it : items) {
            list.addView(menuRow(it, "", () -> { dialog.dismiss(); cb.on(it); }));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        dialog.setView(sv);
        dialog.show();
    }
    private void confirm(String title, String msg, Runnable yes) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> yes.run()).show();
    }
    private LinearLayout chipRow(String[] labels, int selected, java.util.function.IntConsumer cb) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(0, dp(4), 0, dp(8));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(rounded(Color.TRANSPARENT, C_BORDER,
                DesignTokens.RADIUS_CONTROL_DP));
        row.setPadding(dp(3), dp(3), dp(3), dp(3));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Button b = baseButton(labels[i]);
            b.setTextSize(13);
            b.setMinHeight(dp(40));
            b.setPadding(dp(6), dp(2), dp(6), dp(2));
            if (i == selected) {
                b.setTextColor(C_ON_PRIMARY);
                b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                b.setBackground(rippleBg(C_PRIMARY, 0, DesignTokens.RADIUS_CONTROL_DP));
            } else {
                b.setTextColor(C_MUTED);
                b.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, dp(42), 1);
            if (i > 0) lp.leftMargin = dp(3);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> cb.accept(idx));
            row.addView(b);
        }
        outer.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        return outer;
    }
    private View groupedTxCards(List<DbHelper.Tx> rows, boolean showBook) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        if (rows.isEmpty()) { box.addView(emptyState("没有数据")); return box; }
        String curDay = null;
        LinearLayout dayCard = null;
        long dayOut = 0, dayIn = 0;
        TextView dayHead = null;
        TextView daySum = null;
        for (DbHelper.Tx t : rows) {
            String day = replicaDayLabel(t.ts);
            if (!day.equals(curDay)) {
                if (daySum != null) daySum.setText("支 " + money(dayOut) + "  收 " + money(dayIn));
                curDay = day; dayOut = 0; dayIn = 0;
                dayCard = card();
                LinearLayout head = new LinearLayout(this);
                head.setOrientation(LinearLayout.HORIZONTAL);
                head.setGravity(Gravity.CENTER_VERTICAL);
                head.setPadding(0, 0, 0, dp(4));
                dayHead = text(day, DesignTokens.DATE_HEAD_SP, C_MUTED, false);
                dayHead.setSingleLine(true);
                dayHead.setEllipsize(TextUtils.TruncateAt.END);
                head.addView(dayHead, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                daySum = text("", 12, C_MUTED, false);
                daySum.setSingleLine(true);
                head.addView(daySum);
                dayCard.addView(head);
                box.addView(dayCard);
            }
            if (counted(t)) {
                if (DbHelper.DIR_IN.equals(t.direction)) dayIn += t.amountCents;
                else dayOut += t.amountCents;
            }
            // v17 video row: category name + note subline, amount right.
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(DesignTokens.LIST_ROW_DP));
            row.setPadding(0, dp(5), 0, dp(5));
            row.setBackground(rippleBg(t.id == highlightTxId
                    ? Color.argb(46, Color.red(C_PRIMARY_TEXT),
                            Color.green(C_PRIMARY_TEXT), Color.blue(C_PRIMARY_TEXT))
                    : Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            row.setClickable(true); row.setFocusable(true);
            boolean pending = UiLogic.isPending(t.title);
            String cat = t.category == null || t.category.isEmpty() ? "其他" : t.category;
            int dash = cat.indexOf('-');
            String catLabel = dash > 0 ? cat.substring(dash + 1) : cat;
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView main = text((t.id == highlightTxId ? "刚记的 · " : "")
                    + (pending ? "⚠ " + catLabel : catLabel),
                    15, pending ? C_WARN : C_INK, false);
            main.setSingleLine(true);
            main.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(main);
            String noteText = t.note == null ? "" : t.note.trim();
            boolean provenanceOnly = noteText.startsWith("通知原文")
                    || noteText.startsWith("无障碍识别")
                    || noteText.startsWith("银行卡动账");
            String subText = !noteText.isEmpty() && !provenanceOnly ? noteText
                    : (t.title == null ? "" : t.title);
            if (!subText.isEmpty() && !subText.equals(catLabel)) {
                TextView subTv = text(subText, 12, C_MUTED, false);
                subTv.setSingleLine(true);
                subTv.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(subTv);
            }
            row.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            boolean in = DbHelper.DIR_IN.equals(t.direction);
            TextView amt = text((in ? "+" : "-") + money(t.amountCents),
                    15, in ? C_INCOME : C_EXPENSE, false);
            amt.setSingleLine(true);
            row.addView(amt);
            row.setContentDescription(catLabel + "，" + (in ? "收入" : "支出")
                    + money(t.amountCents));
            final DbHelper.Tx ft = t;
            row.setOnClickListener(v -> showTxDetailCard(ft));
            if (t.id == highlightTxId) highlightRow = row;
            dayCard.addView(divider());
            dayCard.addView(row);
        }
        if (daySum != null) daySum.setText("支 " + money(dayOut) + "  收 " + money(dayIn));
        return box;
    }



    // ---- v18 首页壁纸：每日随机 / 自定义 / 内置 ----
    private File wallpaperDir() {
        File d = new File(getFilesDir(), "wallpapers");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    private Bitmap decodeScaled(File f) {
        try {
            if (f == null || !f.exists() || f.length() == 0) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= WallpaperLogic.MAX_WIDTH) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Exception e) { return null; }
    }
    private void applyWallpaper(CoverView cv) {
        String mode = WallpaperLogic.normalizeMode(setting("wallpaper_mode", WallpaperLogic.MODE_DAILY));
        Bitmap bmp = null;
        if (WallpaperLogic.MODE_CUSTOM.equals(mode)) {
            bmp = decodeScaled(new File(setting("wallpaper_custom_path", "")));
        } else if (WallpaperLogic.MODE_DAILY.equals(mode)) {
            String path = setting("wallpaper_path", "");
            bmp = decodeScaled(new File(path));
            if (bmp == null) { // fall back to newest cached
                File[] fs = wallpaperDir().listFiles();
                if (fs != null) {
                    java.util.Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    for (File f : fs) if (WallpaperLogic.isWallpaperFile(f.getName())) {
                        bmp = decodeScaled(f); break;
                    }
                }
            }
            maybeFetchWallpaper(false);
        }
        cv.setBitmap(bmp);
    }
    private void maybeFetchWallpaper(boolean force) {
        String mode = WallpaperLogic.normalizeMode(setting("wallpaper_mode", WallpaperLogic.MODE_DAILY));
        String today = WallpaperLogic.dateKey(System.currentTimeMillis());
        if (!WallpaperLogic.shouldFetch(mode, setting("wallpaper_date", ""), today, force)) return;
        if (wallpaperFetching) return;
        wallpaperFetching = true;
        new Thread(() -> {
            String source = "";
            Bitmap bmp = null;
            try {
                int idx = force ? (int) (Math.random() * 8) : 0;
                String json = httpGetText(WallpaperLogic.bingApiUrl(idx));
                String url = WallpaperLogic.bingImageUrl(json);
                if (url != null) {
                    bmp = httpGetBitmap(url);
                    if (bmp != null) source = "Bing 每日壁纸"
                            + (WallpaperLogic.bingCopyright(json).isEmpty() ? ""
                               : " · " + WallpaperLogic.bingCopyright(json));
                }
            } catch (Exception ignored) { }
            if (bmp == null) {
                try {
                    String seed = force ? "billagg-" + System.currentTimeMillis()
                            : WallpaperLogic.seedForDate(today);
                    bmp = httpGetBitmap(WallpaperLogic.picsumUrl(seed));
                    if (bmp != null) source = "Picsum 随机风景";
                } catch (Exception ignored) { }
            }
            final Bitmap fb = bmp;
            final String fsrc = source;
            runOnUiThread(() -> {
                wallpaperFetching = false;
                if (fb == null) return; // silent fallback: cache/builtin stays
                try {
                    Bitmap scaled = scaleToWidth(fb, WallpaperLogic.MAX_WIDTH);
                    String suffix = force ? String.valueOf(System.currentTimeMillis() % 100000) : "";
                    File out = new File(wallpaperDir(),
                            WallpaperLogic.cacheFileName(today, suffix));
                    FileOutputStream fos = new FileOutputStream(out);
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos);
                    fos.close();
                    setSetting("wallpaper_date", today);
                    setSetting("wallpaper_path", out.getAbsolutePath());
                    setSetting("wallpaper_source", fsrc);
                    pruneWallpapers();
                    if (homeCoverView != null) homeCoverView.setBitmap(scaled);
                    if (force) toast("壁纸已换新");
                } catch (Exception ignored) { }
            });
        }).start();
    }
    private Bitmap scaleToWidth(Bitmap b, int maxW) {
        if (b.getWidth() <= maxW) return b;
        int h = WallpaperLogic.scaledHeight(b.getWidth(), b.getHeight(), maxW);
        return Bitmap.createScaledBitmap(b, maxW, Math.max(1, h), true);
    }
    private void pruneWallpapers() {
        try {
            File[] fs = wallpaperDir().listFiles();
            if (fs == null) return;
            List<String> names = new ArrayList<>();
            for (File f : fs) names.add(f.getName());
            for (String n : WallpaperLogic.pruneList(names, WallpaperLogic.KEEP_CACHED))
                new File(wallpaperDir(), n).delete();
        } catch (Exception ignored) { }
    }
    private String httpGetText(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(
                    c.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } finally { c.disconnect(); }
    }
    private Bitmap httpGetBitmap(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(12000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        c.setInstanceFollowRedirects(true);
        try {
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 6 * 1024 * 1024) break; // traffic guard
            }
            in.close();
            byte[] bytes = bos.toByteArray();
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } finally { c.disconnect(); }
    }
    private void pickWallpaperImage() {
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.setType("image/*");
        it.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(it, REQ_PICK_WALLPAPER); }
        catch (Exception e) { toast("打不开图片选择器"); }
    }

    // ---- A 首页（复刻） ----
    private void refreshOverviewReplica() {
        if (overviewBox == null) return;
        overviewBox.removeAllViews();
        long bookId = currentBookId();
        long start = monthStartOffset(homeMonthOffset);
        long end = monthStartOffset(homeMonthOffset + 1);
        List<DbHelper.Tx> rows = txsBetween(start, end, bookId);
        long[] s = sums(rows);
        Calendar mc = Calendar.getInstance(); mc.setTimeInMillis(start);
        String monthLabel = mc.get(Calendar.YEAR) + "年" + (mc.get(Calendar.MONTH) + 1) + "月";
        updateWidgetPrefs();

        // v17 cover: full-bleed 250dp landscape, white line icons
        // overlaid top, book/month/income block bottom-left (video spec).
        FrameLayout cover = new FrameLayout(this);
        CoverView cv = new CoverView(this);
        homeCoverView = cv;
        int seed = 1;
        try { seed = Integer.parseInt(setting("cover_seed", "1")); } catch (Exception ignored) { }
        cv.setSeed(seed);
        cv.setDarkMode(false); // bright landscape even in night UI
        applyWallpaper(cv);
        if (homeStickyTitle != null) homeStickyTitle.setText(monthLabel);
        cover.addView(cv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout coverTop = new LinearLayout(this);
        coverTop.setOrientation(LinearLayout.HORIZONTAL);
        coverTop.setGravity(Gravity.CENTER_VERTICAL);
        coverTop.setPadding(dp(6), dp(6), dp(6), 0);
        View menuBtn = iconTouch(IconView.MENU, Color.WHITE, "菜单");
        menuBtn.setOnClickListener(v -> showDrawer());
        coverTop.addView(menuBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        coverTop.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        coverTop.addView(labeledIcon(IconView.SEARCH, "搜索", "搜索账单",
                this::showSearchPage),
                new LinearLayout.LayoutParams(dp(48), dp(56)));
        coverTop.addView(labeledIcon(IconView.CALENDAR, "日历", "日历",
                this::showCalendarPage),
                new LinearLayout.LayoutParams(dp(48), dp(56)));
        coverTop.addView(labeledIcon(IconView.REPORT, "报表", "报表",
                this::showReportPage),
                new LinearLayout.LayoutParams(dp(48), dp(56)));
        cover.addView(coverTop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout coverTexts = new LinearLayout(this);
        coverTexts.setOrientation(LinearLayout.VERTICAL);
        coverTexts.setPadding(dp(16), 0, dp(16), dp(16));
        TextView bookLine = text(bookName(bookId), 12, Color.WHITE, false);
        bookLine.setShadowLayer(4, 0, 1, Color.argb(150, 0, 0, 0));
        bookLine.setSingleLine(true);
        bookLine.setEllipsize(TextUtils.TruncateAt.END);
        coverTexts.addView(bookLine);
        LinearLayout monthRow = new LinearLayout(this);
        monthRow.setOrientation(LinearLayout.HORIZONTAL);
        monthRow.setGravity(Gravity.CENTER_VERTICAL);
        Button prev = iconButton("‹", "上个月");
        prev.setTextColor(Color.WHITE);
        prev.setTextSize(20);
        prev.setPadding(0, 0, 0, 0);
        prev.setOnClickListener(v -> { homeMonthOffset--; refreshOverview(); });
        monthRow.addView(prev, new LinearLayout.LayoutParams(dp(40), dp(48)));
        TextView monthTv = text(monthLabel, 15, Color.WHITE, true);
        monthTv.setShadowLayer(4, 0, 1, Color.argb(150, 0, 0, 0));
        monthTv.setSingleLine(true);
        monthTv.setEllipsize(TextUtils.TruncateAt.END);
        monthTv.setClickable(true); monthTv.setFocusable(true);
        monthTv.setContentDescription(monthLabel + "，点此回到本月");
        monthTv.setOnClickListener(v -> { homeMonthOffset = 0; refreshOverview(); });
        monthRow.addView(monthTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        Button next = iconButton("›", "下个月");
        next.setTextColor(Color.WHITE);
        next.setTextSize(20);
        next.setPadding(0, 0, 0, 0);
        next.setOnClickListener(v -> { homeMonthOffset++; refreshOverview(); });
        monthRow.addView(next, new LinearLayout.LayoutParams(dp(40), dp(48)));
        coverTexts.addView(monthRow);
        TextView inLabel = text("月收入", 12, Color.WHITE, false);
        inLabel.setShadowLayer(4, 0, 1, Color.argb(150, 0, 0, 0));
        coverTexts.addView(inLabel);
        TextView inBig = text(money(s[1]), DesignTokens.COVER_AMOUNT_SP, Color.WHITE, true);
        inBig.setShadowLayer(6, 0, 2, Color.argb(160, 0, 0, 0));
        inBig.setSingleLine(true);
        // cover amount never ellipsizes (v37)
        inBig.setIncludeFontPadding(false);
        coverTexts.addView(inBig);
        TextView sub = text("月支出 " + money(s[0]) + "    本月结余 " + money(s[1] - s[0]),
                13, Color.WHITE, false);
        sub.setShadowLayer(4, 0, 1, Color.argb(150, 0, 0, 0));
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, dp(4), 0, 0);
        coverTexts.addView(sub);
        FrameLayout.LayoutParams textsLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        textsLp.gravity = Gravity.BOTTOM;
        cover.addView(coverTexts, textsLp);
        LinearLayout.LayoutParams coverLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(DesignTokens.COVER_HEIGHT_DP));
        cover.setLayoutParams(coverLp);
        overviewBox.addView(cover);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(DesignTokens.PAGE_MARGIN_DP), dp(12),
                dp(DesignTokens.PAGE_MARGIN_DP), 0);
        overviewBox.addView(content);

        List<DbHelper.Tx> pendingList = new ArrayList<>();
        for (DbHelper.Tx t : db.list(null, 500)) if (UiLogic.isPending(t.title)) pendingList.add(t);

        // v25 home order: one budget card (还能花 merged in), recent
        // days, one todo card, then the flow. No stacked banners.
        // v26 onboarding: near-empty book gets 3 concrete first steps
        // instead of a wall of zeros; existing users never see it.
        int totalTx = db.list(null, 10000).size();
        if (homeMonthOffset == 0 && UsabilityLogic.showOnboarding(totalTx,
                settingBool("onboarding_dismissed", false))) {
            content.addView(buildOnboardingCard());
        }
        String budgetMode = setting("home_budget_mode", "default");
        if (!"hide".equals(budgetMode) && settingBool("home_budget_module", true)) {
            content.addView(buildBudgetCard(mc, budgetSpent(rows), bookId, s[1]));
        }
        // v37 one-screen one-focus: cover amount leads, todo (actionable)
        // above the chart, chart demoted/shorter, then the flow.
        View todo = buildTodoCard(pendingList);
        if (todo != null) content.addView(todo);
        String range = setting("home_recent_range", "7");
        if (!rows.isEmpty() && !"hide".equals(range) && settingBool("home_week_module", true)) {
            content.addView(buildRecentChart(range));
        }

        // flow grouped by day (this month)
        TextView flowTitle = sectionTitle(monthLabel + "流水");
        content.addView(flowTitle);
        if (rows.isEmpty()) {
            LinearLayout c = card();
            c.addView(emptyState("本月还没有记录。\n付款后会自动记上，也可以点右下「+」记一笔。"));
            content.addView(c);
        } else {
            content.addView(groupedTxCards(rows, false));
        }
        updatePendingBadge();
    }

    private long budgetFor(Calendar mc, long bookId) {
        String period = "year".equals(setting("home_budget_mode", "default")) ? "year" : "month";
        for (Map<String,String> b : db.queryRows("budgets", null, null, "id DESC")) {
            if (!period.equals(b.get("period"))) continue;
            long bb = 0; try { bb = Long.parseLong(b.get("book_id")); } catch (Exception ignored) { }
            if (bb != 0 && bb != bookId) continue;
            int y = 0, m = 0;
            try { y = Integer.parseInt(b.get("year")); m = Integer.parseInt(b.get("month")); } catch (Exception ignored) { }
            if (y != 0 && y != mc.get(Calendar.YEAR)) continue;
            if ("month".equals(period) && m != 0 && m != mc.get(Calendar.MONTH) + 1) continue;
            try { return Long.parseLong(b.get("amount_cents")); } catch (Exception e) { return 0; }
        }
        return 0;
    }
    /** v25: budget + 还能花 in one card. Current month leads with
     *  还能花 (budget/income - spent - pending - savings goal); other
     *  months just show the budget remainder. */
    private View buildOnboardingCard() {
        LinearLayout c = card();
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text("三步上手", DesignTokens.CARD_TITLE_SP, C_INK, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button dismiss = textButton("知道了");
        dismiss.setOnClickListener(v -> {
            setSetting("onboarding_dismissed", "1"); refreshOverview();
        });
        head.addView(dismiss);
        c.addView(head);
        c.addView(text("记账不用一笔笔手填：开自动记账后，微信/支付宝付款收款会自动记上，饭卡一键抓取。",
                DesignTokens.SUB_TEXT_SP, C_MUTED, false));
        String[][] steps = {
                {"1  开自动记账", "去导入页开启通知使用权"},
                {"2  抓饭卡账单", "登录学校饭卡，逐笔导入"},
                {"3  先记一笔", "点右下 + 试试午餐 12 元"}};
        Runnable[] acts = {
                () -> showTab(2),
                () -> showTab(3),
                () -> showTxDialog(null)};
        for (int i = 0; i < steps.length; i++) {
            final int idx = i;
            LinearLayout row = listRow(i == 0 ? IconView.SHIELD
                    : i == 1 ? IconView.CARD : IconView.PLUS,
                    C_PRIMARY_TEXT, steps[i][0], steps[i][1], "", C_MUTED,
                    true, acts[idx]);
            row.setMinimumHeight(dp(52));
            c.addView(row);
        }
        return c;
    }
    private View buildBudgetCard(Calendar mc, long spentOut, long bookId,
                                 long monthIncome) {
        LinearLayout c = card();
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text("预算", DesignTokens.CARD_TITLE_SP, C_INK, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button setBtn = textButton("设置");
        setBtn.setOnClickListener(v -> showBudgetDialog(mc, bookId));
        head.addView(setBtn);
        c.addView(head);
        long budget = budgetFor(mc, bookId);
        boolean currentMonth = homeMonthOffset == 0;
        if (currentMonth && UsabilityLogic.budgetNeedsGuide(budget, monthIncome)) {
            TextView tv = text("设个月预算（比如生活费 1500），这里就会算出本月还能花多少、日均多少。",
                    DesignTokens.BODY_SP, C_MUTED, false);
            tv.setPadding(0, dp(10), 0, dp(4));
            c.addView(tv);
            Button setBudget = primaryButton("设置月预算");
            setBudget.setOnClickListener(v -> promptText("设置月预算", "金额（元），如 1500", "", true, val -> {
                long cents = parseCents(val);
                if (cents <= 0) { toast("金额要大于 0"); return; }
                android.content.ContentValues v2 = new android.content.ContentValues();
                v2.put("book_id", bookId); v2.put("period", "month");
                v2.put("year", mc.get(Calendar.YEAR));
                v2.put("month", mc.get(Calendar.MONTH) + 1);
                v2.put("amount_cents", cents);
                db.insertRow("budgets", v2);
                toast("预算已设置"); refreshOverview();
            }));
            c.addView(setBudget);
        } else if (currentMonth) {
            long base = budget > 0 ? budget : monthIncome;
            long pending = pendingOutflowUntil(monthStartOffset(1));
            long savingsGoal = 0;
            for (Map<String,String> plan : db.queryRows("savings", null, null, "id ASC"))
                savingsGoal += parseLongSafe(plan.get("base_cents"));
            long spendable = FeatureLogic.spendable(base, spentOut, pending, savingsGoal);
            int daysInMonth = mc.getActualMaximum(Calendar.DAY_OF_MONTH);
            int remainingDays = Math.max(1, daysInMonth
                    - Calendar.getInstance().get(Calendar.DAY_OF_MONTH) + 1);
            long perDay = FeatureLogic.spendablePerDay(spendable, remainingDays);
            LinearLayout labelRow = new LinearLayout(this);
            labelRow.setOrientation(LinearLayout.HORIZONTAL);
            labelRow.setGravity(Gravity.CENTER_VERTICAL);
            labelRow.setPadding(0, dp(6), 0, 0);
            labelRow.addView(text("本月还能花", DesignTokens.SUB_TEXT_SP, C_MUTED, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            labelRow.addView(text("日均 " + money(perDay), DesignTokens.SUB_TEXT_SP,
                    spendable < 0 ? C_EXPENSE : C_MUTED, false));
            c.addView(labelRow);
            TextView big = text(money(spendable), DesignTokens.SUMMARY_AMOUNT_SP,
                    spendable < 0 ? C_EXPENSE : C_INK, true);
            big.setSingleLine(true); // amounts never ellipsize
            c.addView(big);
            if (base > 0) c.addView(bar((double) spentOut / base,
                    spendable < 0 ? C_EXPENSE : C_PRIMARY_TEXT));
            StringBuilder sub = new StringBuilder();
            if (budget > 0) {
                sub.append("预算剩余 ").append(money(budget - spentOut))
                        .append(" / 总额 ").append(money(budget));
            } else {
                sub.append("未设预算，按本月收入 ").append(money(monthIncome)).append(" 算");
            }
            if (pending > 0) sub.append(" · 待付 ").append(money(pending));
            if (savingsGoal > 0) sub.append(" · 存钱目标 ").append(money(savingsGoal));
            if (spendable < 0) sub.append("\n已经超了，接下来每天少花点");
            TextView subTv = text(sub.toString(), DesignTokens.SUB_TEXT_SP, C_MUTED, false);
            subTv.setPadding(0, dp(8), 0, 0);
            c.addView(subTv);
        } else if (budget <= 0) {
            TextView tv = text("未设置预算，点「设置」设定月预算或年预算",
                    DesignTokens.BODY_SP, C_MUTED, false);
            tv.setPadding(0, dp(10), 0, dp(4));
            c.addView(tv);
        } else {
            long remain = budget - spentOut;
            TextView tv = text("剩余 " + money(remain) + " / 总额 " + money(budget)
                    + "（已用 " + String.format(Locale.CHINA, "%.0f%%",
                    ReplicaLogic.percentUsed(budget / 100.0, spentOut / 100.0)) + "）",
                    DesignTokens.BODY_SP, remain < 0 ? C_EXPENSE : C_INK, true);
            tv.setPadding(0, dp(10), 0, 0);
            c.addView(tv);
            c.addView(bar((double) spentOut / budget,
                    remain < 0 ? C_EXPENSE : C_PRIMARY_TEXT));
        }
        return c;
    }
    private void showBudgetDialog(Calendar mc, long bookId) {
        List<String> items = new ArrayList<>();
        items.add("设置月预算"); items.add("设置年预算");
        items.add("首页预算模块：默认"); items.add("首页预算模块：月度优先");
        items.add("首页预算模块：年度优先"); items.add("首页预算模块：隐藏");
        pickFromList("预算", items, pick -> {
            if (pick.contains("模块")) {
                String mode = pick.contains("隐藏") ? "hide"
                        : pick.contains("年度") ? "year" : pick.contains("月度") ? "month" : "default";
                setSetting("home_budget_mode", mode);
                refreshOverview();
                return;
            }
            boolean year = pick.contains("年预算");
            promptText(pick, "金额（元）", "", true, val -> {
                long cents = parseCents(val);
                if (cents <= 0) { toast("金额要大于 0"); return; }
                android.content.ContentValues v = new android.content.ContentValues();
                v.put("book_id", bookId);
                v.put("period", year ? "year" : "month");
                v.put("year", mc.get(Calendar.YEAR));
                v.put("month", year ? 0 : mc.get(Calendar.MONTH) + 1);
                v.put("amount_cents", cents);
                db.insertRow("budgets", v);
                toast("预算已设置");
                refreshOverview();
            });
        });
    }
    private View buildRecentChart(String range) {
        LinearLayout c = card();
        int days = "week".equals(range) ? 7 : "15".equals(range) ? 15 : 7;
        String dataType = setting("home_recent_type", "out");
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        String title = "week".equals(range) ? "本周支出" : "最近" + days + "日" + ("both".equals(dataType) ? "收&支" : "支出");
        head.addView(text(title, 15, C_INK, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button cfg = textButton("设置");
        cfg.setOnClickListener(v -> {
            List<String> items = new ArrayList<>();
            items.add("数据类型：支出"); items.add("数据类型：收&支");
            items.add("范围：本周"); items.add("范围：最近7日");
            items.add("范围：最近15日"); items.add("范围：不显示");
            pickFromList("最近几日模块", items, pick -> {
                if (pick.startsWith("数据类型")) setSetting("home_recent_type", pick.contains("收&支") ? "both" : "out");
                else if (pick.contains("本周")) setSetting("home_recent_range", "week");
                else if (pick.contains("15")) setSetting("home_recent_range", "15");
                else if (pick.contains("不显示")) setSetting("home_recent_range", "hide");
                else setSetting("home_recent_range", "7");
                refreshOverview();
            });
        });
        head.addView(cfg);
        c.addView(head);
        long today = startOfDay(System.currentTimeMillis());
        long startDay;
        if ("week".equals(range)) {
            Calendar cal = Calendar.getInstance();
            int dow = cal.get(Calendar.DAY_OF_WEEK);
            int back = (dow + 5) % 7; // Monday start
            startDay = today - back * 86400000L;
            days = 7;
        } else {
            startDay = today - (days - 1) * 86400000L;
        }
        String[] labels = new String[days];
        double[] values = new double[days];
        int[] colors = new int[days];
        String[] wk = {"日","一","二","三","四","五","六"};
        long total = 0;
        List<DbHelper.Tx> rows = txsBetween(startDay, today + 86400000L, currentBookId());
        for (int i = 0; i < days; i++) {
            long d0 = startDay + i * 86400000L;
            Calendar cal = Calendar.getInstance(); cal.setTimeInMillis(d0);
            labels[i] = wk[cal.get(Calendar.DAY_OF_WEEK) - 1];
            long out = 0, in = 0;
            for (DbHelper.Tx t : rows) {
                if (t.ts >= d0 && t.ts < d0 + 86400000L && counted(t)) {
                    if (DbHelper.DIR_IN.equals(t.direction)) in += t.amountCents; else out += t.amountCents;
                }
            }
            long v = "both".equals(dataType) ? (in - out) : out;
            values[i] = v / 100.0;
            total += out;
            colors[i] = "both".equals(dataType) ? (v >= 0 ? C_INCOME : C_EXPENSE) : C_PRIMARY_TEXT;
        }
        c.addView(text("总计支出 " + money(total), 13, C_MUTED, false));
        Charts.BarChartView chart = new Charts.BarChartView(this);
        chart.setData(labels, values, colors, C_MUTED, C_BORDER);
        chart.setAnimationEnabled(settingBool("lab_chart_anim", true));
        c.addView(chart, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(120)));
        return c;
    }

    // ---- D 抽屉 ----
    private void showDrawer() {
        LinearLayout box = new LinearLayout(this);
        String nick = setting("nickname", "Kumu");
        long firstUse = 0;
        try { firstUse = Long.parseLong(setting("first_use_ts", "0")); } catch (Exception ignored) { }
        if (firstUse == 0) { firstUse = System.currentTimeMillis(); setSetting("first_use_ts", String.valueOf(firstUse)); }
        long usedDays = Math.max(1, (System.currentTimeMillis() - firstUse) / 86400000L + 1);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(4), dp(16), dp(4), dp(14));
        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        // v31: drawer head shows the app logo (三弧抱账, Kumu 选定)
        ImageView avatar = new ImageView(this);
        avatar.setImageResource(R.mipmap.ic_launcher);
        avatar.setContentDescription("聚合账单标志");
        avatar.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(52)));
        headRow.addView(avatar);
        LinearLayout headTexts = new LinearLayout(this);
        headTexts.setOrientation(LinearLayout.VERTICAL);
        headTexts.setPadding(dp(12), 0, 0, 0);
        LinearLayout nickRow = new LinearLayout(this);
        nickRow.setOrientation(LinearLayout.HORIZONTAL);
        nickRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView nickTv = text(nick, 18, C_INK, true);
        nickTv.setSingleLine(true);
        nickTv.setEllipsize(TextUtils.TruncateAt.END);
        nickRow.addView(nickTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView badge = badge("全功能已解锁", C_PRIMARY_TEXT);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.leftMargin = dp(8);
        nickRow.addView(badge, badgeLp);
        headTexts.addView(nickRow);
        headTexts.addView(text("已使用 " + usedDays + " 天", 13, C_MUTED, false));
        headRow.addView(headTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button editNick = secondaryButton("改昵称");
        editNick.setOnClickListener(v -> promptText("昵称（只存本机）", "昵称", nick, false, val -> {
            if (!val.isEmpty()) { setSetting("nickname", val); showDrawer(); }
        }));
        headRow.addView(editNick);
        head.addView(headRow);
        box.addView(head);
        // v37: quick chips removed — 搜索/导入/饭卡 rows below are the
        // single entry (no chip/row duplication).
        // v25 drawer IA: five groups; every row carries a quiet
        // right-hand status so the drawer reads like the home page.
        int pendingN = 0;
        long reimbursePending = 0;
        for (DbHelper.Tx t : db.list(null, 10000)) {
            if (UiLogic.isPending(t.title)) pendingN++;
            if (t.reimburseStatus == 1) reimbursePending += t.amountCents;
        }
        Calendar nowCal = Calendar.getInstance();
        long curBudget = budgetFor(nowCal, currentBookId());
        long curSpent = budgetSpent(txsBetween(monthStartOffset(0),
                monthStartOffset(1), currentBookId()));
        int savingsN = db.queryRows("savings", null, null, "id ASC").size();
        int planN = 0;
        for (Map<String,String> m : db.queryRows("recurring", null, null, "id ASC"))
            if (!"0".equals(m.get("enabled"))) planN++;
        planN += db.queryRows("installments", null, null, "id ASC").size();
        long subMonthly = 0;
        for (Map<String,String> m : db.queryRows("subscriptions", null, null, "id ASC"))
            if ("1".equals(m.get("active")))
                subMonthly += FeatureLogic.subMonthlyCost(
                        parseLongSafe(m.get("amount_cents")), m.get("cycle"));
        long aaReceivable = 0;
        for (Map<String,String> sp : db.queryRows("splits", null, null, "id ASC")) {
            for (Map<String,String> sh : db.queryRows("split_shares",
                    "split_id=?", new String[]{sp.get("id")}, "id ASC")) {
                if (!"1".equals(sh.get("settled"))
                        && !sh.get("person").equals(sp.get("payer")))
                    aaReceivable += parseLongSafe(sh.get("share_cents"));
            }
        }
        long nextRepay = 0;
        for (Map<String,String> m : db.queryRows("credit_cards", null, null, "id ASC")) {
            if (parseLongSafe(m.get("used_cents")) <= 0) continue;
            long r = FeatureLogic.nextDayOfMonth(
                    (int) parseLongSafe(m.get("repay_day")), System.currentTimeMillis());
            if (nextRepay == 0 || r < nextRepay) nextRepay = r;
        }
        long netWorth = -creditDebtTotal();
        for (long v : accountBalances().values()) netWorth += v;
        String repayStatus = "";
        if (nextRepay > 0) {
            Calendar rc = Calendar.getInstance();
            rc.setTimeInMillis(nextRepay);
            repayStatus = (rc.get(Calendar.MONTH) + 1) + "月"
                    + rc.get(Calendar.DAY_OF_MONTH) + "日还款";
        }

        box.addView(groupLabel(DesignTokens.DRAWER_GROUPS[0]));
        box.addView(menuRow("明细", "全部流水与筛选",
                pendingN > 0 ? pendingN + " 笔待填" : "",
                () -> { closeOverlay(); showTab(1); }, true));
        box.addView(menuRow("我的账本", "切换与管理账本",
                bookName(currentBookId()), this::showBooksPage, true));
        box.addView(menuRow("搜索账单", "分类、备注、标签、金额", "",
                this::showSearchPage, true));
        box.addView(groupLabel(DesignTokens.DRAWER_GROUPS[1]));
        box.addView(menuRow("预算与存钱", "月预算和存钱计划",
                curBudget > 0 ? "剩余 " + money(curBudget - curSpent)
                        : savingsN > 0 ? savingsN + " 个计划" : "未设预算",
                this::showSavingsPage, true));
        box.addView(menuRow("分期 · 周期", "分期任务与周期记账",
                planN > 0 ? planN + " 个进行中" : "",
                this::showInstallRecurringPage, true));
        box.addView(menuRow("订阅", "续费提醒与月成本",
                subMonthly > 0 ? "月 " + money(subMonthly) : "",
                this::showSubscriptionsPage, true));
        box.addView(groupLabel(DesignTokens.DRAWER_GROUPS[2]));
        box.addView(menuRow("AA分账", "聚餐、宿舍、旅行拼单",
                aaReceivable > 0 ? "待收 " + money(aaReceivable) : "",
                this::showSplitsPage, true));
        box.addView(menuRow("报销管理", "待报销与已报销",
                reimbursePending > 0 ? "待报销 " + money(reimbursePending) : "",
                this::showReimbursePage, true));
        box.addView(menuRow("信用卡", "额度与还款提醒", repayStatus,
                this::showCreditCardsPage, true));
        box.addView(groupLabel(DesignTokens.DRAWER_GROUPS[3]));
        box.addView(menuRow("资产", "账户、净资产与预测",
                "净资产 " + money(netWorth), this::showAccountsPage, true));
        box.addView(menuRow("报表", "月 / 年统计与洞察", "",
                this::showReportPage, true));
        box.addView(menuRow("日历", "按日看收支", "",
                this::showCalendarPage, true));
        box.addView(groupLabel(DesignTokens.DRAWER_GROUPS[4]));
        box.addView(menuRow("导入账单", "账单文件与自动记账状态", "",
                () -> { closeOverlay(); showTab(2); }, true));
        box.addView(menuRow("学校饭卡", "自动重登与逐笔抓取", "",
                () -> { closeOverlay(); showTab(3); }, true));
        box.addView(menuRow("意见反馈", "本地记录，可导出文本", "",
                this::showFeedbackPage, true));
        box.addView(menuRow("设置 · 关于", "主题、封面、备份、密码", "",
                this::showSettingsPage, true));
        // v17 drawer: 78% pure-black panel sliding from the left.
        closeOverlay();
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(Color.argb(150, 0, 0, 0));
        dim.setOnClickListener(v -> closeOverlay());
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(C_BG); // v37 paper drawer
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(10), dp(16), dp(16));
        sv.addView(box);
        panel.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        int panelW = (int) (getResources().getDisplayMetrics().widthPixels
                * DesignTokens.DRAWER_WIDTH_PERCENT / 100f);
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                panelW, ViewGroup.LayoutParams.MATCH_PARENT);
        panelLp.gravity = Gravity.START;
        panel.setOnClickListener(v -> { });
        dim.addView(panel, panelLp);
        overlayView = dim;
        drawerDim = dim; drawerPanel = panel;
        pageHost.addView(dim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (fabBtn != null) fabBtn.setVisibility(View.GONE);
        if (animationsEnabled()) {
            panel.setTranslationX(-panelW);
            panel.animate().translationX(0f).setDuration(DesignTokens.ENTRY_ENTER_MS).start();
        }
    }
    private void showFeedbackPage() {
        LinearLayout box = new LinearLayout(this);
        box.addView(sectionTitle("意见反馈（本地）"));
        box.addView(text("没有服务器，内容只存本机；可导出为文本后自行发送。", 13, C_MUTED, false));
        EditText et = input("写下你的意见或问题", setting("feedback_draft", ""));
        et.setSingleLine(false);
        et.setMinLines(4);
        box.addView(et);
        Button save = primaryButton("保存到本机");
        save.setOnClickListener(v -> { setSetting("feedback_draft", et.getText().toString()); toast("已保存"); });
        box.addView(save);
        Button share = secondaryButton("导出 / 分享文本");
        share.setOnClickListener(v -> shareText("聚合账单意见反馈", et.getText().toString()));
        box.addView(share);
        showOverlay("意见反馈", scrollBox(box));
    }
    private void shareText(String title, String body) {
        Intent it = new Intent(Intent.ACTION_SEND);
        it.setType("text/plain");
        it.putExtra(Intent.EXTRA_SUBJECT, title);
        it.putExtra(Intent.EXTRA_TEXT, body);
        try { startActivity(Intent.createChooser(it, title)); }
        catch (Exception e) { toast("没有可分享的应用"); }
    }


    // ---- B 日历页 ----
    private String lunarLabel(long ts) {
        try {
            android.icu.util.ChineseCalendar cc = new android.icu.util.ChineseCalendar();
            cc.setTimeInMillis(ts);
            int m = cc.get(android.icu.util.ChineseCalendar.MONTH) + 1;
            int d = cc.get(android.icu.util.ChineseCalendar.DAY_OF_MONTH);
            String[] dm = {"正","二","三","四","五","六","七","八","九","十","冬","腊"};
            String[] dd = {"初一","初二","初三","初四","初五","初六","初七","初八","初九","初十",
                    "十一","十二","十三","十四","十五","十六","十七","十八","十九","二十",
                    "廿一","廿二","廿三","廿四","廿五","廿六","廿七","廿八","廿九","三十"};
            if (d == 1) return dm[Math.min(m - 1, 11)] + "月";
            return dd[Math.min(d - 1, 29)];
        } catch (Exception e) { return ""; }
    }
    private String festivalLabel(Calendar c) {
        int m = c.get(Calendar.MONTH) + 1, d = c.get(Calendar.DAY_OF_MONTH);
        if (m == 1 && d == 1) return "元旦";
        if (m == 5 && d == 1) return "劳动节";
        if (m == 10 && d == 1) return "国庆";
        if (m == 12 && d == 25) return "圣诞";
        return "";
    }
    /** v34 mode capsule inside the calendar card (reference layout):
     *  dark track, selected segment lighter pill. */
    private View calModeCapsule() {
        String[] labels = {"收&支", "结余", "收入", "支出"};
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setGravity(Gravity.CENTER_VERTICAL);
        track.setBackground(rounded(C_BG, 0, DesignTokens.RADIUS_PILL_DP));
        track.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean sel = calMode == i;
            TextView seg = text(labels[i], 14, sel ? C_INK : C_MUTED, sel);
            seg.setGravity(Gravity.CENTER);
            seg.setSingleLine(true);
            seg.setMinimumHeight(dp(40));
            seg.setPadding(dp(6), dp(9), dp(6), dp(9));
            if (sel) seg.setBackground(rounded(C_PRIMARY_SOFT, 0, DesignTokens.RADIUS_CONTROL_DP));
            seg.setClickable(true); seg.setFocusable(true);
            seg.setContentDescription("日历模式" + labels[i]);
            seg.setOnClickListener(v -> { calMode = idx; showCalendarPage(); });
            track.addView(seg, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(10);
        tlp.leftMargin = dp(28);
        tlp.rightMargin = dp(28);
        wrap.addView(track, tlp);
        return wrap;
    }

    /** v34 fixed round action on the calendar page (+ / 今）. */
    private Button calRoundButton(String label, int bg, int fg, String desc) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(20);
        b.setTextColor(fg);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setMinWidth(0); b.setMinHeight(0);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(rippleBg(bg, 0, DesignTokens.RADIUS_PILL_DP));
        b.setElevation(dp(6));
        b.setContentDescription(desc);
        return b;
    }

    private void showCalendarPage() {
        long todayStart = startOfDay(System.currentTimeMillis());
        // v34: default selection is today, not an arbitrary day.
        if (calSelectedDay < 0) {
            calMonthOffset = 0;
            calSelectedDay = todayStart;
        }
        LinearLayout box = new LinearLayout(this);
        long start = monthStartOffset(calMonthOffset);
        long end = monthStartOffset(calMonthOffset + 1);
        Calendar mc = Calendar.getInstance(); mc.setTimeInMillis(start);
        String monthLabel = mc.get(Calendar.YEAR) + "年" + (mc.get(Calendar.MONTH) + 1) + "月";
        List<DbHelper.Tx> rows = txsBetween(start, end, currentBookId());
        long[] ms = sums(rows);
        int daysInMonth = mc.getActualMaximum(Calendar.DAY_OF_MONTH);
        long[] dayOut = new long[daysInMonth + 1];
        long[] dayIn = new long[daysInMonth + 1];
        for (DbHelper.Tx t : rows) {
            if (!counted(t)) continue;
            Calendar c = Calendar.getInstance(); c.setTimeInMillis(t.ts);
            int d = c.get(Calendar.DAY_OF_MONTH);
            if (DbHelper.DIR_IN.equals(t.direction)) dayIn[d] += t.amountCents;
            else dayOut[d] += t.amountCents;
        }
        // Calendar lives inside one card (reference layout, v34).
        LinearLayout calCard = card();
        calCard.setPadding(0, dp(8), 0, dp(12));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Button prev = iconButton("‹", "上月");
        prev.setTextColor(C_INK);
        prev.setOnClickListener(v -> {
            int dom = selectedDayOfMonth();
            calMonthOffset--;
            selectDayInShownMonth(dom);
            showCalendarPage();
        });
        head.addView(prev);
        TextView mt = text(monthLabel, 16, C_INK, true);
        mt.setSingleLine(true); mt.setEllipsize(TextUtils.TruncateAt.END);
        mt.setGravity(Gravity.CENTER);
        head.addView(mt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button next = iconButton("›", "下月");
        next.setTextColor(C_INK);
        next.setOnClickListener(v -> {
            int dom = selectedDayOfMonth();
            calMonthOffset++;
            selectDayInShownMonth(dom);
            showCalendarPage();
        });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.leftMargin = dp(6);
        head.addView(next, nlp);
        calCard.addView(head);
        // weekday header, Monday first (reference layout, v34)
        LinearLayout wkRow = new LinearLayout(this);
        wkRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] wk = {"一","二","三","四","五","六","日"};
        for (String w : wk) {
            TextView tv = text(w, 13, C_MUTED, true);
            tv.setGravity(Gravity.CENTER);
            wkRow.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        calCard.addView(wkRow);
        long maxVal = 1;
        for (int d = 1; d <= daysInMonth; d++) {
            long v = calMode == 2 ? dayIn[d] : calMode == 3 ? dayOut[d]
                    : Math.abs(dayIn[d] - dayOut[d]);
            if (v > maxVal) maxVal = v;
        }
        int lead = CalendarLogic.mondayLead(
                mc.get(Calendar.YEAR), mc.get(Calendar.MONTH) + 1);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout weekRow = null;
        for (int cell = 0; cell < lead + daysInMonth; cell++) {
            if (cell % 7 == 0) {
                weekRow = new LinearLayout(this);
                weekRow.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(weekRow);
            }
            if (cell < lead) {
                weekRow.addView(new View(this),
                        new LinearLayout.LayoutParams(0, dp(68), 1));
                continue;
            }
            int d = cell - lead + 1;
            Calendar dc = Calendar.getInstance(); dc.setTimeInMillis(start);
            dc.set(Calendar.DAY_OF_MONTH, d);
            long dayTs = startOfDay(dc.getTimeInMillis());
            LinearLayout cellBox = new LinearLayout(this);
            cellBox.setOrientation(LinearLayout.VERTICAL);
            cellBox.setGravity(Gravity.CENTER);
            cellBox.setPadding(dp(1), dp(3), dp(1), dp(3));
            cellBox.setMinimumHeight(dp(68));
            long val = calMode == 2 ? dayIn[d] : calMode == 3 ? dayOut[d]
                    : calMode == 1 ? (dayIn[d] - dayOut[d]) : (dayIn[d] + dayOut[d]);
            int level = settingBool("lab_heat", true)
                    ? ReplicaLogic.heatLevel(Math.abs(val) / 100.0, maxVal / 100.0) : 0;
            boolean positive = calMode == 2 || (calMode != 3 && dayIn[d] >= dayOut[d]);
            int baseColor = positive ? C_INCOME : C_EXPENSE;
            int alpha = level == 0 ? 0 : 30 + level * 34;
            int bg = alpha == 0 ? Color.TRANSPARENT
                    : Color.argb(alpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor));
            boolean isToday = dayTs == todayStart;
            boolean isSel = calSelectedDay == dayTs;
            if (isSel) bg = C_PRIMARY_SOFT;
            cellBox.setBackground(rounded(bg,
                    isSel ? C_PRIMARY_TEXT : (isToday ? C_PRIMARY_TEXT : 0),
                    isSel || isToday ? 12 : 10));
            cellBox.setClickable(true); cellBox.setFocusable(true);
            cellBox.setContentDescription(d + "日，支出" + money(dayOut[d])
                    + "，收入" + money(dayIn[d]) + "，点选后点加号记这天");
            TextView dayTv = text(String.valueOf(d), 15,
                    isToday ? C_PRIMARY_TEXT : C_INK, isToday || isSel);
            dayTv.setGravity(Gravity.CENTER);
            cellBox.addView(dayTv);
            List<String> amtLines = CalendarLogic.cellAmountLines(
                    calMode, dayIn[d], dayOut[d]);
            // Lunar / festival / solar term line; dropped only when two
            // amount lines need the space (amounts win, never truncated).
            if (amtLines.size() < 2) {
                String fest = festivalLabel(dc);
                String term = CalendarLogic.solarTerm(dc.get(Calendar.YEAR),
                        dc.get(Calendar.MONTH) + 1, d);
                String sub = !fest.isEmpty() ? fest
                        : !term.isEmpty() ? term : lunarLabel(dayTs);
                TextView lunar = text(sub, 11,
                        fest.isEmpty() && term.isEmpty() ? C_MUTED : C_PRIMARY_TEXT,
                        false);
                lunar.setGravity(Gravity.CENTER);
                lunar.setSingleLine(true);
                cellBox.addView(lunar);
            }
            for (String line : amtLines) {
                TextView amtTv = text(line, 10,
                        line.startsWith("+") ? C_INCOME : C_EXPENSE, false);
                amtTv.setGravity(Gravity.CENTER);
                amtTv.setSingleLine(true);
                cellBox.addView(amtTv);
            }
            final long fDay = dayTs;
            cellBox.setOnClickListener(v -> {
                long nowMs = System.currentTimeMillis();
                if (CalendarLogic.isDoubleTap(calLastTapMs, calLastTapDay,
                        nowMs, fDay)) {
                    calLastTapMs = 0;
                    calLastTapDay = -1;
                    showEntryForCalendarDay(fDay);
                    return;
                }
                calLastTapMs = nowMs;
                calLastTapDay = fDay;
                calSelectedDay = fDay;
                showCalendarPage();
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(68), 1);
            clp.setMargins(dp(2), dp(2), dp(2), dp(2));
            weekRow.addView(cellBox, clp);
        }
        // pad last week
        if (weekRow != null) {
            int rem = (lead + daysInMonth) % 7;
            if (rem != 0) for (int i = rem; i < 7; i++)
                weekRow.addView(new View(this), new LinearLayout.LayoutParams(0, dp(68), 1));
        }
        calCard.addView(grid);
        calCard.addView(calModeCapsule());
        TextView sumLine = text(
                CalendarLogic.monthSummaryLine(ms[1], ms[0]), 13, C_MUTED, false);
        sumLine.setSingleLine(true);
        sumLine.setEllipsize(TextUtils.TruncateAt.END);
        sumLine.setPadding(dp(6), dp(10), dp(6), 0);
        calCard.addView(sumLine);
        box.addView(calCard);
        if (calSelectedDay >= start && calSelectedDay < end) {
            box.addView(sectionTitle(replicaDayLabel(calSelectedDay) + "流水"));
            List<DbHelper.Tx> dayRows = txsBetween(calSelectedDay, calSelectedDay + 86400000L, currentBookId());
            box.addView(groupedTxCards(dayRows, false));
            if (dayRows.isEmpty()) {
                box.addView(text("这天还没有记录，点下面 + 记一笔", 13, C_MUTED, false));
            }
        } else {
            box.addView(text("点选某一天查看当天流水，再点 + 记那天", 13, C_MUTED, false));
        }
        // Fixed bottom actions over the scroll area: blue + (centre,
        // records the selected day) and 今 (right, back to today).
        FrameLayout frame = new FrameLayout(this);
        frame.addView(scrollBox(box), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        Button plus = calRoundButton("+", C_PRIMARY_TEXT, Color.WHITE,
                "记选中日一笔");
        plus.setOnClickListener(v -> showEntryForCalendarDay(
                calSelectedDay >= start && calSelectedDay < end
                        ? calSelectedDay : todayStart));
        FrameLayout.LayoutParams plusLp = new FrameLayout.LayoutParams(dp(64), dp(64));
        plusLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        plusLp.bottomMargin = dp(24);
        frame.addView(plus, plusLp);
        Button todayBtn = calRoundButton("今", C_TRACK, C_PRIMARY_TEXT, "回到今天");
        todayBtn.setTextSize(20);
        todayBtn.setOnClickListener(v -> {
            calMonthOffset = 0;
            calSelectedDay = todayStart;
            showCalendarPage();
        });
        FrameLayout.LayoutParams todayLp = new FrameLayout.LayoutParams(dp(64), dp(64));
        todayLp.gravity = Gravity.BOTTOM | Gravity.END;
        todayLp.setMargins(0, 0, dp(16), dp(24));
        frame.addView(todayBtn, todayLp);
        showOverlay("日历", frame);
    }

    private int selectedDayOfMonth() {
        if (calSelectedDay < 0) return 1;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(calSelectedDay);
        return c.get(Calendar.DAY_OF_MONTH);
    }

    /** After month navigation keep the same day-of-month, clamped. */
    private void selectDayInShownMonth(int dayOfMonth) {
        long start = monthStartOffset(calMonthOffset);
        Calendar mc = Calendar.getInstance(); mc.setTimeInMillis(start);
        int dom = CalendarLogic.clampedDay(dayOfMonth,
                mc.getActualMaximum(Calendar.DAY_OF_MONTH));
        mc.set(Calendar.DAY_OF_MONTH, dom);
        calSelectedDay = startOfDay(mc.getTimeInMillis());
    }

    // ---- C 报表页 ----
    private void showReportFilter() {

        List<String> items = new ArrayList<>();
        items.add("全部账本");
        for (Map<String,String> b : db.queryRows("books", null, null, "id ASC"))
            items.add("账本：" + b.get("name"));
        for (String src : SOURCES) items.add("来源：" + src);
        items.add("来源：全部");
        pickFromList("报表筛选", items, pick -> {
            if (pick.equals("全部账本")) setSetting("current_book", "0");
            else if (pick.startsWith("账本：")) {
                for (Map<String,String> b : db.queryRows("books", null, null, "id ASC"))
                    if (pick.equals("账本：" + b.get("name"))) setSetting("current_book", b.get("id"));
            } else if (pick.startsWith("来源：")) {
                setSetting("report_source", pick.substring(3));
            }
            showReportPage();
        });
    
    }
    // ---- v22 report helpers (reference-screenshot style) ----
    private LinearLayout reportCard() {
        return section(); // v37 paper section, same as everywhere
    }

    private TextView reportTitle(String s) {
        TextView t = sectionTitle(s);
        t.setGravity(Gravity.START);
        return t;
    }

    /** Small centred capsule segment (月|年 / 支出 收入 全部). */
    private View pillSegment(String[] labels, int selected, int eachWidthDp,
                             java.util.function.IntConsumer cb) {
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.HORIZONTAL);
        wrapper.setGravity(Gravity.CENTER);
        wrapper.setPadding(0, dp(4), 0, dp(4));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(rounded(Color.TRANSPARENT, C_BORDER,
                DesignTokens.RADIUS_CONTROL_DP));
        row.setPadding(dp(3), dp(3), dp(3), dp(3));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Button b = baseButton(labels[i]);
            b.setTextSize(13);
            b.setMinHeight(dp(32)); // 32 visual, wrapper pads touch
            b.setPadding(dp(6), 0, dp(6), 0);
            if (i == selected) {
                b.setTextColor(C_INK);
                b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                b.setBackground(rippleBg(darkMode
                        ? DesignTokens.PILL_SELECTED_DARK : C_PRIMARY_SOFT, 0,
                        DesignTokens.RADIUS_CONTROL_DP));
            } else {
                b.setTextColor(C_MUTED);
                b.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
            }
            b.setLayoutParams(new LinearLayout.LayoutParams(dp(eachWidthDp), dp(36)));
            b.setOnClickListener(v -> cb.accept(idx));
            row.addView(b);
        }
        wrapper.addView(row);
        return wrapper;
    }

    private ScrollView reportScrollBox(LinearLayout box) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(C_BG);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(4), dp(16), dp(DesignTokens.FAB_CLEARANCE_DP));
        sv.addView(box);
        return sv;
    }

    private void showReportChartFullscreen(String[] labels, double[] exp,
                                           double[] inc, String title) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(24));
        box.addView(reportTitle(title));
        int type = "1".equals(setting("report_chart_type", "0"))
                ? ReportLogic.TYPE_LINE : ReportLogic.TYPE_BAR;
        Charts.DailyChartView chart = new Charts.DailyChartView(this);
        chart.setData(labels, exp, inc, reportChartMode, type,
                DesignTokens.CHART_EXPENSE, DesignTokens.CHART_INCOME,
                C_MUTED, C_BORDER);
        box.addView(chart, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(430)));
        box.addView(pillSegment(new String[]{"支出", "收入", "全部"},
                reportChartMode, 64, idx -> {
                    reportChartMode = idx;
                    showReportChartFullscreen(labels, exp, inc, title);
                }));
        box.addView(pillSegment(new String[]{"柱状图", "折线图"}, type, 72,
                idx -> {
                    setSetting("report_chart_type", String.valueOf(idx));
                    showReportChartFullscreen(labels, exp, inc, title);
                }));
        showOverlayInternal(null, null, reportScrollBox(box), 0, null, null,
                this::showReportPage);
    }

    private void showReportPage() {
        LinearLayout box = new LinearLayout(this);
        long start, end, prevStart, prevEnd;
        String label;
        Calendar mc = Calendar.getInstance();
        if (reportYearMode) {
            mc.set(Calendar.MONTH, 0); mc.set(Calendar.DAY_OF_MONTH, 1);
            mc.set(Calendar.HOUR_OF_DAY, 0); mc.set(Calendar.MINUTE, 0);
            mc.set(Calendar.SECOND, 0); mc.set(Calendar.MILLISECOND, 0);
            mc.add(Calendar.YEAR, reportMonthOffset);
            start = mc.getTimeInMillis();
            Calendar e = (Calendar) mc.clone(); e.add(Calendar.YEAR, 1); end = e.getTimeInMillis();
            Calendar p = (Calendar) mc.clone(); p.add(Calendar.YEAR, -1); prevStart = p.getTimeInMillis();
            prevEnd = start;
            label = mc.get(Calendar.YEAR) + "⌄";
        } else {
            start = monthStartOffset(reportMonthOffset);
            end = monthStartOffset(reportMonthOffset + 1);
            prevStart = monthStartOffset(reportMonthOffset - 1);
            prevEnd = start;
            mc.setTimeInMillis(start);
            label = String.format(Locale.CHINA, "%d-%02d⌄",
                    mc.get(Calendar.YEAR), mc.get(Calendar.MONTH) + 1);
        }
        // Month row, centred: ‹ 2026-12⌄ ›
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER);
        Button prev = iconButton("‹", "上一期");
        prev.setTextColor(C_INK);
        prev.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        prev.setOnClickListener(v -> { reportMonthOffset--; showReportPage(); });
        head.addView(prev);
        TextView lt = text(label, 16, C_INK, false);
        lt.setGravity(Gravity.CENTER);
        lt.setClickable(true); lt.setFocusable(true);
        lt.setMinimumHeight(dp(48));
        lt.setMinimumWidth(dp(110));
        lt.setContentDescription("选择年月");
        lt.setOnClickListener(v -> {
            Calendar c = Calendar.getInstance(); c.setTimeInMillis(start);
            new android.app.DatePickerDialog(this, (dpv, y, mo, d) -> {
                Calendar now = Calendar.getInstance();
                if (reportYearMode) reportMonthOffset = y - now.get(Calendar.YEAR);
                else reportMonthOffset = (y - now.get(Calendar.YEAR)) * 12
                        + (mo - now.get(Calendar.MONTH));
                showReportPage();
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), 1).show();
        });
        head.addView(lt);
        Button next = iconButton("›", "下一期");
        next.setTextColor(C_INK);
        next.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        next.setOnClickListener(v -> { reportMonthOffset++; showReportPage(); });
        head.addView(next);
        box.addView(head);

        String srcFilter = setting("report_source", "全部");
        List<DbHelper.Tx> rows = new ArrayList<>();
        for (DbHelper.Tx t : txsBetween(start, end, currentBookId()))
            if ("全部".equals(srcFilter) || srcFilter.equals(t.source)) rows.add(t);
        List<DbHelper.Tx> prevRows = new ArrayList<>();
        for (DbHelper.Tx t : txsBetween(prevStart, prevEnd, currentBookId()))
            if ("全部".equals(srcFilter) || srcFilter.equals(t.source)) prevRows.add(t);
        long[] s = sums(rows);
        long daysCount = Math.max(1, (end - start) / 86400000L);

        // 收支总览: centred 2x2, white amounts, no currency symbol.
        LinearLayout sumCard = reportCard();
        sumCard.addView(reportTitle("收支总览"));
        String[][] sumCells = {{"支出", ReportLogic.plainMoney(s[0])},
                {"收入", ReportLogic.plainMoney(s[1])},
                {"结余", ReportLogic.plainMoney(s[1] - s[0])},
                {"日均支出", ReportLogic.plainMoney(s[0] / daysCount)}};
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int cix = 0; cix < 2; cix++) {
                int i = r * 2 + cix;
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(dp(4), dp(8), dp(4), dp(8));
                TextView lab = text(sumCells[i][0], 13, C_MUTED, false);
                lab.setGravity(Gravity.CENTER);
                cell.addView(lab);
                TextView v = text(sumCells[i][1], 20, C_INK, true);
                v.setGravity(Gravity.CENTER);
                v.setSingleLine(true);
                v.setEllipsize(TextUtils.TruncateAt.END);
                cell.addView(v);
                row.addView(cell, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
            sumCard.addView(row);
        }
        box.addView(sumCard);

        // Bucket data shared by chart + daily table.
        int buckets = reportYearMode ? 12 : (int) daysCount;
        String[] labels = new String[buckets];
        long[] expCents = new long[buckets];
        long[] inCents = new long[buckets];
        for (int i = 0; i < buckets; i++) {
            long b0, b1;
            if (reportYearMode) {
                Calendar c = Calendar.getInstance(); c.setTimeInMillis(start);
                c.add(Calendar.MONTH, i); b0 = c.getTimeInMillis();
                labels[i] = (i + 1) + "月";
                c.add(Calendar.MONTH, 1); b1 = c.getTimeInMillis();
            } else {
                b0 = start + i * 86400000L; b1 = b0 + 86400000L;
                Calendar c = Calendar.getInstance(); c.setTimeInMillis(b0);
                labels[i] = String.format(Locale.CHINA, "%02d-%02d",
                        c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
            }
            for (DbHelper.Tx t : rows) {
                if (t.ts >= b0 && t.ts < b1 && counted(t)) {
                    if (DbHelper.DIR_IN.equals(t.direction)) inCents[i] += t.amountCents;
                    else expCents[i] += t.amountCents;
                }
            }
        }
        double[] exp = new double[buckets];
        double[] inc = new double[buckets];
        for (int i = 0; i < buckets; i++) {
            exp[i] = expCents[i] / 100.0;
            inc[i] = inCents[i] / 100.0;
        }

        // 每日统计 / 每月统计
        LinearLayout chartCard = reportCard();
        FrameLayout chartHead = new FrameLayout(this);
        TextView chartTitle = reportTitle(reportYearMode ? "每月统计" : "每日统计");
        chartTitle.setPadding(0, dp(10), 0, dp(10));
        FrameLayout.LayoutParams ctLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctLp.gravity = Gravity.CENTER;
        chartHead.addView(chartTitle, ctLp);
        int chartType = "1".equals(setting("report_chart_type", "0"))
                ? ReportLogic.TYPE_LINE : ReportLogic.TYPE_BAR;
        LinearLayout chartIcons = new LinearLayout(this);
        chartIcons.setOrientation(LinearLayout.HORIZONTAL);
        View typeBtn = iconTouch(chartType == ReportLogic.TYPE_LINE
                        ? IconView.CHART_LINE : IconView.CHART_BAR, C_MUTED,
                chartType == ReportLogic.TYPE_LINE ? "切换为柱状图" : "切换为折线图");
        typeBtn.setOnClickListener(v -> {
            setSetting("report_chart_type",
                    chartType == ReportLogic.TYPE_LINE ? "0" : "1");
            showReportPage();
        });
        chartIcons.addView(typeBtn, new LinearLayout.LayoutParams(dp(40), dp(48)));
        View expandBtn = iconTouch(IconView.EXPAND, C_MUTED, "全屏查看");
        expandBtn.setOnClickListener(v -> showReportChartFullscreen(labels, exp, inc,
                reportYearMode ? "每月统计" : "每日统计"));
        chartIcons.addView(expandBtn, new LinearLayout.LayoutParams(dp(40), dp(48)));
        FrameLayout.LayoutParams ciLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ciLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        chartHead.addView(chartIcons, ciLp);
        chartCard.addView(chartHead);
        Charts.DailyChartView chart = new Charts.DailyChartView(this);
        chart.setData(labels, exp, inc, reportChartMode, chartType,
                DesignTokens.CHART_EXPENSE, DesignTokens.CHART_INCOME,
                C_MUTED, C_BORDER);
        chartCard.addView(chart, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(230)));
        chartCard.addView(pillSegment(new String[]{"支出", "收入", "全部"},
                reportChartMode, 64, idx -> { reportChartMode = idx; showReportPage(); }));
        box.addView(chartCard);

        // 分类报表: vivid donut + ranking with difference badges.
        LinearLayout catCard = reportCard();
        catCard.addView(reportTitle("分类报表"));
        Map<String,Long> catMap = new LinkedHashMap<>();
        Map<String,Long> prevCatMap = new LinkedHashMap<>();
        String wantDir = reportCatIncome ? DbHelper.DIR_IN : DbHelper.DIR_OUT;
        for (DbHelper.Tx t : rows) {
            if (!counted(t) || !wantDir.equals(t.direction)) continue;
            String top = CategoryLogic.aggregateKey(t.category == null || t.category.isEmpty() ? "其他" : t.category);
            catMap.put(top, (catMap.containsKey(top) ? catMap.get(top) : 0L) + t.amountCents);
        }
        for (DbHelper.Tx t : prevRows) {
            if (!counted(t) || !wantDir.equals(t.direction)) continue;
            String top = CategoryLogic.aggregateKey(t.category == null || t.category.isEmpty() ? "其他" : t.category);
            prevCatMap.put(top, (prevCatMap.containsKey(top) ? prevCatMap.get(top) : 0L) + t.amountCents);
        }
        List<Map.Entry<String,Long>> entries = new ArrayList<>(catMap.entrySet());
        java.util.Collections.sort(entries, (a, b) -> Long.compare(b.getValue(), a.getValue()));
        long catTotal = 0;
        for (Map.Entry<String,Long> e : entries) catTotal += e.getValue();
        if (!reportCatIncome) {
            long food = 0;
            for (Map.Entry<String,Long> e : entries)
                if (UsabilityLogic.isFoodGroup(e.getKey())) food += e.getValue();
            if (food > 0) {
                TextView foodTv = text("吃喝合计 " + money(food)
                        + "（三餐 + 零食饮品，点排行行可看明细）",
                        13, C_MUTED, false);
                foodTv.setGravity(Gravity.CENTER);
                foodTv.setPadding(0, dp(4), 0, dp(4));
                catCard.addView(foodTv);
            }
        }
        if (entries.isEmpty()) {
            catCard.addView(emptyState("没有数据"));
        } else {
            double[] vals = new double[entries.size()];
            int[] cols = new int[entries.size()];
            String[] labs = new String[entries.size()];
            for (int i = 0; i < entries.size(); i++) {
                vals[i] = entries.get(i).getValue() / 100.0;
                cols[i] = ReportLogic.colorForRank(i);
                labs[i] = entries.get(i).getKey();
            }
            Charts.DonutView donut = new Charts.DonutView(this);
            donut.setData(vals, cols, labs, C_INK); // v37 donut labels ink
            donut.setCenterText(null, reportCatIncome ? "收入比例" : "支出比例");
            donut.setRotationEnabled(settingBool("lab_donut_rotate", true));
            catCard.addView(donut, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(270)));
            TextView hint = text("可手指旋转饼图查看，小于2%不会显示", 12, C_MUTED, false);
            hint.setGravity(Gravity.CENTER);
            catCard.addView(hint);
            catCard.addView(pillSegment(new String[]{"支出", "收入"},
                    reportCatIncome ? 1 : 0, 64,
                    idx -> { reportCatIncome = idx == 1; showReportPage(); }));
            for (int rank = 0; rank < entries.size(); rank++) {
                Map.Entry<String,Long> e = entries.get(rank);
                int color = ReportLogic.colorForRank(rank);
                double pct = catTotal > 0 ? e.getValue() * 100.0 / catTotal : 0;
                long prevVal = prevCatMap.containsKey(e.getKey()) ? prevCatMap.get(e.getKey()) : 0;
                long diff = ReportLogic.momDiffCents(e.getValue(), prevVal);
                LinearLayout line = new LinearLayout(this);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(0, dp(6), 0, 0);
                line.setMinimumHeight(dp(48));
                line.setClickable(true); line.setFocusable(true);
                line.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
                final String rankKey = e.getKey();
                line.setContentDescription(rankKey + "，点此看明细");
                line.setOnClickListener(v -> {
                    searchPreset = rankKey; showSearchPage();
                });
                TextView disc = text(CategoryLogic.iconChar(e.getKey()), 15,
                        Color.WHITE, true);
                disc.setGravity(Gravity.CENTER);
                disc.setBackground(oval(color));
                disc.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
                disc.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                line.addView(disc);
                LinearLayout nameBox = new LinearLayout(this);
                nameBox.setOrientation(LinearLayout.HORIZONTAL);
                nameBox.setGravity(Gravity.CENTER_VERTICAL);
                nameBox.setPadding(dp(10), 0, dp(6), 0);
                TextView name = text(e.getKey(), 15, C_INK, false);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                nameBox.addView(name);
                TextView pctTv = text("  " + (pct < 2
                        ? "<2.00%" : String.format(Locale.CHINA, "%.2f%%", pct)),
                        12, C_MUTED, false);
                pctTv.setSingleLine(true);
                nameBox.addView(pctTv);
                line.addView(nameBox, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                if (settingBool("stat_mom", true)) {
                    boolean up = ReportLogic.momUp(diff);
                    TextView badge = text(ReportLogic.momBadge(diff), 11,
                            up ? C_EXPENSE
                                    : DesignTokens.CHART_INCOME, false);
                    badge.setSingleLine(true);
                    badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                    int badgeColor = up ? C_EXPENSE : C_INCOME;
                    badge.setBackground(rounded(Color.argb(46,
                            Color.red(badgeColor), Color.green(badgeColor),
                            Color.blue(badgeColor)), 0, DesignTokens.BADGE_RADIUS_DP));
                    LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    badgeLp.rightMargin = dp(8);
                    line.addView(badge, badgeLp);
                }
                TextView amt = text(ReportLogic.plainMoney(e.getValue()), 15, C_INK, true);
                amt.setSingleLine(true);
                line.addView(amt);
                catCard.addView(line);
                // Progress bar occupies the left half, as in the reference.
                LinearLayout barRow = new LinearLayout(this);
                barRow.setOrientation(LinearLayout.HORIZONTAL);
                barRow.setPadding(dp(46), 0, 0, dp(2));
                View progress = bar(catTotal > 0 ? (double) e.getValue() / catTotal : 0,
                        color);
                barRow.addView(progress, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                barRow.addView(new View(this), new LinearLayout.LayoutParams(
                        0, 1, 1));
                catCard.addView(barRow);
            }
        }
        box.addView(catCard);
        box.addView(buildInsightsCard(rows, prevRows, start, end));

        // 日报表 / 月报表: newest first, only buckets with data.
        LinearLayout tableCard = reportCard();
        tableCard.addView(reportTitle(reportYearMode ? "月报表" : "日报表"));
        TextView sub = text("日均支出:" + ReportLogic.plainMoney(s[0] / daysCount)
                + " 收入:" + ReportLogic.plainMoney(s[1] / daysCount),
                12, C_MUTED, false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, 0, 0, dp(10));
        tableCard.addView(sub);
        LinearLayout thead = new LinearLayout(this);
        thead.setOrientation(LinearLayout.HORIZONTAL);
        String[] cols = {"日期", "收入", "支出", "结余"};
        for (int j = 0; j < cols.length; j++) {
            TextView tv = text(cols[j], 13, C_MUTED, true);
            tv.setGravity(j == 0 ? Gravity.START : Gravity.END);
            if (j == 0) tv.setPadding(dp(8), 0, 0, 0);
            thead.addView(tv, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        tableCard.addView(thead);
        int[] order = ReportLogic.dailyTableOrder(expCents, inCents);
        if (order.length == 0) {
            tableCard.addView(emptyState("没有数据"));
        }
        for (int i : order) {
            long out = expCents[i], in = inCents[i];
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setPadding(0, dp(7), 0, dp(7));
            String[] cells = {labels[i], ReportLogic.plainMoney(in),
                    ReportLogic.plainMoney(out), ReportLogic.plainMoney(in - out)};
            int[] cellColors = {C_INK, C_INK, C_INK,
                    in - out < 0 ? DesignTokens.CHART_EXPENSE
                            : in - out > 0 ? DesignTokens.CHART_INCOME : C_INK};
            for (int j = 0; j < 4; j++) {
                TextView tv = text(cells[j], 14, cellColors[j], false);
                tv.setGravity(j == 0 ? Gravity.START : Gravity.END);
                if (j == 0) tv.setPadding(dp(8), 0, 0, 0);
                tv.setSingleLine(true);
                line.addView(tv, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
            tableCard.addView(line);
            tableCard.addView(divider());
        }
        if (order.length > 0) {
            TextView endTv = text("到底了", 12, C_MUTED, false);
            endTv.setGravity(Gravity.CENTER);
            endTv.setPadding(0, dp(12), 0, dp(2));
            tableCard.addView(endTv);
        }
        box.addView(tableCard);

        View centerSeg = pillSegment(new String[]{"月", "年"},
                reportYearMode ? 1 : 0, 56,
                idx -> { reportYearMode = idx == 1; showReportPage(); });
        showOverlayInternal(null, centerSeg, reportScrollBox(box),
                IconView.FILTER, "筛选", this::showReportFilter, null);
    }


    // ---- E 账本 ----
    private void showBooksPage() {
        LinearLayout box = new LinearLayout(this);
        box.addView(sectionTitle("我的账本"));
        long cur = currentBookId();
        // all books card
        box.addView(bookCard(0, "全部账本", cur == 0, 0));
        for (Map<String,String> b : db.queryRows("books", null, null, "id ASC")) {
            long id = 0; try { id = Long.parseLong(b.get("id")); } catch (Exception ignored) { }
            int seed = 0; try { seed = Integer.parseInt(b.get("cover_seed")); } catch (Exception ignored) { }
            box.addView(bookCard(id, b.get("name"), cur == id, seed));
        }
        Button add = baseButton("+  新增账本");
        add.setTextSize(15);
        add.setTextColor(C_MUTED);
        GradientDrawable dash = new GradientDrawable();
        dash.setColor(Color.TRANSPARENT);
        dash.setCornerRadius(dp(DesignTokens.RADIUS_CONTROL_DP));
        dash.setStroke(dp(1), C_MUTED, dp(6), dp(4));
        add.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), dash, null));
        add.setMinHeight(dp(64));
        add.setOnClickListener(v -> promptText("新增账本", "账本名称，如 旅行账本", "", false, name -> {
            if (name.isEmpty()) { toast("请填名称"); return; }
            android.content.ContentValues vals = new android.content.ContentValues();
            vals.put("name", name);
            vals.put("cover_seed", (int) (System.currentTimeMillis() % 97));
            vals.put("created_ts", System.currentTimeMillis());
            long id = db.insertRow("books", vals);
            setSetting("current_book", String.valueOf(id));
            toast("已创建并切换到「" + name + "」");
            showBooksPage();
        }));
        box.addView(add);
        Button sample = secondaryButton("建一个示例账本");
        sample.setOnClickListener(v -> {
            android.content.ContentValues vals = new android.content.ContentValues();
            vals.put("name", "示例账本");
            vals.put("cover_seed", 7);
            vals.put("created_ts", System.currentTimeMillis());
            db.insertRow("books", vals);
            toast("示例账本已建（免费，不锁功能）");
            showBooksPage();
        });
        box.addView(sample);
        showOverlay("我的账本", scrollBox(box));
    }
    private View bookCard(long id, String name, boolean selected, int seed) {
        LinearLayout c = card();
        FrameLayout cover = new FrameLayout(this);
        CoverView cv = new CoverView(this);
        cv.setSeed(seed + (int) id);
        cv.setDarkMode(false);
        cover.addView(cv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(96)));
        TextView nameTv = text(name, 17, Color.WHITE, true);
        nameTv.setShadowLayer(5, 0, 1, Color.argb(170, 0, 0, 0));
        nameTv.setPadding(dp(14), dp(12), dp(14), dp(12));
        FrameLayout.LayoutParams nameLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.gravity = Gravity.START | Gravity.BOTTOM;
        cover.addView(nameTv, nameLp);
        if (selected) {
            FrameLayout check = new FrameLayout(this);
            check.setBackground(oval(C_PRIMARY_TEXT));
            IconView iv = new IconView(this, IconView.CHECK, Color.WHITE);
            FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(16), dp(16));
            ivLp.gravity = Gravity.CENTER;
            check.addView(iv, ivLp);
            FrameLayout.LayoutParams checkLp = new FrameLayout.LayoutParams(dp(26), dp(26));
            checkLp.gravity = Gravity.END | Gravity.TOP;
            checkLp.setMargins(0, dp(10), dp(10), 0);
            check.setContentDescription("当前账本");
            cover.addView(check, checkLp);
        }
        c.addView(cover);
        long[] s = sums(txsBetween(0, Long.MAX_VALUE / 2, id));
        c.addView(text("累计支出 " + money(s[0]) + " · 收入 " + money(s[1]), 13, C_MUTED, false));
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, dp(8), 0, 0);
        Button use = selected ? secondaryButton("使用中") : primaryButton("切换到此账本");
        use.setEnabled(!selected);
        use.setOnClickListener(v -> {
            setSetting("current_book", String.valueOf(id));
            toast("已切换到「" + name + "」");
            showBooksPage();
        });
        btns.addView(use, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (id > 0) {
            Button rename = secondaryButton("改名");
            rename.setOnClickListener(v -> promptText("账本改名", "新名称", name, false, val -> {
                if (val.isEmpty()) return;
                android.content.ContentValues vals = new android.content.ContentValues();
                vals.put("name", val);
                db.updateRow("books", vals, id);
                showBooksPage();
            }));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = dp(8);
            btns.addView(rename, rlp);
            Button del = dangerButton("删除");
            del.setOnClickListener(v -> confirm("删除账本",
                    "账本「" + name + "」里的账单会移回日常账本，不会删账。确定？", () -> {
                        android.content.ContentValues move = new android.content.ContentValues();
                        move.put("book_id", 1);
                        db.rawDb().update("txs", move, "book_id=?", new String[]{String.valueOf(id)});
                        db.deleteRow("books", id);
                        if (currentBookId() == id) setSetting("current_book", "1");
                        showBooksPage();
                    }));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.leftMargin = dp(8);
            btns.addView(del, dlp);
        }
        c.addView(btns);
        return c;
    }

    // ---- K 资产/账户 ----
    private void showAccountsPage() {
        LinearLayout box = new LinearLayout(this);
        box.addView(buildNetWorthCard());
        box.addView(buildForecastCard());
        List<DbHelper.Tx> all = db.list(null, 10000);
        long totalBalance = 0;
        for (Map<String,String> a : db.queryRows("accounts", null, null, "id ASC")) {
            long id = 0, initial = 0;
            try { id = Long.parseLong(a.get("id")); initial = Long.parseLong(a.get("initial_cents")); }
            catch (Exception ignored) { }
            long in = 0, out = 0;
            for (DbHelper.Tx t : all) {
                if (t.accountId != id || !counted(t)) continue;
                if (DbHelper.DIR_IN.equals(t.direction)) in += t.amountCents; else out += t.amountCents;
            }
            long balance = Math.round(ReplicaLogic.assetBalance(initial / 100.0, in / 100.0, out / 100.0) * 100);
            totalBalance += balance;
            LinearLayout c = card();
            LinearLayout row = listRow(IconView.WALLET, menuColorFor("资产"),
                    a.get("name"),
                    (a.get("kind") == null ? "" : a.get("kind"))
                            + " · 初始 " + money(initial),
                    money(balance), balance < 0 ? C_EXPENSE : C_INK, false, null);
            c.addView(row);
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setPadding(0, dp(8), 0, 0);
            final long fid = id;
            final String fname = a.get("name");
            Button editInit = secondaryButton("改初始余额");
            editInit.setOnClickListener(v -> promptText("初始余额（元）", "如 500", "", true, val -> {
                long cents = parseCents(val);
                if (cents < 0) { toast("金额不对"); return; }
                android.content.ContentValues vals = new android.content.ContentValues();
                vals.put("initial_cents", cents);
                db.updateRow("accounts", vals, fid);
                showAccountsPage();
            }));
            btns.addView(editInit, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Button rename = secondaryButton("改名");
            rename.setOnClickListener(v -> promptText("账户改名", "新名称", fname, false, val -> {
                if (val.isEmpty()) return;
                android.content.ContentValues vals = new android.content.ContentValues();
                vals.put("name", val);
                db.updateRow("accounts", vals, fid);
                showAccountsPage();
            }));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = dp(8);
            btns.addView(rename, rlp);
            Button del = dangerButton("删除");
            del.setOnClickListener(v -> confirm("删除账户",
                    "账单保留，只是不再归属「" + fname + "」。确定？", () -> {
                        android.content.ContentValues move = new android.content.ContentValues();
                        move.put("account_id", 0);
                        db.rawDb().update("txs", move, "account_id=?", new String[]{String.valueOf(fid)});
                        db.deleteRow("accounts", fid);
                        showAccountsPage();
                    }));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.leftMargin = dp(8);
            btns.addView(del, dlp);
            c.addView(btns);
            box.addView(c);
        }
        LinearLayout total = card();
        total.addView(text("总资产 " + money(totalBalance), 18, C_INK, true));
        box.addView(total);
        Button add = primaryButton("+ 新增账户");
        add.setOnClickListener(v -> {
            List<String> kinds = new ArrayList<>();
            for (String k : new String[]{"现金","微信","支付宝","饭卡","银行卡","信用卡","其他"}) kinds.add(k);
            pickFromList("账户类型", kinds, kind ->
                    promptText("新增账户", "账户名称", kind, false, name -> {
                        if (name.isEmpty()) return;
                        promptText("初始余额（元）", "可填 0", "0", true, val -> {
                            android.content.ContentValues vals = new android.content.ContentValues();
                            vals.put("name", name);
                            vals.put("kind", kind);
                            vals.put("initial_cents", Math.max(0, parseCents(val)));
                            vals.put("created_ts", System.currentTimeMillis());
                            db.insertRow("accounts", vals);
                            showAccountsPage();
                        });
                    }));
        });
        box.addView(add);
        showOverlay("资产", scrollBox(box));
    }

    // ---- F 搜索 ----
    private void showSearchPage() {
        LinearLayout box = new LinearLayout(this);
        final String[] scope = {setting("search_scope", "全部")};
        // v18 video layout: search field + filter button on one row.
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText et = input("搜索分类、备注、标签、金额", searchPreset);
        searchPreset = "";
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        et.setCompoundDrawablesWithIntrinsicBounds(
                null, null, null, null);
        topRow.addView(et, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final Button scopeBtn = secondaryButton("筛选");
        LinearLayout.LayoutParams scopeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
        scopeLp.leftMargin = dp(8);
        scopeBtn.setLayoutParams(scopeLp);
        scopeBtn.setContentDescription("筛选搜索范围，当前" + scope[0]);
        topRow.addView(scopeBtn);
        box.addView(topRow);
        box.addView(text("范围：" + scope[0], 12, C_MUTED, false));
        LinearLayout resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(resultBox);
        final Runnable runSearch = () -> {
            resultBox.removeAllViews();
            String kw = et.getText().toString().trim().toLowerCase(Locale.CHINA);
            List<DbHelper.Tx> hits = new ArrayList<>();
            for (DbHelper.Tx t : db.list(null, 10000)) {
                if ("当前账本".equals(scope[0]) && t.bookId != currentBookId()) continue;
                if (kw.isEmpty()) { hits.add(t); continue; }
                String hay = ((t.title == null ? "" : t.title) + " " + (t.category == null ? "" : t.category)
                        + " " + EntryPageLogic.displayCategory(DbHelper.DIR_IN.equals(t.direction),
                                t.category, customCatsText(DbHelper.DIR_IN.equals(t.direction)),
                                catOrderText(DbHelper.DIR_IN.equals(t.direction)))
                        + " " + (t.note == null ? "" : t.note) + " " + (t.tags == null ? "" : t.tags)
                        + " " + t.source + " " + String.format(Locale.CHINA, "%.2f", t.amountCents / 100.0)
                        + " " + bookName(t.bookId)).toLowerCase(Locale.CHINA);
                if (hay.contains(kw)) hits.add(t);
            }
            long[] sm = sums(hits);
            LinearLayout sum = card();
            LinearLayout sumRow = new LinearLayout(this);
            sumRow.setOrientation(LinearLayout.HORIZONTAL);
            String[][] cells = {
                    {"笔数", String.valueOf(hits.size()), null},
                    {"总支出", money(sm[0]), "out"},
                    {"总收入", money(sm[1]), "in"},
                    {"结余", money(sm[1] - sm[0]), null}};
            for (String[] cell : cells) {
                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setGravity(Gravity.CENTER);
                TextView lab = text(cell[0], 12, C_MUTED, false);
                lab.setGravity(Gravity.CENTER);
                col.addView(lab);
                int colr = "out".equals(cell[2]) ? C_EXPENSE
                        : "in".equals(cell[2]) ? C_INCOME : C_INK;
                TextView val = text(cell[1], 15, colr, true);
                val.setGravity(Gravity.CENTER);
                val.setSingleLine(true);
                val.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(val);
                sumRow.addView(col, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
            sum.addView(sumRow);
            resultBox.addView(sum);
            if (hits.isEmpty()) {
                LinearLayout c = card();
                TextView art = text("⌕", 44, C_MUTED, false);
                art.setGravity(Gravity.CENTER);
                c.addView(art);
                c.addView(emptyState(kw.isEmpty()
                        ? "还没有账单可搜。\n记一笔或等自动记账后，这里就能按分类、备注、标签、金额找。"
                        : "没有找到「" + et.getText().toString().trim() + "」相关的账单。\n换个关键词，或点右上筛选改成全部范围。"));
                resultBox.addView(c);
            } else {
                resultBox.addView(groupedTxCards(hits, true));
            }
        };
        scopeBtn.setOnClickListener(v -> {
            List<String> items = new ArrayList<>();
            items.add("全部"); items.add("当前账本");
            pickFromList("搜索范围", items, pick -> {
                scope[0] = pick;
                setSetting("search_scope", pick);
                scopeBtn.setContentDescription("筛选搜索范围，当前" + scope[0]);
                runSearch.run();
                showSearchPageRefreshNote(box, scope[0]);
            });
        });
        et.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { runSearch.run(); }
            public void afterTextChanged(Editable s) { }
        });
        runSearch.run();
        showOverlay("搜索账单", scrollBox(box));
    }
    private void showSearchPageRefreshNote(LinearLayout box, String scope) {
        if (box.getChildCount() > 1 && box.getChildAt(1) instanceof TextView)
            ((TextView) box.getChildAt(1)).setText("范围：" + scope);
    }

    // ---- J 报销管理 ----
    private void showReimbursePage() {
        LinearLayout box = new LinearLayout(this);
        List<DbHelper.Tx> rows = new ArrayList<>();
        for (DbHelper.Tx t : db.list(null, 10000)) {
            if ("报销".equals(t.txType) || t.reimburseStatus > 0) rows.add(t);
        }
        long pendingAmt = 0, doneAmt = 0;
        int pendingN = 0, doneN = 0;
        for (DbHelper.Tx t : rows) {
            if (t.reimburseStatus == 2) { doneAmt += t.amountCents; doneN++; }
            else { pendingAmt += t.amountCents; pendingN++; }
        }
        LinearLayout sum = card();
        sum.addView(sectionTitle("报销汇总"));
        sum.addView(text("待报销 " + pendingN + " 笔 " + money(pendingAmt)
                + "\n已报销 " + doneN + " 笔 " + money(doneAmt), 15, C_INK, false));
        box.addView(sum);
        if (rows.isEmpty()) {
            LinearLayout c = card();
            c.addView(emptyState("还没有报销账单。\n记一笔时把类型选为「报销」，就会出现在这里。"));
            box.addView(c);
        }
        for (DbHelper.Tx t : rows) {
            LinearLayout c = card();
            LinearLayout row = buildTxRow(t, true);
            final DbHelper.Tx ft = t;
            row.setOnClickListener(v -> showTxDetailCard(ft));
            c.addView(row);
            Button toggle = t.reimburseStatus == 2
                    ? secondaryButton("已报销 ✓（点此改回待报销）")
                    : primaryButton("待报销（点此标记已报销）");
            toggle.setOnClickListener(v -> {
                DbHelper.Tx cur = db.getById(ft.id);
                if (cur == null) return;
                cur.reimburseStatus = cur.reimburseStatus == 2 ? 1 : 2;
                if (cur.txType == null || cur.txType.isEmpty()) cur.txType = "报销";
                db.update(cur);
                showReimbursePage();
            });
            c.addView(toggle);
            box.addView(c);
        }
        showOverlay("报销管理", scrollBox(box));
    }


    // ---- G/H 分期 · 周期 ----
    private void showInstallRecurringPage() {
        LinearLayout box = new LinearLayout(this);
        box.addView(sectionTitle("分期"));
        List<Map<String,String>> insts = db.queryRows("installments", null, null, "id DESC");
        if (insts.isEmpty()) box.addView(text("还没有分期任务。", 14, C_MUTED, false));
        for (Map<String,String> m : insts) {
            LinearLayout c = card();
            long id = 0; try { id = Long.parseLong(m.get("id")); } catch (Exception ignored) { }
            long total = 0, per = 0; int periods = 0;
            try { total = Long.parseLong(m.get("total_cents")); per = Long.parseLong(m.get("per_cents"));
                  periods = Integer.parseInt(m.get("periods")); } catch (Exception ignored) { }
            long firstTs = parseLongSafe(m.get("first_ts"));
            int elapsed = 0;
            Calendar fc = Calendar.getInstance(); fc.setTimeInMillis(firstTs);
            Calendar nc = Calendar.getInstance();
            elapsed = (nc.get(Calendar.YEAR) - fc.get(Calendar.YEAR)) * 12
                    + nc.get(Calendar.MONTH) - fc.get(Calendar.MONTH)
                    + (nc.get(Calendar.DAY_OF_MONTH) >= fc.get(Calendar.DAY_OF_MONTH) ? 1 : 0);
            int paid = Math.max(0, Math.min(periods, elapsed));
            int remainPeriods = Math.max(0, periods - paid);
            LinearLayout iHead = new LinearLayout(this);
            iHead.setOrientation(LinearLayout.HORIZONTAL);
            iHead.setGravity(Gravity.CENTER_VERTICAL);
            iHead.addView(text(m.get("name"), 16, C_INK, true),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            iHead.addView(text(money(per) + "/期", 15, C_EXPENSE, true));
            c.addView(iHead);
            c.addView(text("账户 " + accountName(parseLongSafe(m.get("account_id")))
                    + " · " + m.get("tx_type") + " · 剩余 " + remainPeriods + "/" + periods + " 期"
                    + "\n总额 " + money(total) + " · 首期 "
                    + new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(firstTs)),
                    13, C_MUTED, false));
            c.addView(bar(periods > 0 ? (double) paid / periods : 0,
                    C_PRIMARY_TEXT));
            final Map<String,String> fm = m;
            c.setClickable(true); c.setFocusable(true);
            c.setContentDescription(m.get("name") + "分期详情");
            c.setOnClickListener(v -> showInstallmentDetail(fm));
            final long fid = id;
            Button del = dangerButton("删除分期任务（已生成账单保留）");
            del.setOnClickListener(v -> confirm("删除分期任务", "已生成的账单保留。确定？", () -> {
                db.deleteRow("installments", fid);
                showInstallRecurringPage();
            }));
            c.addView(del);
            box.addView(c);
        }
        Button addInst = primaryButton("+ 新建分期");
        addInst.setOnClickListener(v -> showInstallmentWizard());
        box.addView(addInst);
        box.addView(sectionTitle("周期记账"));
        List<Map<String,String>> recs = db.queryRows("recurring", null, null, "id DESC");
        if (recs.isEmpty()) box.addView(text("还没有周期任务。", 14, C_MUTED, false));
        for (Map<String,String> m : recs) {
            LinearLayout c = card();
            long id = 0; try { id = Long.parseLong(m.get("id")); } catch (Exception ignored) { }
            c.addView(text(m.get("name") + "  " + money(parseLongSafe(m.get("amount_cents"))), 16, C_INK, true));
            long nextTs = ReplicaLogic.nextRecurringAfter(
                    parseLongSafe(m.get("start_ts")), m.get("cycle"),
                    (int) Math.max(1, parseLongSafe(m.get("interval_n"))),
                    m.get("end_type"), parseLongSafe(m.get("end_ts")),
                    (int) parseLongSafe(m.get("max_count")), 0L,
                    System.currentTimeMillis());
            c.addView(text(cycleName(m.get("cycle")) + " · " + m.get("tx_type") + " · " + m.get("category")
                    + "\n下次 " + (nextTs > 0 ? DF_FULL.format(new Date(nextTs)) : "已结束")
                    + " · 已生成 " + m.get("generated_count") + " 笔", 13, C_MUTED, false));
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            final long fid = id;
            Button preview = secondaryButton("预览下次");
            preview.setOnClickListener(v -> {
                List<Long> dates = ReplicaLogic.recurringDates(
                        parseLongSafe(m.get("start_ts")), m.get("cycle"),
                        (int) Math.max(1, parseLongSafe(m.get("interval_n"))),
                        m.get("end_type"), parseLongSafe(m.get("end_ts")),
                        (int) parseLongSafe(m.get("max_count")),
                        System.currentTimeMillis() + 400L * 86400000L);
                StringBuilder sb = new StringBuilder();
                int shown = 0;
                for (Long d : dates) {
                    if (d > System.currentTimeMillis() && shown < 5) {
                        sb.append(DF_FULL.format(new Date(d))).append("\n");
                        shown++;
                    }
                }
                new AlertDialog.Builder(this).setTitle("接下来生成")
                        .setMessage(shown == 0 ? "没有后续生成" : sb.toString())
                        .setPositiveButton("知道了", null).show();
            });
            btns.addView(preview, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Button edit = secondaryButton("修改（只影响后续）");
            edit.setOnClickListener(v -> showRecurringEditor(m));
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.leftMargin = dp(8);
            btns.addView(edit, elp);
            Button del = dangerButton("删除");
            del.setOnClickListener(v -> confirm("删除周期任务", "已生成的账单保留。确定？", () -> {
                db.deleteRow("recurring", fid);
                showInstallRecurringPage();
            }));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.leftMargin = dp(8);
            btns.addView(del, dlp);
            c.addView(btns);
            box.addView(c);
        }
        Button addRec = primaryButton("+ 新建周期记账");
        addRec.setOnClickListener(v -> showRecurringEditor(null));
        box.addView(addRec);
        showOverlay("分期 · 周期", scrollBox(box));
    }
    private long parseLongSafe(String s) {
        try { return Long.parseLong(s); } catch (Exception e) { return 0; }
    }
    private String cycleName(String cycle) {
        if (cycle == null) return "每月";
        switch (cycle) {
            case "daily": return "每天";
            case "weekly": return "每周";
            case "yearly": return "每年";
            case "ndays": return "每N天";
            case "workday": return "法定工作日";
            default: return "每月";
        }
    }
    private void pickAccount(StrCallback cb) {
        List<String> items = new ArrayList<>();
        items.add("不选择账户");
        for (Map<String,String> a : db.queryRows("accounts", null, null, "id ASC"))
            items.add(a.get("name"));
        pickFromList("扣款账户", items, cb);
    }
    private long accountIdByName(String name) {
        for (Map<String,String> a : db.queryRows("accounts", null, null, "id ASC"))
            if (name.equals(a.get("name"))) return parseLongSafe(a.get("id"));
        return 0;
    }
    private void showInstallmentDetail(Map<String,String> m) {
        LinearLayout box = new LinearLayout(this);
        long total = parseLongSafe(m.get("total_cents"));
        int periods = (int) parseLongSafe(m.get("periods"));
        double rate = 0;
        try { rate = Double.parseDouble(m.get("rate")); } catch (Exception ignored) { }
        long per = parseLongSafe(m.get("per_cents"));
        double[] sched = rate > 0
                ? ReplicaLogic.scheduleAmounts(total / 100.0, periods, rate)
                : ReplicaLogic.scheduleAmountsByMonthly(total / 100.0, periods, per / 100.0);
        long interest = 0;
        for (double v : sched) interest += Math.round(v * 100);
        interest = Math.max(0, interest - total);
        LinearLayout head = card();
        head.addView(text(m.get("name"), 18, C_INK, true));
        head.addView(text("总额 " + money(total) + " · 利息 " + money(interest)
                + " · " + periods + " 期\n每期 " + money(per) + " · 账户 "
                + accountName(parseLongSafe(m.get("account_id")))
                + " · 类型 " + m.get("tx_type")
                + "\n首期日 " + new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                        .format(new Date(parseLongSafe(m.get("first_ts"))))
                + "\n分期任务不可修改，生成的账单可改可删。", 14, C_MUTED, false));
        box.addView(head);
        box.addView(sectionTitle("每期明细"));
        LinearLayout table = card();
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(parseLongSafe(m.get("first_ts")));
        for (int i = 0; i < sched.length; i++) {
            Calendar cc = (Calendar) c.clone();
            cc.add(Calendar.MONTH, i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(48));
            row.addView(text("第" + (i + 1) + "期 · "
                    + new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(cc.getTime()),
                    14, C_INK, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(text(money(Math.round(sched[i] * 100)), 15, C_EXPENSE, false));
            table.addView(row);
            if (i < sched.length - 1) table.addView(divider());
        }
        box.addView(table);
        showOverlay("分期详情", scrollBox(box));
    }
    private void showInstallmentWizard() {
        // Step 1: name + account; Step 2: type; Step 3: amount & interest
        promptText("分期 1/3：名称", "如 手机分期", "", false, name -> {
            if (name.isEmpty()) { toast("请填名称"); return; }
            pickAccount(account -> {
                List<String> types = new ArrayList<>();
                types.add("支出"); types.add("信用卡还款");
                pickFromList("分期 2/3：账单类型", types, type ->
                        promptText("分期 3/3：总额（元）", "如 3600", "", true, totalStr -> {
                            long total = parseCents(totalStr);
                            if (total <= 0) { toast("总额不对"); return; }
                            promptText("期数", "如 12", "12", true, periodsStr -> {
                                int periods = (int) parseLongSafe(periodsStr);
                                if (periods <= 0) { toast("期数不对"); return; }
                                List<String> modes = new ArrayList<>();
                                modes.add("按年利率计算"); modes.add("按每期金额");
                                pickFromList("金额 & 利息", modes, mode -> {
                                    if (mode.contains("利率")) {
                                        promptText("年利率（%）", "如 7.2，免息填 0", "0", true, rateStr -> {
                                            double rate = 0;
                                            try { rate = Double.parseDouble(rateStr); } catch (Exception ignored) { }
                                            double[] sched = ReplicaLogic.scheduleAmounts(
                                                    total / 100.0, periods, rate);
                                            createInstallment(name, account, type, total, periods, rate, sched);
                                        });
                                    } else {
                                        promptText("每期金额（元）", "如 320", "", true, perStr -> {
                                            long per = parseCents(perStr);
                                            if (per <= 0) { toast("每期金额不对"); return; }
                                            double[] sched = ReplicaLogic.scheduleAmountsByMonthly(
                                                    total / 100.0, periods, per / 100.0);
                                            createInstallment(name, account, type, total, periods, 0, sched);
                                        });
                                    }
                                });
                            });
                        }));
            });
        });
    }
    private void createInstallment(String name, String account, String type,
                                   long total, int periods, double rate, double[] sched) {
        long firstTs = System.currentTimeMillis();
        android.content.ContentValues v = new android.content.ContentValues();
        v.put("name", name);
        v.put("account_id", accountIdByName(account));
        v.put("book_id", currentBookId() == 0 ? 1 : currentBookId());
        v.put("tx_type", type);
        v.put("category", "信用卡还款".equals(type) ? "内部转账" : "购物-数码电器");
        v.put("total_cents", total);
        v.put("periods", periods);
        v.put("rate", rate);
        v.put("per_cents", sched.length > 0 ? Math.round(sched[0] * 100) : 0);
        v.put("first_ts", firstTs);
        v.put("created_ts", System.currentTimeMillis());
        db.insertRow("installments", v);
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(firstTs);
        for (int i = 0; i < sched.length; i++) {
            Calendar cc = (Calendar) c.clone();
            cc.add(Calendar.MONTH, i);
            DbHelper.Tx t = new DbHelper.Tx();
            t.source = DbHelper.SRC_MANUAL;
            t.amountCents = Math.round(sched[i] * 100);
            t.direction = DbHelper.DIR_OUT;
            t.title = name + " 第" + (i + 1) + "/" + periods + "期";
            t.ts = cc.getTimeInMillis();
            t.category = "信用卡还款".equals(type) ? "内部转账" : "购物-数码电器";
            t.note = "分期生成";
            t.bookId = currentBookId() == 0 ? 1 : currentBookId();
            t.accountId = accountIdByName(account);
            t.txType = type;
            insertTxFull(t);
        }
        toast("分期已创建，生成 " + sched.length + " 笔");
        showInstallRecurringPage();
    }
    private boolean insertTxFull(DbHelper.Tx t) {
        android.content.ContentValues v = new android.content.ContentValues();
        v.put("source", t.source);
        v.put("amount_cents", t.amountCents);
        v.put("direction", t.direction);
        v.put("title", t.title == null ? "" : t.title);
        v.put("ts", t.ts);
        v.put("category", t.category == null ? "" : t.category);
        v.put("note", t.note == null ? "" : t.note);
        v.put("book_id", t.bookId <= 0 ? 1 : t.bookId);
        v.put("account_id", t.accountId);
        v.put("tags", t.tags == null ? "" : t.tags);
        v.put("flags", t.flags);
        v.put("reimburse_status", t.reimburseStatus);
        v.put("image_path", t.imagePath == null ? "" : t.imagePath);
        v.put("tx_type", t.txType == null || t.txType.isEmpty() ? t.direction : t.txType);
        v.put("dedup", DbHelper.dedupKey(t.source, t.ts, t.amountCents, t.title)
                + "#" + System.nanoTime());
        return db.rawDb().insert("txs", null, v) != -1;
    }
    private void showRecurringEditor(Map<String,String> existing) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(6), dp(20), dp(4));
        EditText etName = input("名称，如 房租", existing == null ? "" : existing.get("name"));
        form.addView(fieldLabel("名称")); form.addView(etName);
        EditText etAmount = input("金额（元）", existing == null ? ""
                : String.format(Locale.CHINA, "%.2f", parseLongSafe(existing.get("amount_cents")) / 100.0));
        etAmount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        form.addView(fieldLabel("金额")); form.addView(etAmount);
        final String[] cycle = {existing == null ? "monthly" : existing.get("cycle")};
        final Button cycleBtn = secondaryButton("重复周期：" + cycleName(cycle[0]) + " ›");
        cycleBtn.setOnClickListener(v -> {
            List<String> items = new ArrayList<>();
            for (String s : new String[]{"每天","每周","每月","每年","每N天","法定工作日"}) items.add(s);
            pickFromList("重复周期", items, pick -> {
                cycle[0] = pick.equals("每天") ? "daily" : pick.equals("每周") ? "weekly"
                        : pick.equals("每年") ? "yearly" : pick.equals("每N天") ? "ndays"
                        : pick.equals("法定工作日") ? "workday" : "monthly";
                cycleBtn.setText("重复周期：" + pick + " ›");
            });
        });
        form.addView(fieldLabel("周期")); form.addView(cycleBtn);
        EditText etInterval = input("间隔（每N天/每N周等，默认1）",
                existing == null ? "1" : existing.get("interval_n"));
        etInterval.setInputType(InputType.TYPE_CLASS_NUMBER);
        form.addView(fieldLabel("间隔")); form.addView(etInterval);
        final long[] startTs = {existing == null ? System.currentTimeMillis()
                : parseLongSafe(existing.get("start_ts"))};
        final Button startBtn = secondaryButton("开始日期："
                + DF_FULL.format(new Date(startTs[0])) + " ›");
        startBtn.setContentDescription("选择开始日期");
        startBtn.setOnClickListener(v -> showDatePickDialog("开始日期", startTs[0], ts -> {
            startTs[0] = ts;
            startBtn.setText("开始日期：" + DF_FULL.format(new Date(ts)) + " ›");
        }));
        form.addView(fieldLabel("开始日期")); form.addView(startBtn);
        final String[] endType = {existing == null ? "never" : existing.get("end_type")};
        final Button endBtn = secondaryButton("结束方式："
                + ("date".equals(endType[0]) ? "按日期" : "count".equals(endType[0]) ? "按次数" : "永不结束") + " ›");
        endBtn.setOnClickListener(v -> {
            List<String> items = new ArrayList<>();
            items.add("永不结束"); items.add("按日期结束"); items.add("按次数结束");
            pickFromList("结束方式", items, pick -> {
                endType[0] = pick.contains("日期") ? "date" : pick.contains("次数") ? "count" : "never";
                endBtn.setText("结束方式：" + pick + " ›");
            });
        });
        form.addView(fieldLabel("结束")); form.addView(endBtn);
        final long[] endTs = {existing == null ? 0
                : parseLongSafe(existing.get("end_ts"))};
        final Button endDateBtn = secondaryButton(endTs[0] > 0
                ? "结束日期：" + DF_FULL.format(new Date(endTs[0])) + " ›"
                : "选择结束日期 ›");
        endDateBtn.setContentDescription("选择结束日期");
        endDateBtn.setOnClickListener(v -> showDatePickDialog("结束日期",
                endTs[0] > 0 ? endTs[0] : System.currentTimeMillis(), ts -> {
                    endTs[0] = ts;
                    endDateBtn.setText("结束日期：" + DF_FULL.format(new Date(ts)) + " ›");
                }));
        form.addView(endDateBtn);
        EditText etEndCount = input("按次数结束时填次数，如 12",
                existing != null && "count".equals(existing.get("end_type"))
                        ? existing.get("max_count") : "");
        etEndCount.setInputType(InputType.TYPE_CLASS_NUMBER);
        form.addView(etEndCount);
        final String[] txType = {existing == null ? "支出" : existing.get("tx_type")};
        final Button typeBtn = secondaryButton("类型：" + txType[0] + " ›");
        typeBtn.setOnClickListener(v -> {
            List<String> items = new ArrayList<>();
            for (String s : new String[]{"支出","收入","报销","转账","信用卡还款"}) items.add(s);
            pickFromList("类型", items, pick -> { txType[0] = pick; typeBtn.setText("类型：" + pick + " ›"); });
        });
        form.addView(fieldLabel("类型与分类")); form.addView(typeBtn);
        final String[] category = {existing == null ? CategoryLogic.DEFAULT_EXPENSE : existing.get("category")};
        final Button catBtn = secondaryButton("分类：" + category[0] + " ›");
        catBtn.setOnClickListener(v -> showCategoryPicker(
                "收入".equals(txType[0]), category[0],
                picked -> { category[0] = picked; catBtn.setText("分类：" + picked + " ›"); }));
        form.addView(catBtn);
        final long[] accountId = {existing == null ? 0 : parseLongSafe(existing.get("account_id"))};
        final Button accBtn = secondaryButton("扣款账户：" + accountName(accountId[0]) + " ›");
        accBtn.setOnClickListener(v -> pickAccount(name -> {
            accountId[0] = accountIdByName(name);
            accBtn.setText("扣款账户：" + name + " ›");
        }));
        form.addView(fieldLabel("账户 / 账本")); form.addView(accBtn);
        form.addView(text("账本：" + bookName(currentBookId() == 0 ? 1 : currentBookId()), 14, C_MUTED, false));
        final boolean[] flagNoCount = {existing != null && (parseLongSafe(existing.get("flags")) & 1) != 0};
        final boolean[] flagNoBudget = {existing != null && (parseLongSafe(existing.get("flags")) & 2) != 0};
        final Button flag1 = chip("不计入收支", flagNoCount[0]);
        flag1.setOnClickListener(v -> { flagNoCount[0] = !flagNoCount[0]; styleChip(flag1, flagNoCount[0]); });
        final Button flag2 = chip("不计入预算", flagNoBudget[0]);
        flag2.setOnClickListener(v -> { flagNoBudget[0] = !flagNoBudget[0]; styleChip(flag2, flagNoBudget[0]); });
        LinearLayout flagRow = new LinearLayout(this);
        flagRow.setOrientation(LinearLayout.HORIZONTAL);
        flagRow.addView(flag1);
        LinearLayout.LayoutParams f2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        f2lp.leftMargin = dp(8);
        flagRow.addView(flag2, f2lp);
        form.addView(fieldLabel("标记")); form.addView(flagRow);
        EditText etNote = input("备注", existing == null ? "" : existing.get("note"));
        form.addView(fieldLabel("备注")); form.addView(etNote);
        final String[] imagePath = {existing == null ? "" : existing.get("image_path")};
        Button imgBtn = secondaryButton(imagePath[0].isEmpty() ? "添加图片" : "已附图片（点此更换）");
        imgBtn.setOnClickListener(v -> pickImage(path -> {
            imagePath[0] = path;
            imgBtn.setText("已附图片（点此更换）");
        }));
        form.addView(imgBtn);
        // v18 video field order: 名称/开始日期/重复周期/结束方式/账本/
        // 类型/分类/账户/金额/标记/备注/图片 (reorder built children).
        {
            java.util.List<View> kids = new ArrayList<>();
            for (int i = 0; i < form.getChildCount(); i++) kids.add(form.getChildAt(i));
            int[] order = {0,1, 8,9, 4,5,6,7, 10,11,12,13, 19, 14,15,16, 17,18, 2,3, 20,21,22,23,24};
            if (kids.size() == order.length) {
                form.removeAllViews();
                for (int idx : order) form.addView(kids.get(idx));
            }
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(form);
        new AlertDialog.Builder(this)
                .setTitle(existing == null ? "新建周期记账" : "修改周期记账（只影响后续）")
                .setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    long cents = parseCents(etAmount.getText().toString());
                    if (etName.getText().toString().trim().isEmpty() || cents <= 0 || startTs[0] <= 0) {
                        toast("名称、金额、开始日期要填对");
                        return;
                    }
                    android.content.ContentValues vals = new android.content.ContentValues();
                    vals.put("name", etName.getText().toString().trim());
                    vals.put("cycle", cycle[0]);
                    vals.put("interval_n", Math.max(1, parseLongSafe(etInterval.getText().toString().trim())));
                    vals.put("start_ts", startTs[0]);
                    vals.put("end_type", endType[0]);
                    if ("date".equals(endType[0])) {
                        vals.put("end_ts", Math.max(0, endTs[0]));
                        vals.put("max_count", 0);
                    } else if ("count".equals(endType[0])) {
                        vals.put("max_count", parseLongSafe(etEndCount.getText().toString().trim()));
                        vals.put("end_ts", 0);
                    } else { vals.put("end_ts", 0); vals.put("max_count", 0); }
                    vals.put("book_id", currentBookId() == 0 ? 1 : currentBookId());
                    vals.put("account_id", accountId[0]);
                    vals.put("tx_type", txType[0]);
                    vals.put("direction", "收入".equals(txType[0]) ? DbHelper.DIR_IN : DbHelper.DIR_OUT);
                    vals.put("category", category[0]);
                    vals.put("amount_cents", cents);
                    vals.put("flags", (flagNoCount[0] ? 1 : 0) | (flagNoBudget[0] ? 2 : 0));
                    vals.put("note", etNote.getText().toString().trim());
                    vals.put("image_path", imagePath[0]);
                    vals.put("enabled", 1);
                    if (existing == null) {
                        vals.put("last_generated_ts", 0);
                        vals.put("generated_count", 0);
                        db.insertRow("recurring", vals);
                    } else {
                        db.updateRow("recurring", vals, parseLongSafe(existing.get("id")));
                    }
                    generateDueRecurring();
                    toast("已保存");
                    showInstallRecurringPage();
                }).show();
    }
    /** 到期自动生成（打开 App 时补生成，幂等：last_generated_ts 水位防重复）。 */
    private void generateDueRecurring() {
        long now = System.currentTimeMillis();
        for (Map<String,String> m : db.queryRows("recurring", "enabled=1", null, "id ASC")) {
            long id = parseLongSafe(m.get("id"));
            long lastGen = parseLongSafe(m.get("last_generated_ts"));
            List<Long> dates = ReplicaLogic.recurringDates(
                    parseLongSafe(m.get("start_ts")), m.get("cycle"),
                    (int) Math.max(1, parseLongSafe(m.get("interval_n"))),
                    m.get("end_type"), parseLongSafe(m.get("end_ts")),
                    (int) parseLongSafe(m.get("max_count")), now);
            int made = 0;
            long newLast = lastGen;
            for (Long d : dates) {
                if (d <= lastGen) continue;
                DbHelper.Tx t = new DbHelper.Tx();
                t.source = DbHelper.SRC_MANUAL;
                t.amountCents = parseLongSafe(m.get("amount_cents"));
                t.direction = m.get("direction");
                t.title = m.get("name");
                t.ts = d;
                t.category = m.get("category");
                t.note = (m.get("note") == null ? "" : m.get("note")) + "（周期生成）";
                t.bookId = parseLongSafe(m.get("book_id"));
                t.accountId = parseLongSafe(m.get("account_id"));
                t.flags = (int) parseLongSafe(m.get("flags"));
                t.txType = m.get("tx_type");
                t.imagePath = m.get("image_path") == null ? "" : m.get("image_path");
                if ("报销".equals(t.txType)) t.reimburseStatus = 1;
                insertTxFull(t);
                made++;
                newLast = Math.max(newLast, d);
            }
            if (made > 0) {
                android.content.ContentValues vals = new android.content.ContentValues();
                vals.put("last_generated_ts", newLast);
                vals.put("generated_count", parseLongSafe(m.get("generated_count")) + made);
                db.updateRow("recurring", vals, id);
            }
        }
    }
    private void pickImage(StrCallback cb) {
        imagePickCallback = cb;
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.setType("image/*");
        it.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(it, REQ_PICK_IMAGE); }
        catch (Exception e) { toast("打不开图片选择器"); }
    }

    // ---- I 存钱计划 ----
    private void showSavingsPage() {
        LinearLayout box = new LinearLayout(this);
        box.addView(sectionTitle("存钱计划"));
        List<Map<String,String>> plans = db.queryRows("savings", null, null, "id DESC");
        if (plans.isEmpty()) box.addView(text("还没有存钱计划，点下面添加。", 14, C_MUTED, false));
        for (Map<String,String> p : plans) {
            long id = parseLongSafe(p.get("id"));
            long target = parseLongSafe(p.get("target_cents"));
            long saved = 0;
            for (Map<String,String> r : db.queryRows("savings_records",
                    "plan_id=?", new String[]{String.valueOf(id)}, "ts ASC"))
                saved += parseLongSafe(r.get("amount_cents"));
            double pct = ReplicaLogic.progressPercent(saved / 100.0, target / 100.0);
            LinearLayout c = card();
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView icon = text(p.get("icon") == null || p.get("icon").isEmpty() ? "存" : p.get("icon"),
                    16, C_PRIMARY_TEXT, true);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(oval(C_PRIMARY_SOFT));
            icon.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
            row.addView(icon);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, 0, 0);
            texts.addView(text(p.get("name"), 16, C_INK, true));
            texts.addView(text(ReplicaLogic.savingsMethodName(p.get("method")) + " · "
                    + new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                    .format(new Date(parseLongSafe(p.get("start_ts")))), 12, C_MUTED, false));
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(text(String.format(Locale.CHINA, "%.0f%%", pct),
                    22, C_PRIMARY_TEXT, true));
            c.addView(row);
            c.addView(bar(target > 0 ? (double) saved / target : 0, C_PRIMARY));
            c.addView(text("已存 " + money(saved) + " · 剩余 " + money(Math.max(0, target - saved))
                    + " · 总共 " + money(target), 13, C_MUTED, false));
            final Map<String,String> fp = p;
            c.setClickable(true); c.setFocusable(true);
            c.setOnClickListener(v -> showSavingsDetail(fp));
            box.addView(c);
        }
        Button add = primaryButton("+ 添加存钱计划");
        add.setOnClickListener(v -> showAddSavings());
        box.addView(add);
        showOverlay("存钱计划", scrollBox(box));
    }
    private void showAddSavings() {
        List<String> items = new ArrayList<>();
        for (String method : ReplicaLogic.SAVINGS_METHODS) {
            items.add(ReplicaLogic.savingsMethodName(method));
        }
        pickFromList("选择存钱方法", items, pick -> {
            String method = ReplicaLogic.METHOD_FLEXIBLE;
            for (String m : ReplicaLogic.SAVINGS_METHODS)
                if (ReplicaLogic.savingsMethodName(m).equals(pick)) method = m;
            final String fMethod = method;
            new AlertDialog.Builder(this).setTitle(pick)
                    .setMessage(ReplicaLogic.savingsMethodDescription(fMethod))
                    .setNegativeButton("取消", null)
                    .setPositiveButton("继续", (d, w) ->
                            promptText("计划名称", "如 旅行基金", pick, false, name ->
                                    promptText("每期/基准金额（元）",
                                            "365法填第1天金额，定额填每期金额", "", true, baseStr -> {
                                        long base = parseCents(baseStr);
                                        if (base <= 0) { toast("金额不对"); return; }
                                        long target = Math.round(
                                                ReplicaLogic.savingsTarget(fMethod, base / 100.0) * 100);
                                        android.content.ContentValues vals = new android.content.ContentValues();
                                        vals.put("name", name.isEmpty() ? pick : name);
                                        vals.put("icon", "存");
                                        vals.put("method", fMethod);
                                        vals.put("base_cents", base);
                                        vals.put("target_cents", target);
                                        vals.put("start_ts", System.currentTimeMillis());
                                        vals.put("created_ts", System.currentTimeMillis());
                                        db.insertRow("savings", vals);
                                        toast("计划已创建，目标 " + money(target));
                                        showSavingsPage();
                                    }))).show();
        });
    }
    private void showSavingsDetail(Map<String,String> plan) {
        long id = parseLongSafe(plan.get("id"));
        LinearLayout box = new LinearLayout(this);
        long target = parseLongSafe(plan.get("target_cents"));
        List<Map<String,String>> records = db.queryRows("savings_records",
                "plan_id=?", new String[]{String.valueOf(id)}, "ts DESC");
        long saved = 0;
        for (Map<String,String> r : records) saved += parseLongSafe(r.get("amount_cents"));
        LinearLayout head = card();
        head.addView(text(plan.get("name"), 18, C_INK, true));
        TextView pctBig = text(String.format(Locale.CHINA, "%.0f%%",
                ReplicaLogic.progressPercent(saved / 100.0, target / 100.0)),
                30, C_PRIMARY_TEXT, true);
        head.addView(pctBig);
        head.addView(text(ReplicaLogic.savingsMethodName(plan.get("method")) + " · 已存 "
                + money(saved) + " · 剩余 " + money(Math.max(0, target - saved))
                + " · 总共 " + money(target), 14, C_MUTED, false));
        head.addView(bar(target > 0 ? (double) saved / target : 0, C_PRIMARY));
        box.addView(head);
        Button saveBtn = primaryButton("存钱");
        saveBtn.setOnClickListener(v -> showSaveMoney(plan));
        box.addView(saveBtn);
        box.addView(sectionTitle("存钱记录"));
        if (records.isEmpty()) box.addView(text("还没有存钱记录。", 14, C_MUTED, false));
        for (Map<String,String> r : records) {
            LinearLayout c = card();
            c.addView(text(money(parseLongSafe(r.get("amount_cents"))) + "  "
                    + DF_FULL.format(new Date(parseLongSafe(r.get("ts")))), 15, C_INK, true));
            String sub = (r.get("note") == null ? "" : r.get("note"));
            if (parseLongSafe(r.get("from_account")) > 0 || parseLongSafe(r.get("to_account")) > 0) {
                sub += " " + accountName(parseLongSafe(r.get("from_account")))
                        + " → " + accountName(parseLongSafe(r.get("to_account")));
            }
            if (!sub.trim().isEmpty()) c.addView(text(sub.trim(), 13, C_MUTED, false));
            final long rid = parseLongSafe(r.get("id"));
            Button cancel = dangerButton("取消这笔存钱");
            cancel.setOnClickListener(v -> confirm("取消存钱", "删除这条存钱记录？", () -> {
                db.deleteRow("savings_records", rid);
                showSavingsDetail(plan);
            }));
            c.addView(cancel);
            box.addView(c);
        }
        Button delPlan = dangerButton("删除计划");
        delPlan.setOnClickListener(v -> confirm("删除计划", "计划和存钱记录一起删除？", () -> {
            db.rawDb().delete("savings_records", "plan_id=?", new String[]{String.valueOf(id)});
            db.deleteRow("savings", id);
            showSavingsPage();
        }));
        box.addView(delPlan);
        showOverlay("存钱计划详情", scrollBox(box));
    }
    private void showSaveMoney(Map<String,String> plan) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(6), dp(20), dp(4));
        final long[] saveTs = {System.currentTimeMillis()};
        final Button timeBtn = secondaryButton("时间："
                + DF_FULL.format(new Date(saveTs[0])) + " ›");
        timeBtn.setContentDescription("选择存钱日期");
        timeBtn.setOnClickListener(v -> showDatePickDialog("存钱日期", saveTs[0], ts -> {
            saveTs[0] = ts;
            timeBtn.setText("时间：" + DF_FULL.format(new Date(ts)) + " ›");
        }));
        form.addView(fieldLabel("时间")); form.addView(timeBtn);
        EditText etAmount = input("金额（元）", "");
        etAmount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        form.addView(fieldLabel("金额")); form.addView(etAmount);
        EditText etNote = input("备注", "");
        form.addView(fieldLabel("备注")); form.addView(etNote);
        final long[] fromAcc = {0};
        final long[] toAcc = {0};
        final Button fromBtn = secondaryButton("转出账户：不选择 ›");
        fromBtn.setOnClickListener(v -> pickAccount(name -> {
            fromAcc[0] = accountIdByName(name);
            fromBtn.setText("转出账户：" + name + " ›");
        }));
        final Button toBtn = secondaryButton("转入账户：不选择 ›");
        toBtn.setOnClickListener(v -> pickAccount(name -> {
            toAcc[0] = accountIdByName(name);
            toBtn.setText("转入账户：" + name + " ›");
        }));
        form.addView(fieldLabel("关联账单（可选，选转出/转入账户即关联）"));
        form.addView(fromBtn); form.addView(toBtn);
        form.addView(text("账本：" + bookName(currentBookId() == 0 ? 1 : currentBookId()), 14, C_MUTED, false));
        final String[] imagePath = {""};
        Button imgBtn = secondaryButton("添加图片");
        imgBtn.setOnClickListener(v -> pickImage(path -> {
            imagePath[0] = path;
            imgBtn.setText("已附图片（点此更换）");
        }));
        form.addView(imgBtn);
        ScrollView sv = new ScrollView(this);
        sv.addView(form);
        new AlertDialog.Builder(this).setTitle("存钱").setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    long cents = parseCents(etAmount.getText().toString());
                    long ts = saveTs[0];
                    if (cents <= 0 || ts <= 0) { toast("金额不对"); return; }
                    android.content.ContentValues vals = new android.content.ContentValues();
                    vals.put("plan_id", parseLongSafe(plan.get("id")));
                    vals.put("ts", ts);
                    vals.put("amount_cents", cents);
                    vals.put("note", etNote.getText().toString().trim());
                    vals.put("book_id", currentBookId() == 0 ? 1 : currentBookId());
                    vals.put("from_account", fromAcc[0]);
                    vals.put("to_account", toAcc[0]);
                    vals.put("image_path", imagePath[0]);
                    db.insertRow("savings_records", vals);
                    toast("已存入 " + money(cents));
                    showSavingsDetail(plan);
                }).show();
    }


    // ---- L 设置 ----
    private View toggleRow(String title, String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        row.setMinimumHeight(dp(DesignTokens.DRAWER_ROW_DP));
        row.setBackground(rippleBg(Color.TRANSPARENT, 0, DesignTokens.RADIUS_CONTROL_DP));
        row.addView(text(title, 15, C_INK, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final boolean[] on = {settingBool(key, def)};
        final Button b = baseButton("");
        b.setMinHeight(dp(DesignTokens.SWITCH_H_DP));
        b.setMinWidth(dp(DesignTokens.SWITCH_W_DP));
        b.setPadding(0, 0, 0, 0);
        final Runnable style = () -> {
            b.setText(on[0] ? "●  " : "  ●");
            b.setTextSize(15);
            b.setTextColor(Color.WHITE);
            b.setGravity(on[0] ? Gravity.END | Gravity.CENTER_VERTICAL
                    : Gravity.START | Gravity.CENTER_VERTICAL);
            b.setBackground(rippleBg(on[0] ? C_PRIMARY : C_TRACK, 0, DesignTokens.RADIUS_DIALOG_DP));
            b.setContentDescription(title + (on[0] ? "开" : "关"));
        };
        style.run();
        View.OnClickListener toggleClick = v -> {
            on[0] = !on[0];
            setSetting(key, on[0] ? "1" : "0");
            if ("theme_auto_night".equals(key)) {
                getSharedPreferences("billagg_ui", MODE_PRIVATE).edit()
                        .putBoolean("theme_auto_night_pref", on[0]).apply();
            }
            style.run();
        };
        b.setOnClickListener(toggleClick);
        row.setClickable(true); row.setFocusable(true);
        row.setOnClickListener(toggleClick); // whole row = touch target
        row.addView(b, new LinearLayout.LayoutParams(
                dp(DesignTokens.SWITCH_W_DP), dp(DesignTokens.SWITCH_H_DP)));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(row);
        wrap.addView(divider());
        wrap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }
// ================= v24: subscriptions / AA / credit / insights =================

private String fmtDay(long ts) {
return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(ts));
}

/** Future money events (recurring, installments, subscriptions,
* credit-card repayments) within [from, to). Delta negative = outflow. */
private List<FeatureLogic.FlowEvent> futureFlowEvents(long from, long to) {
List<FeatureLogic.FlowEvent> events = new ArrayList<>();
long now = System.currentTimeMillis();
for (Map<String,String> m: db.queryRows("recurring", null, null, "id ASC")) {
if ("0".equals(m.get("enabled"))) continue;
List<Long> dates = ReplicaLogic.recurringDates(
parseLongSafe(m.get("start_ts")), m.get("cycle"),
(int) Math.max(1, parseLongSafe(m.get("interval_n"))),
m.get("end_type"), parseLongSafe(m.get("end_ts")),
(int) parseLongSafe(m.get("max_count")), to);
long amt = parseLongSafe(m.get("amount_cents"));
boolean income = DbHelper.DIR_IN.equals(m.get("direction"));
for (Long d: dates) {
if (d >= from && d < to && d > now) {
events.add(new FeatureLogic.FlowEvent(d,
income? amt: -amt, "周期·" + m.get("name")));
}
}
}
for (Map<String,String> m: db.queryRows("installments", null, null, "id ASC")) {
long per = parseLongSafe(m.get("per_cents"));
int periods = (int) parseLongSafe(m.get("periods"));
Calendar c = Calendar.getInstance();
c.setTimeInMillis(parseLongSafe(m.get("first_ts")));
for (int i = 0; i < periods; i++) {
Calendar cc = (Calendar) c.clone();
cc.add(Calendar.MONTH, i);
long ts = cc.getTimeInMillis();
if (ts >= from && ts < to && ts > now) {
events.add(new FeatureLogic.FlowEvent(ts, -per, "分期·" + m.get("name")));
}
}
}
for (Map<String,String> m: db.queryRows("subscriptions", null, null, "id ASC")) {
if (!"1".equals(m.get("active"))) continue;
long amt = parseLongSafe(m.get("amount_cents"));
long ts = FeatureLogic.nextRenewal(parseLongSafe(m.get("next_ts")),
m.get("cycle"), now);
int guard = 0;
while (ts > 0 && ts < to && guard++ < 60) {
if (ts >= from) {
events.add(new FeatureLogic.FlowEvent(ts, -amt, "订阅·" + m.get("name")));
}
Calendar c = Calendar.getInstance();
c.setTimeInMillis(ts);
if (FeatureLogic.SUB_WEEKLY.equals(m.get("cycle"))) c.add(Calendar.DAY_OF_MONTH, 7);
else if (FeatureLogic.SUB_QUARTERLY.equals(m.get("cycle"))) c.add(Calendar.MONTH, 3);
else if (FeatureLogic.SUB_YEARLY.equals(m.get("cycle"))) c.add(Calendar.YEAR, 1);
else c.add(Calendar.MONTH, 1);
ts = c.getTimeInMillis();
}
}
for (Map<String,String> m: db.queryRows("credit_cards", null, null, "id ASC")) {
long used = parseLongSafe(m.get("used_cents"));
if (used <= 0) continue;
long repay = FeatureLogic.nextDayOfMonth(
(int) parseLongSafe(m.get("repay_day")), now);
if (repay >= from && repay < to) {
events.add(new FeatureLogic.FlowEvent(repay, -used, "信用卡还款·" + m.get("name")));
}
}
return events;
}

private long pendingOutflowUntil(long to) {
long sum = 0;
for (FeatureLogic.FlowEvent e: futureFlowEvents(System.currentTimeMillis(), to)) {
if (e.deltaCents < 0) sum += -e.deltaCents;
}
return sum;
}

/** Account balances (initial + counted income - counted expense). */
private Map<Long, Long> accountBalances() {
Map<Long, Long> out = new LinkedHashMap<>();
List<DbHelper.Tx> all = db.list(null, 10000);
for (Map<String,String> a: db.queryRows("accounts", null, null, "id ASC")) {
long id = parseLongSafe(a.get("id"));
long bal = parseLongSafe(a.get("initial_cents"));
for (DbHelper.Tx t: all) {
if (t.accountId!= id ||!counted(t)) continue;
bal += DbHelper.DIR_IN.equals(t.direction)? t.amountCents: -t.amountCents;
}
out.put(id, bal);
}
return out;
}

private long creditDebtTotal() {
long sum = 0;
for (Map<String,String> m: db.queryRows("credit_cards", null, null, "id ASC")) {
sum += Math.max(0, parseLongSafe(m.get("used_cents")));
}
return sum;
}

/** Local reminder notifications; degrade to in-app banners when the
* notification permission is not granted (never claim pushed). */
private void maybeNotifyReminders() {
try {
List<String> lines = reminderLines();
if (lines.isEmpty()) return;
String today = fmtDay(System.currentTimeMillis());
if (today.equals(setting("reminder_notified_day", ""))) return;
if (Build.VERSION.SDK_INT >= 33
&& checkSelfPermission("android.permission.POST_NOTIFICATIONS")
!= android.content.pm.PackageManager.PERMISSION_GRANTED) {
if (!settingBool("reminder_perm_asked", false)) {
setSetting("reminder_perm_asked", "1");
requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 77);
}
return; // banner on home still shows; do not mark notified
}
android.app.NotificationManager nm = (android.app.NotificationManager)
getSystemService(NOTIFICATION_SERVICE);
if (nm == null) return;
if (Build.VERSION.SDK_INT >= 26) {
nm.createNotificationChannel(new android.app.NotificationChannel(
"billagg_reminders", "账单提醒",
android.app.NotificationManager.IMPORTANCE_DEFAULT));
}
Intent open = new Intent(this, MainActivity.class);
android.app.PendingIntent pi = android.app.PendingIntent.getActivity(
this, 0, open, android.app.PendingIntent.FLAG_UPDATE_CURRENT
| android.app.PendingIntent.FLAG_IMMUTABLE);
StringBuilder body = new StringBuilder();
for (String l: lines) body.append(l).append("\n");
android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26
? new android.app.Notification.Builder(this, "billagg_reminders")
: new android.app.Notification.Builder(this);
b.setSmallIcon(R.drawable.ic_stat_bill)
.setContentTitle("聚合账单提醒")
.setContentText(lines.get(0))
.setStyle(new android.app.Notification.BigTextStyle()
.bigText(body.toString().trim()))
.setContentIntent(pi)
.setAutoCancel(true);
nm.notify(2401, b.build());
setSetting("reminder_notified_day", today);
} catch (Exception ignored) {}
}

/** One home todo entry (v25: pending / renewal / repayment / anomaly
 *  share one card instead of stacked banners). */
private class TodoItem {
    int icon; int color; String title; String sub; String line;
    Runnable action; Runnable ignore;
    TodoItem(int icon, int color, String title, String sub,
             Runnable action, Runnable ignore) {
        this.icon = icon; this.color = color; this.title = title;
        this.sub = sub; this.line = title + (sub.isEmpty() ? "" : "，" + sub);
        this.action = action; this.ignore = ignore;
    }
}

/** Due-soon subscription / credit repayment todos. */
private List<TodoItem> reminderItems() {
List<TodoItem> items = new ArrayList<>();
long now = System.currentTimeMillis();
for (Map<String,String> m: db.queryRows("subscriptions", null, null, "id ASC")) {
if (!"1".equals(m.get("active"))) continue;
long next = FeatureLogic.nextRenewal(parseLongSafe(m.get("next_ts")),
m.get("cycle"), now);
if (next > 0 && FeatureLogic.dueSoon(next, now, 3)) {
int d = FeatureLogic.daysUntil(next, now);
items.add(new TodoItem(IconView.CYCLE, menuColorFor("订阅"),
"订阅「" + m.get("name") + "」" + money(parseLongSafe(m.get("amount_cents"))),
d == 0 ? "今天续费" : d + " 天后续费",
this::showSubscriptionsPage, null));
}
}
for (Map<String,String> m: db.queryRows("credit_cards", null, null, "id ASC")) {
long used = parseLongSafe(m.get("used_cents"));
if (used <= 0) continue;
long repay = FeatureLogic.nextDayOfMonth(
(int) parseLongSafe(m.get("repay_day")), now);
if (FeatureLogic.dueSoon(repay, now, 3)) {
int d = FeatureLogic.daysUntil(repay, now);
items.add(new TodoItem(IconView.CARD, menuColorFor("信用卡"),
"信用卡「" + m.get("name") + "」待还 " + money(used),
d == 0 ? "今天是还款日" : d + " 天后还款",
this::showCreditCardsPage, null));
}
}
return items;
}

private List<String> reminderLines() {
    List<String> lines = new ArrayList<>();
    for (TodoItem it : reminderItems()) lines.add(it.line);
    return lines;
}

/** Recent anomalous expenses (last 7 days) not yet ignored. */
private List<DbHelper.Tx> anomalyTxs() {
long now = System.currentTimeMillis();
List<Long> histAmounts = new ArrayList<>();
List<DbHelper.Tx> recent = new ArrayList<>();
String ignored = setting("anomaly_ignored", "");
for (DbHelper.Tx t: db.list(null, 10000)) {
if (!DbHelper.DIR_OUT.equals(t.direction) ||!counted(t)) continue;
if (t.ts >= now - 90L * 86400000L && t.ts < now - 7L * 86400000L) {
histAmounts.add(t.amountCents);
}
if (t.ts >= now - 7L * 86400000L) recent.add(t);
}
long avg = FeatureLogic.averageSingle(histAmounts);
List<DbHelper.Tx> out = new ArrayList<>();
for (DbHelper.Tx t: recent) {
if (ignored.contains("," + t.id + ",")) continue;
boolean dup = false;
for (DbHelper.Tx o: recent) {
if (o.id!= t.id && FeatureLogic.isDuplicateSuspect(
t.title, t.amountCents, t.ts, o.title, o.amountCents, o.ts)) {
dup = true; break;
}
}
if (dup || FeatureLogic.isAnomaly(t.amountCents, avg)) out.add(t);
}
return out;
}

private void ignoreAnomaly(long txId) {
String ignored = setting("anomaly_ignored", ",");
if (!ignored.contains("," + txId + ",")) {
setSetting("anomaly_ignored", ignored + txId + ",");
}
}

/** v25 home todo card: pending fills, renewals, repayments and
 *  anomalies in one quiet list. Returns null when nothing to do. */
private View buildTodoCard(List<DbHelper.Tx> pendingList) {
List<TodoItem> items = new ArrayList<>();
if (!pendingList.isEmpty()) {
final DbHelper.Tx first = pendingList.get(pendingList.size() - 1);
items.add(new TodoItem(IconView.FLAG, C_WARN,
pendingList.size() + " 笔待填收款方/付款方", "补上商户名，分类就准了",
() -> showTxDialog(first), null));
}
items.addAll(reminderItems());
List<DbHelper.Tx> anomalies = anomalyTxs();
if (!anomalies.isEmpty()) {
final DbHelper.Tx first = anomalies.get(0);
items.add(new TodoItem(IconView.SHIELD, C_EXPENSE,
"异常支出 " + anomalies.size() + " 笔",
first.title + " " + money(first.amountCents) + "，看看是不是记错了",
() -> showTxDetailCard(first),
() -> {
for (DbHelper.Tx t: anomalies) ignoreAnomaly(t.id);
refreshOverview();
}));
}
if (items.isEmpty()) return null;
LinearLayout c = card();
LinearLayout head = new LinearLayout(this);
head.setOrientation(LinearLayout.HORIZONTAL);
head.setGravity(Gravity.CENTER_VERTICAL);
head.addView(text("待办", DesignTokens.CARD_TITLE_SP, C_INK, true));
head.addView(badge(items.size() + " 件", C_PRIMARY_TEXT));
c.addView(head);
for (int i = 0; i < items.size(); i++) {
TodoItem it = items.get(i);
if (i > 0) c.addView(insetDivider());
LinearLayout row = listRow(it.icon, it.color, it.title, it.sub,
"", C_MUTED, it.ignore == null, it.action);
row.setMinimumHeight(dp(DesignTokens.TODO_ROW_DP));
if (it.ignore != null) {
Button ignore = textButton("忽略");
ignore.setOnClickListener(v -> it.ignore.run());
row.addView(ignore);
}
c.addView(row);
}
return c;
}

// ---- 订阅 ----

private void showSubscriptionsPage() {
    LinearLayout box = new LinearLayout(this);
    long now = System.currentTimeMillis();
    List<Map<String,String>> subs = db.queryRows("subscriptions", null, null, "id ASC");
    long monthlyTotal = 0, yearlyTotal = 0, savedMonthly = 0;
    int activeN = 0;
    List<String> tracked = new ArrayList<>();
    for (Map<String,String> m : subs) {
        tracked.add(m.get("name"));
        long amt = parseLongSafe(m.get("amount_cents"));
        if ("1".equals(m.get("active"))) {
            activeN++;
            monthlyTotal += FeatureLogic.subMonthlyCost(amt, m.get("cycle"));
            yearlyTotal += FeatureLogic.subYearlyCost(amt, m.get("cycle"));
        } else {
            savedMonthly += FeatureLogic.subMonthlyCost(amt, m.get("cycle"));
        }
    }
    String sumSub = activeN + " 个在订 · 年成本 " + money(yearlyTotal);
    if (savedMonthly > 0) sumSub += " · 已取消每月省 " + money(savedMonthly);
    box.addView(summaryCard("每月订阅", money(monthlyTotal), sumSub, C_INK));

    // Suggestions from history, same row shape as the list below.
    List<FeatureLogic.Hist> hist = new ArrayList<>();
    for (DbHelper.Tx t : db.list(null, 10000)) {
        if (DbHelper.DIR_OUT.equals(t.direction) && counted(t)) {
            hist.add(new FeatureLogic.Hist(t.title, t.amountCents, t.ts));
        }
    }
    List<FeatureLogic.Suggestion> suggestions =
            FeatureLogic.detectSubscriptions(hist, tracked, now);
    if (!suggestions.isEmpty()) {
        box.addView(sectionTitle("疑似订阅"));
        LinearLayout sugCard = card();
        for (int i = 0; i < suggestions.size(); i++) {
            FeatureLogic.Suggestion sg = suggestions.get(i);
            if (i > 0) sugCard.addView(insetDivider());
            LinearLayout row = listRow(IconView.CYCLE, menuColorFor("订阅"),
                    sg.name,
                    money(sg.amountCents) + " / " + FeatureLogic.subCycleName(sg.cycle)
                            + " · 出现 " + sg.count + " 次",
                    "", C_MUTED, false, null);
            Button add = textButton("加入");
            add.setOnClickListener(v -> {
                android.content.ContentValues vals = new android.content.ContentValues();
                vals.put("name", sg.name);
                vals.put("amount_cents", sg.amountCents);
                vals.put("cycle", sg.cycle);
                vals.put("next_ts", sg.nextTs);
                vals.put("category", "");
                vals.put("account_id", 0);
                vals.put("active", 1);
                vals.put("created_ts", System.currentTimeMillis());
                db.insertRow("subscriptions", vals);
                toast("已加入订阅");
                showSubscriptionsPage();
            });
            row.addView(add);
            sugCard.addView(row);
        }
        box.addView(sugCard);
    }

    if (subs.isEmpty()) {
        box.addView(emptyCard(IconView.CYCLE, menuColorFor("订阅"),
                "还没有订阅",
                "把会员、云盘、音乐这些按月扣的记在这里，续费前会提醒你。",
                "添加订阅", this::showSubscriptionEditor));
    } else {
        box.addView(sectionTitle("我的订阅"));
        LinearLayout list = card();
        for (int i = 0; i < subs.size(); i++) {
            Map<String,String> m = subs.get(i);
            long id = parseLongSafe(m.get("id"));
            long amt = parseLongSafe(m.get("amount_cents"));
            boolean active = "1".equals(m.get("active"));
            long next = FeatureLogic.nextRenewal(parseLongSafe(m.get("next_ts")),
                    m.get("cycle"), now);
            if (i > 0) list.addView(insetDivider());
            String sub = active
                    ? UsabilityLogic.renewalLabel(next, now)
                    : "已取消 · 每月省 " + money(FeatureLogic.subMonthlyCost(amt, m.get("cycle")));
            LinearLayout row = listRow(IconView.CYCLE,
                    active ? menuColorFor("订阅") : C_MUTED,
                    m.get("name"), sub,
                    money(amt) + "/" + FeatureLogic.subCycleName(m.get("cycle")),
                    active ? C_INK : C_MUTED, true,
                    () -> showSubscriptionActions(m));
            list.addView(row);
        }
        box.addView(list);
        box.addView(text("续费前 3 天会在首页待办里提醒。取消要到对应平台操作，这里只记录。",
                DesignTokens.SUB_TEXT_SP, C_MUTED, false));
    }
    showOverlay("订阅", scrollBox(box), IconView.PLUS, "添加订阅",
            this::showSubscriptionEditor);
}

private void showSubscriptionActions(Map<String,String> m) {
    long id = parseLongSafe(m.get("id"));
    boolean active = "1".equals(m.get("active"));
    List<String> items = new ArrayList<>();
    items.add(active ? "标记已取消" : "恢复订阅");
    items.add("删除");
    pickFromList(m.get("name"), items, pick -> {
        if (pick.equals("标记已取消")) {
            confirm("标记已取消",
                    "请先到对应平台取消自动续费，这里只记录省钱统计。确定？", () -> {
                        android.content.ContentValues vals = new android.content.ContentValues();
                        vals.put("active", 0);
                        vals.put("cancelled_ts", System.currentTimeMillis());
                        db.updateRow("subscriptions", vals, id);
                        showSubscriptionsPage();
                    });
        } else if (pick.equals("恢复订阅")) {
            android.content.ContentValues vals = new android.content.ContentValues();
            vals.put("active", 1);
            db.updateRow("subscriptions", vals, id);
            showSubscriptionsPage();
        } else {
            confirm("删除订阅", "确定删除这条记录？", () -> {
                db.deleteRow("subscriptions", id);
                showSubscriptionsPage();
            });
        }
    });
}

private void showSubscriptionEditor() {
    LinearLayout rows = new LinearLayout(this);
    rows.setOrientation(LinearLayout.VERTICAL);
    EditText etName = input("如 网易云音乐会员", "");
    rows.addView(formRow("名称", etName));
    EditText etAmount = input("金额（元）", "");
    etAmount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
    rows.addView(formRow("金额", etAmount));
    final String[] cycle = {FeatureLogic.SUB_MONTHLY};
    // v27: pick a date, don't count days. Default = one cycle from
    // today; switching cycle re-derives it until the user picks a
    // date by hand.
    final long[] nextTs = {UsabilityLogic.defaultRenewal(cycle[0],
            System.currentTimeMillis())};
    final boolean[] datePicked = {false};
    final Button dateBtn = secondaryButton(
            UsabilityLogic.renewalLabel(nextTs[0], System.currentTimeMillis()) + " ›");
    dateBtn.setContentDescription("选择下次续费日期");
    dateBtn.setOnClickListener(v -> showDatePickDialog("下次续费日期", nextTs[0], ts -> {
        nextTs[0] = ts;
        datePicked[0] = true;
        dateBtn.setText(UsabilityLogic.renewalLabel(nextTs[0],
                System.currentTimeMillis()) + " ›");
    }));
    final Button cycleBtn = secondaryButton("每月 ›");
    cycleBtn.setOnClickListener(v -> {
        List<String> items = new ArrayList<>();
        items.add("每周"); items.add("每月"); items.add("每季"); items.add("每年");
        pickFromList("订阅周期", items, pick -> {
            cycle[0] = "每周".equals(pick) ? FeatureLogic.SUB_WEEKLY
                    : "每季".equals(pick) ? FeatureLogic.SUB_QUARTERLY
                    : "每年".equals(pick) ? FeatureLogic.SUB_YEARLY
                    : FeatureLogic.SUB_MONTHLY;
            cycleBtn.setText(pick + " ›");
            if (!datePicked[0]) {
                nextTs[0] = UsabilityLogic.defaultRenewal(cycle[0],
                        System.currentTimeMillis());
                dateBtn.setText(UsabilityLogic.renewalLabel(nextTs[0],
                        System.currentTimeMillis()) + " ›");
            }
        });
    });
    rows.addView(formRow("周期", cycleBtn));
    rows.addView(formRow("下次续费", dateBtn));
    EditText etCat = input("分类，如 娱乐休闲-影视音乐", "娱乐休闲-影视音乐");
    rows.addView(formRow("分类", etCat));
    final long[] accountId = {0};
    final Button accBtn = secondaryButton("不选择账户 ›");
    accBtn.setOnClickListener(v -> pickAccount(name -> {
        accountId[0] = accountIdByName(name);
        accBtn.setText(name + " ›");
    }));
    rows.addView(formRow("扣款账户", accBtn));
    new AlertDialog.Builder(this).setTitle("添加订阅").setView(formScroll(rows))
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", (d, w) -> {
                String name = etName.getText().toString().trim();
                long cents = parseCents(etAmount.getText().toString());
                if (name.isEmpty() || cents <= 0) { toast("名称和金额要填对"); return; }
                android.content.ContentValues vals = new android.content.ContentValues();
                vals.put("name", name);
                vals.put("amount_cents", cents);
                vals.put("cycle", cycle[0]);
                vals.put("next_ts", nextTs[0]);
                vals.put("category", etCat.getText().toString().trim());
                vals.put("account_id", accountId[0]);
                vals.put("active", 1);
                vals.put("created_ts", System.currentTimeMillis());
                db.insertRow("subscriptions", vals);
                toast("订阅已添加");
                showSubscriptionsPage();
            }).show();
}


// ---- AA分账 ----
private void showSplitsPage() {
    LinearLayout box = new LinearLayout(this);
    List<Map<String,String>> splits = db.queryRows("splits", null, null, "id DESC");
    long receivable = 0;
    int openN = 0;
    for (Map<String,String> m : splits) {
        boolean open = false;
        for (Map<String,String> sh : db.queryRows("split_shares",
                "split_id=?", new String[]{m.get("id")}, "id ASC")) {
            if (!"1".equals(sh.get("settled"))) {
                open = true;
                if (!sh.get("person").equals(m.get("payer")))
                    receivable += parseLongSafe(sh.get("share_cents"));
            }
        }
        if (open) openN++;
    }
    box.addView(summaryCard("待收", money(receivable),
            splits.isEmpty() ? "聚餐、宿舍水电、旅行拼单都在这里分"
                    : openN + " 单还没结清 · 共 " + splits.size() + " 单",
            receivable > 0 ? C_INCOME : C_INK));
    if (splits.isEmpty()) {
        box.addView(emptyCard(IconView.REIMBURSE, menuColorFor("AA分账"),
                "还没有分账单",
                "记谁付的、每人应付多少，结算后打勾。自己的份额能生成支出。",
                "新建分账", this::showSplitEditor));
    } else {
        LinearLayout list = card();
        for (int i = 0; i < splits.size(); i++) {
            Map<String,String> m = splits.get(i);
            long id = parseLongSafe(m.get("id"));
            List<Map<String,String>> shares = db.queryRows("split_shares",
                    "split_id=?", new String[]{String.valueOf(id)}, "id ASC");
            long settledAmt = 0, totalShare = 0;
            int settledCount = 0;
            for (Map<String,String> sh : shares) {
                totalShare += parseLongSafe(sh.get("share_cents"));
                if ("1".equals(sh.get("settled"))) {
                    settledAmt += parseLongSafe(sh.get("share_cents"));
                    settledCount++;
                }
            }
            boolean done = settledCount >= shares.size();
            if (i > 0) list.addView(insetDivider());
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.addView(listRow(IconView.REIMBURSE, menuColorFor("AA分账"),
                    m.get("name"),
                    m.get("payer") + " 付的 · " + shares.size() + " 人 · "
                            + fmtDay(parseLongSafe(m.get("ts"))),
                    money(parseLongSafe(m.get("total_cents"))),
                    C_INK, true, () -> showSplitDetail(m)));
            LinearLayout meta = new LinearLayout(this);
            meta.setOrientation(LinearLayout.HORIZONTAL);
            meta.setGravity(Gravity.CENTER_VERTICAL);
            meta.setPadding(dp(DesignTokens.ICON_CIRCLE_DP + 12), 0, 0, dp(8));
            meta.addView(bar(totalShare > 0 ? (double) settledAmt / totalShare : 0,
                    done ? C_INCOME : C_PRIMARY_TEXT),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            meta.addView(badge(done ? "已结清" : "已结算 " + settledCount + "/" + shares.size(),
                    done ? C_INCOME : C_PRIMARY_TEXT));
            item.addView(meta);
            list.addView(item);
        }
        box.addView(list);
    }
    showOverlay("AA分账", scrollBox(box), IconView.PLUS, "新建分账",
            this::showSplitEditor);
}

private void showSplitEditor() {
    LinearLayout rows = new LinearLayout(this);
    rows.setOrientation(LinearLayout.VERTICAL);
    EditText etName = input("如 宿舍聚餐", "");
    rows.addView(formRow("活动名", etName));
    EditText etTotal = input("总金额（元）", "");
    etTotal.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
    rows.addView(formRow("总金额", etTotal));
    // v27: people as chips, added one by one (type name, tap 添加 or
    // press enter; tap chip x to remove). First chip is the payer.
    // Pasting legacy "我,小明,小红" still splits into chips.
    final List<String> people = new ArrayList<>();
    people.add("我");
    LinearLayout chipBox = new LinearLayout(this);
    chipBox.setOrientation(LinearLayout.VERTICAL);
    final Runnable[] renderChips = new Runnable[1];
    renderChips[0] = () -> {
        chipBox.removeAllViews();
        LinearLayout line = null;
        for (int i = 0; i < people.size(); i++) {
            if (i % 3 == 0) {
                line = new LinearLayout(this);
                line.setOrientation(LinearLayout.HORIZONTAL);
                chipBox.addView(line);
            }
            final String person = people.get(i);
            Button chipBtn = chip(person + (i == 0 ? "（付款人）" : "") + "  ×", i == 0);
            chipBtn.setContentDescription("移除参与人" + person);
            chipBtn.setOnClickListener(v -> {
                people.remove(person);
                renderChips[0].run();
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(6); clp.bottomMargin = dp(6);
            line.addView(chipBtn, clp);
        }
        if (people.isEmpty())
            chipBox.addView(text("还没有参与人，先加付款人", 13, C_MUTED, false));
    };
    renderChips[0].run();
    rows.addView(formRow("参与人", chipBox));
    LinearLayout addRow = new LinearLayout(this);
    addRow.setOrientation(LinearLayout.HORIZONTAL);
    addRow.setGravity(Gravity.CENTER_VERTICAL);
    final EditText etPerson = input("输入名字，如 小明", "");
    etPerson.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    final Runnable addPerson = () -> {
        List<String> parsed = UsabilityLogic.parsePeople(etPerson.getText().toString());
        boolean added = false;
        for (String n : parsed) added |= UsabilityLogic.addPerson(people, n);
        if (!added && !parsed.isEmpty()) toast("已经有这个人了");
        etPerson.setText("");
        renderChips[0].run();
    };
    etPerson.setOnEditorActionListener((v, actionId, ev) -> {
        addPerson.run();
        return true;
    });
    addRow.addView(etPerson, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    Button addBtn = secondaryButton("添加");
    addBtn.setContentDescription("添加参与人");
    addBtn.setOnClickListener(v -> addPerson.run());
    LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    abLp.leftMargin = dp(8);
    addRow.addView(addBtn, abLp);
    rows.addView(formRow("", addRow));
    EditText etCustom = input("留空=均分；自定义如 30,30,30", "");
    rows.addView(formRow("自定义份额", etCustom));
    EditText etCat = input("可空，如 三餐-聚餐", "三餐-聚餐");
    rows.addView(formRow("分类", etCat));
    new AlertDialog.Builder(this).setTitle("新建分账").setView(formScroll(rows))
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", (d, w) -> {
                String name = etName.getText().toString().trim();
                long total = parseCents(etTotal.getText().toString());
                // include a typed-but-not-added name, so 保存 never
                // silently drops the last person
                for (String n : UsabilityLogic.parsePeople(etPerson.getText().toString()))
                    UsabilityLogic.addPerson(people, n);
                if (name.isEmpty() || total <= 0 || people.size() < 2) {
                    toast("活动名、金额、至少 2 位参与人要填对"); return;
                }
                long[] shares;
                String custom = etCustom.getText().toString().trim();
                if (custom.isEmpty()) {
                    shares = FeatureLogic.equalShares(total, people.size());
                } else {
                    String[] parts = custom.split("[,，、]");
                    if (parts.length != people.size()) {
                        toast("自定义份额个数要和人数一致"); return;
                    }
                    shares = new long[people.size()];
                    for (int i = 0; i < parts.length; i++) {
                        shares[i] = parseCents(parts[i]);
                        if (shares[i] < 0) { toast("份额金额不对"); return; }
                    }
                    if (!FeatureLogic.customSharesValid(total, shares)) {
                        toast("份额合计要等于总金额"); return;
                    }
                }
                android.content.ContentValues vals = new android.content.ContentValues();
                vals.put("name", name);
                vals.put("total_cents", total);
                vals.put("payer", people.get(0));
                vals.put("category", etCat.getText().toString().trim());
                vals.put("ts", System.currentTimeMillis());
                vals.put("created_ts", System.currentTimeMillis());
                long splitId = db.insertRow("splits", vals);
                for (int i = 0; i < people.size(); i++) {
                    android.content.ContentValues sh = new android.content.ContentValues();
                    sh.put("split_id", splitId);
                    sh.put("person", people.get(i));
                    sh.put("share_cents", shares[i]);
                    sh.put("settled", i == 0 ? 1 : 0);
                    db.insertRow("split_shares", sh);
                }
                toast("分账已创建");
                showSplitsPage();
            }).show();
}

private void showSplitDetail(Map<String,String> m) {
    long id = parseLongSafe(m.get("id"));
    long total = parseLongSafe(m.get("total_cents"));
    List<Map<String,String>> shares = db.queryRows("split_shares",
            "split_id=?", new String[]{String.valueOf(id)}, "id ASC");
    LinearLayout box = new LinearLayout(this);
    box.addView(summaryCard(m.get("name"), money(total),
            m.get("payer") + " 付的 · " + shares.size() + " 人 · "
                    + fmtDay(parseLongSafe(m.get("ts"))), C_INK));
    box.addView(sectionTitle("每人应付"));
    LinearLayout list = card();
    StringBuilder shareText = new StringBuilder();
    shareText.append(m.get("name"))
            .append(" 总计 ").append(money(total))
            .append("，").append(m.get("payer")).append(" 付的\n");
    for (int i = 0; i < shares.size(); i++) {
        Map<String,String> sh = shares.get(i);
        long shareId = parseLongSafe(sh.get("id"));
        boolean settled = "1".equals(sh.get("settled"));
        boolean isPayer = sh.get("person").equals(m.get("payer"));
        if (i > 0) list.addView(insetDivider());
        LinearLayout row = listRow(IconView.REIMBURSE,
                settled ? C_MUTED : menuColorFor("AA分账"),
                sh.get("person") + (isPayer ? "（付款人）" : ""),
                settled ? "已结算，点一下可撤销" : "还没给，点一下标记结算",
                money(parseLongSafe(sh.get("share_cents"))),
                settled ? C_MUTED : C_EXPENSE, false,
                () -> {
                    android.content.ContentValues vals = new android.content.ContentValues();
                    vals.put("settled", settled ? 0 : 1);
                    db.updateRow("split_shares", vals, shareId);
                    showSplitDetail(m);
                });
        row.addView(badge(settled ? "已结算" : "待付",
                settled ? C_INCOME : C_WARN));
        list.addView(row);
        shareText.append(sh.get("person")).append(" 应付 ")
                .append(money(parseLongSafe(sh.get("share_cents"))))
                .append(settled ? "（已结算）" : "").append("\n");
    }
    box.addView(list);
    Button gen = primaryButton("生成关联账单");
    gen.setOnClickListener(v -> {
        String genKey = "split_generated_" + m.get("id");
        if ("1".equals(db.getSetting(genKey, ""))) { toast("已生成过关联账单，避免重复生成"); return; }
        long[] shareArr = new long[shares.size()];
        int payerIdx = 0;
        for (int i = 0; i < shares.size(); i++) {
            shareArr[i] = parseLongSafe(shares.get(i).get("share_cents"));
            if (shares.get(i).get("person").equals(m.get("payer"))) payerIdx = i;
        }
        int meIdx = payerIdx;
        for (int i = 0; i < shares.size(); i++) {
            if (shares.get(i).get("person").contains("我")) { meIdx = i; break; }
        }
        DbHelper.Tx own = new DbHelper.Tx();
        own.source = DbHelper.SRC_MANUAL;
        own.amountCents = shareArr[meIdx];
        own.direction = DbHelper.DIR_OUT;
        own.title = m.get("name") + "（AA我的份额）";
        own.ts = System.currentTimeMillis();
        own.category = m.get("category") == null || m.get("category").isEmpty()
                ? "三餐-聚餐" : m.get("category");
        own.note = "AA分账生成";
        own.bookId = currentBookId() == 0 ? 1 : currentBookId();
        own.txType = "支出";
        insertTxFull(own);
        long receivable = meIdx == payerIdx
                ? FeatureLogic.receivable(total, payerIdx, shareArr) : 0;
        if (receivable > 0) {
            DbHelper.Tx recv = new DbHelper.Tx();
            recv.source = DbHelper.SRC_MANUAL;
            recv.amountCents = receivable;
            recv.direction = DbHelper.DIR_IN;
            recv.title = m.get("name") + "（AA应收）";
            recv.ts = System.currentTimeMillis();
            recv.category = "转账收款";
            recv.note = "AA分账他人应付，结算后确认";
            recv.bookId = own.bookId;
            recv.txType = "收入";
            recv.flags = 1; // 不计入收支，避免虚增收入
            insertTxFull(recv);
        }
        db.setSetting(genKey, "1");
        toast("已生成关联账单");
        refreshOverview();
    });
    box.addView(gen);
    Button share = secondaryButton("分享分账文本");
    share.setOnClickListener(v -> shareText("AA分账", shareText.toString().trim()));
    LinearLayout.LayoutParams shareLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    shareLp.topMargin = dp(DesignTokens.CARD_GAP_DP);
    share.setLayoutParams(shareLp);
    box.addView(share);
    Button del = dangerButton("删除分账单");
    del.setOnClickListener(v -> confirm("删除分账单", "已生成的账单保留。确定？", () -> {
        db.rawDb().delete("split_shares", "split_id=?",
                new String[]{String.valueOf(id)});
        db.deleteRow("splits", id);
        showSplitsPage();
    }));
    LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    delLp.topMargin = dp(DesignTokens.CARD_GAP_DP);
    del.setLayoutParams(delLp);
    box.addView(del);
    showOverlay("分账详情", scrollBox(box));
}


// ---- 信用卡 ----
private void showCreditCardsPage() {
    LinearLayout box = new LinearLayout(this);
    long now = System.currentTimeMillis();
    List<Map<String,String>> cards = db.queryRows("credit_cards", null, null, "id ASC");
    long totalUsed = 0, totalLimit = 0, nextRepay = 0;
    for (Map<String,String> m : cards) {
        totalUsed += parseLongSafe(m.get("used_cents"));
        totalLimit += parseLongSafe(m.get("limit_cents"));
        if (parseLongSafe(m.get("used_cents")) > 0) {
            long r = FeatureLogic.nextDayOfMonth(
                    (int) parseLongSafe(m.get("repay_day")), now);
            if (nextRepay == 0 || r < nextRepay) nextRepay = r;
        }
    }
    String sumSub = cards.isEmpty() ? "额度、账单日、还款提醒都在这里"
            : "可用 " + money(Math.max(0, totalLimit - totalUsed))
                    + " / 额度 " + money(totalLimit)
                    + (nextRepay > 0 ? " · 下次还款 " + fmtDay(nextRepay) : " · 暂无待还");
    box.addView(summaryCard("待还总额", money(totalUsed), sumSub,
            totalUsed > 0 ? C_EXPENSE : C_INK));
    if (cards.isEmpty()) {
        box.addView(emptyCard(IconView.CARD, menuColorFor("信用卡"),
                "还没有信用卡",
                "添加后能记刷卡和还款，还款日前会在首页待办里提醒。",
                "添加信用卡", this::showCreditCardEditor));
    } else {
        LinearLayout list = card();
        for (int i = 0; i < cards.size(); i++) {
            Map<String,String> m = cards.get(i);
            long limit = parseLongSafe(m.get("limit_cents"));
            long used = parseLongSafe(m.get("used_cents"));
            long repay = FeatureLogic.nextDayOfMonth(
                    (int) parseLongSafe(m.get("repay_day")), now);
            if (i > 0) list.addView(insetDivider());
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.addView(listRow(IconView.CARD, menuColorFor("信用卡"),
                    m.get("name"),
                    "可用 " + money(FeatureLogic.creditAvailable(limit, used))
                            + " · 还款日 " + fmtDay(repay)
                            + (used > 0 ? "（" + FeatureLogic.daysUntil(repay, now) + " 天后）" : ""),
                    "待还 " + money(used),
                    used > 0 ? C_EXPENSE : C_MUTED, true,
                    () -> showCreditCardActions(m)));
            LinearLayout meta = new LinearLayout(this);
            meta.setOrientation(LinearLayout.HORIZONTAL);
            meta.setGravity(Gravity.CENTER_VERTICAL);
            meta.setPadding(dp(DesignTokens.ICON_CIRCLE_DP + 12), 0, 0, dp(8));
            meta.addView(bar(limit > 0 ? (double) used / limit : 0,
                    FeatureLogic.creditUtilization(limit, used) > 80
                            ? C_EXPENSE : C_PRIMARY_TEXT),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            meta.addView(badge("已用 " + String.format(Locale.CHINA, "%.0f%%",
                    FeatureLogic.creditUtilization(limit, used)),
                    FeatureLogic.creditUtilization(limit, used) > 80
                            ? C_EXPENSE : C_PRIMARY_TEXT));
            item.addView(meta);
            list.addView(item);
        }
        box.addView(list);
    }
    showOverlay("信用卡", scrollBox(box), IconView.PLUS, "添加信用卡",
            this::showCreditCardEditor);
}

private void showCreditCardActions(Map<String,String> m) {
    long id = parseLongSafe(m.get("id"));
    long used = parseLongSafe(m.get("used_cents"));
    List<String> items = new ArrayList<>();
    items.add("记一笔刷卡");
    items.add("还款");
    items.add("删除");
    pickFromList(m.get("name"), items, pick -> {
        if (pick.equals("记一笔刷卡")) {
            promptText("刷卡金额（元）", "如 128", "", true, val -> {
                long cents = parseCents(val);
                if (cents <= 0) { toast("金额不对"); return; }
                android.content.ContentValues vals = new android.content.ContentValues();
                vals.put("used_cents", used + cents);
                db.updateRow("credit_cards", vals, id);
                DbHelper.Tx t = new DbHelper.Tx();
                t.source = DbHelper.SRC_BANK;
                t.amountCents = cents;
                t.direction = DbHelper.DIR_OUT;
                t.title = m.get("name") + "刷卡";
                t.ts = System.currentTimeMillis();
                t.category = "其它";
                t.note = "信用卡刷卡，待还款";
                t.bookId = currentBookId() == 0 ? 1 : currentBookId();
                t.accountId = parseLongSafe(m.get("account_id"));
                t.txType = "支出";
                insertTxFull(t);
                toast("已记刷卡");
                showCreditCardsPage();
            });
        } else if (pick.equals("还款")) {
            promptText("还款金额（元）", "待还 " + money(used),
                    String.format(Locale.CHINA, "%.2f", used / 100.0), true, val -> {
                        long cents = parseCents(val);
                        if (cents <= 0) { toast("金额不对"); return; }
                        android.content.ContentValues vals = new android.content.ContentValues();
                        vals.put("used_cents", Math.max(0, used - cents));
                        db.updateRow("credit_cards", vals, id);
                        DbHelper.Tx t = new DbHelper.Tx();
                        t.source = DbHelper.SRC_BANK;
                        t.amountCents = cents;
                        t.direction = DbHelper.DIR_OUT;
                        t.title = m.get("name") + "还款";
                        t.ts = System.currentTimeMillis();
                        t.category = "内部转账";
                        t.note = "信用卡还款，不计收支";
                        t.bookId = currentBookId() == 0 ? 1 : currentBookId();
                        t.accountId = parseLongSafe(m.get("account_id"));
                        t.txType = "信用卡还款";
                        insertTxFull(t);
                        toast("已记录还款");
                        showCreditCardsPage();
                    });
        } else {
            confirm("删除信用卡", "账单保留。确定？", () -> {
                db.deleteRow("credit_cards", id);
                showCreditCardsPage();
            });
        }
    });
}

private void showCreditCardEditor() {
    LinearLayout rows = new LinearLayout(this);
    rows.setOrientation(LinearLayout.VERTICAL);
    EditText etName = input("如 工商银行信用卡", "");
    rows.addView(formRow("卡片名称", etName));
    EditText etLimit = input("额度（元）", "");
    etLimit.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
    rows.addView(formRow("额度", etLimit));
    EditText etUsed = input("当前已用/待还（元）", "0");
    etUsed.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
    rows.addView(formRow("已用金额", etUsed));
    EditText etBill = input("每月几号，如 5", "");
    etBill.setInputType(InputType.TYPE_CLASS_NUMBER);
    rows.addView(formRow("账单日", etBill));
    EditText etRepay = input("每月几号，如 25", "");
    etRepay.setInputType(InputType.TYPE_CLASS_NUMBER);
    rows.addView(formRow("还款日", etRepay));
    new AlertDialog.Builder(this).setTitle("添加信用卡").setView(formScroll(rows))
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", (d, w) -> {
                String name = etName.getText().toString().trim();
                long limit = parseCents(etLimit.getText().toString());
                if (name.isEmpty() || limit <= 0) { toast("名称和额度要填对"); return; }
                int billDay = UsabilityLogic.parseDayOfMonth(etBill.getText().toString());
                int repayDay = UsabilityLogic.parseDayOfMonth(etRepay.getText().toString());
                if (billDay < 0 || repayDay < 0) { toast("账单日/还款日填 1-31 的日期"); return; }
                if (billDay == 0) billDay = 1;
                if (repayDay == 0) repayDay = 10;
                android.content.ContentValues vals = new android.content.ContentValues();
                vals.put("name", name);
                vals.put("limit_cents", limit);
                vals.put("used_cents", Math.max(0, parseCents(etUsed.getText().toString())));
                vals.put("bill_day", Math.max(1, Math.min(31, billDay)));
                vals.put("repay_day", Math.max(1, Math.min(31, repayDay)));
                vals.put("account_id", 0);
                vals.put("created_ts", System.currentTimeMillis());
                db.insertRow("credit_cards", vals);
                toast("信用卡已添加");
                showCreditCardsPage();
            }).show();
}


// ---- 净资产与现金流预测（资产页顶部） ----
private View buildNetWorthCard() {
    Map<Long, Long> balances = accountBalances();
    long assets = 0;
    for (long v : balances.values()) if (v > 0) assets += v;
    long debt = creditDebtTotal();
    for (long v : balances.values()) if (v < 0) debt += -v;
    long net = assets - debt;
    LinearLayout c = card();
    TextView label = text("净资产", DesignTokens.SUB_TEXT_SP, C_MUTED, false);
    label.setGravity(Gravity.CENTER);
    c.addView(label);
    TextView big = text(money(net), DesignTokens.SUMMARY_AMOUNT_SP,
            net < 0 ? C_EXPENSE : C_INK, true);
    big.setGravity(Gravity.CENTER);
    big.setSingleLine(true);
    big.setEllipsize(TextUtils.TruncateAt.END);
    big.setPadding(0, dp(2), 0, dp(8));
    c.addView(big);
    // Composition: one stacked bar, assets vs debt, legend below.
    long total = assets + debt;
    LinearLayout stack = new LinearLayout(this);
    stack.setOrientation(LinearLayout.HORIZONTAL);
    stack.setBackground(rounded(C_TRACK, 0, DesignTokens.RADIUS_PILL_DP));
    View assetPart = new View(this);
    assetPart.setBackground(rounded(C_INCOME, 0, DesignTokens.RADIUS_PILL_DP));
    stack.addView(assetPart, new LinearLayout.LayoutParams(0, dp(8),
            (float) Math.max(total > 0 ? (double) assets / total : 1, 0.001)));
    View debtPart = new View(this);
    debtPart.setBackground(rounded(C_EXPENSE, 0, DesignTokens.RADIUS_PILL_DP));
    stack.addView(debtPart, new LinearLayout.LayoutParams(0, dp(8),
            (float) Math.max(total > 0 ? (double) debt / total : 0, 0.001)));
    c.addView(stack, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(8)));
    LinearLayout legend = new LinearLayout(this);
    legend.setOrientation(LinearLayout.HORIZONTAL);
    legend.setPadding(0, dp(8), 0, dp(4));
    legend.addView(text("资产 " + money(assets), DesignTokens.SUB_TEXT_SP, C_MUTED, false),
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    TextView debtTv = text("负债 " + money(debt)
            + (creditDebtTotal() > 0 ? "（含信用卡待还）" : ""),
            DesignTokens.SUB_TEXT_SP, C_MUTED, false);
    debtTv.setGravity(Gravity.END);
    legend.addView(debtTv);
    c.addView(legend);
    // 6-month trend: net worth at each month end, reconstructed from txs.
    List<DbHelper.Tx> all = db.list(null, 10000);
    String[] labels = new String[6];
    double[] values = new double[6];
    long initialSum = 0;
    for (Map<String,String> a : db.queryRows("accounts", null, null, "id ASC")) {
        initialSum += parseLongSafe(a.get("initial_cents"));
    }
    for (int i = 0; i < 6; i++) {
        long end = monthStartOffset(i - 4); // end of month (i-5)
        Calendar mc = Calendar.getInstance();
        mc.setTimeInMillis(monthStartOffset(i - 5));
        labels[i] = (mc.get(Calendar.MONTH) + 1) + "月";
        long bal = initialSum;
        for (DbHelper.Tx t : all) {
            if (t.ts >= end || t.accountId == 0 || !counted(t)) continue;
            bal += DbHelper.DIR_IN.equals(t.direction) ? t.amountCents : -t.amountCents;
        }
        values[i] = (bal - creditDebtTotal()) / 100.0;
    }
    TextView trendLabel = text("近 6 个月", DesignTokens.SUB_TEXT_SP, C_MUTED, false);
    trendLabel.setPadding(0, dp(8), 0, 0);
    c.addView(trendLabel);
    Charts.LineChartView trend = new Charts.LineChartView(this);
    trend.setData(labels, values, C_PRIMARY_TEXT, C_MUTED, C_BORDER);
    c.addView(trend, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(150)));
    return c;
}

private View buildForecastCard() {
    long now = System.currentTimeMillis();
    long balSum = 0;
    for (long v : accountBalances().values()) balSum += v;
    final long balance = balSum;
    LinearLayout c = card();
    LinearLayout head = new LinearLayout(this);
    head.setOrientation(LinearLayout.HORIZONTAL);
    head.setGravity(Gravity.CENTER_VERTICAL);
    head.addView(text("现金流预测", DesignTokens.CARD_TITLE_SP, C_INK, true),
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    c.addView(head);
    final int[] days = {"1".equals(setting("forecast_days", "30")) ? 90 : 30};
    final LinearLayout body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    Runnable render = new Runnable() {
        @Override public void run() {
            body.removeAllViews();
            body.addView(pillSegment(new String[]{"30天", "90天"},
                    days[0] == 90 ? 1 : 0, 72, idx -> {
                        days[0] = idx == 1 ? 90 : 30;
                        setSetting("forecast_days", idx == 1 ? "1" : "0");
                        run();
                    }));
            List<FeatureLogic.FlowEvent> events =
                    futureFlowEvents(now, now + days[0] * 86400000L);
            long[] daily = FeatureLogic.forecastDaily(balance, events, now, days[0]);
            String[] labels = new String[days[0]];
            double[] values = new double[days[0]];
            for (int i = 0; i < days[0]; i++) {
                Calendar cc = Calendar.getInstance();
                cc.setTimeInMillis(now + i * 86400000L);
                labels[i] = (cc.get(Calendar.MONTH) + 1) + "-" + cc.get(Calendar.DAY_OF_MONTH);
                values[i] = daily[i] / 100.0;
            }
            long min = FeatureLogic.forecastMin(daily);
            int minDay = FeatureLogic.forecastMinDay(daily);
            TextView summary = text("现在 " + money(balance)
                    + " · 最低 " + money(min) + "（" + labels[minDay] + "）"
                    + (min < 0 ? "，那天会透支" : ""),
                    DesignTokens.SUB_TEXT_SP, min < 0 ? C_EXPENSE : C_MUTED, false);
            summary.setPadding(0, dp(4), 0, 0);
            body.addView(summary);
            Charts.LineChartView chart = new Charts.LineChartView(MainActivity.this);
            chart.setData(labels, values, C_PRIMARY_TEXT, C_MUTED, C_BORDER);
            chart.setHighlightMin(C_EXPENSE);
            body.addView(chart, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(170)));
            body.addView(text("按周期、分期、订阅和信用卡还款推算，红点是最低点，不含日常随机消费。",
                    DesignTokens.SUB_TEXT_SP, C_MUTED, false));
        }
    };
    c.addView(body);
    render.run();
    return c;
}


// ---- 月度洞察（报表页） ----
private View buildInsightsCard(List<DbHelper.Tx> rows, List<DbHelper.Tx> prevRows,
long start, long end) {
LinearLayout c = reportCard();
c.addView(reportTitle("月度洞察"));
long[] s = sums(rows);
// Category month-over-month top mover
Map<String,Long> cat = new LinkedHashMap<>();
Map<String,Long> prevCat = new LinkedHashMap<>();
Map<String,Integer> merchantCount = new LinkedHashMap<>();
Map<String,Long> merchantAmt = new LinkedHashMap<>();
DbHelper.Tx biggest = null;
java.util.Set<Long> spendDays = new java.util.HashSet<>();
long foodOut = 0;
for (DbHelper.Tx t: rows) {
if (!counted(t)) continue;
if (DbHelper.DIR_OUT.equals(t.direction)) {
String top = CategoryLogic.aggregateKey(
t.category == null || t.category.isEmpty()? "其他": t.category);
cat.put(top, (cat.containsKey(top)? cat.get(top): 0L) + t.amountCents);
if (top.contains("三餐") || top.contains("餐饮") || top.contains("零食")) {
foodOut += t.amountCents;
}
if (biggest == null || t.amountCents > biggest.amountCents) biggest = t;
spendDays.add(startOfDay(t.ts));
String title = t.title == null? "": t.title.trim();
if (!title.isEmpty() &&!UiLogic.isPending(title)) {
merchantCount.put(title, (merchantCount.containsKey(title)
? merchantCount.get(title): 0) + 1);
merchantAmt.put(title, (merchantAmt.containsKey(title)
? merchantAmt.get(title): 0L) + t.amountCents);
}
}
}
for (DbHelper.Tx t: prevRows) {
if (!counted(t) ||!DbHelper.DIR_OUT.equals(t.direction)) continue;
String top = CategoryLogic.aggregateKey(
t.category == null || t.category.isEmpty()? "其他": t.category);
prevCat.put(top, (prevCat.containsKey(top)? prevCat.get(top): 0L) + t.amountCents);
}
String topUp = null, topDown = null;
long maxUp = 0, maxDown = 0;
java.util.Set<String> allCats = new java.util.HashSet<>();
allCats.addAll(cat.keySet()); allCats.addAll(prevCat.keySet());
for (String k: allCats) {
long diff = (cat.containsKey(k)? cat.get(k): 0L)
- (prevCat.containsKey(k)? prevCat.get(k): 0L);
if (diff > maxUp) { maxUp = diff; topUp = k;}
if (diff < maxDown) { maxDown = diff; topDown = k;}
}
String topMerchant = null;
int topMerchantN = 0;
for (Map.Entry<String,Integer> e: merchantCount.entrySet()) {
if (e.getValue() > topMerchantN) { topMerchantN = e.getValue(); topMerchant = e.getKey();}
}
long effEnd = Math.min(end, System.currentTimeMillis());
long daysInPeriod = Math.max(1, (effEnd - start) / 86400000L + 1);
long zeroDays = Math.max(0, daysInPeriod - spendDays.size());
Calendar mc = Calendar.getInstance();
mc.setTimeInMillis(start);
long budget = budgetFor(mc, currentBookId());
double budgetRatio = budget > 0? (double) budgetSpent(rows) / budget: 0;
double savingsRate = s[1] > 0? (double) (s[1] - s[0]) / s[1]: 0;
long assets = 0;
for (long v: accountBalances().values()) if (v > 0) assets += v;
double debtRatio = assets > 0? (double) creditDebtTotal() / assets: 0;
// Recording streak: consecutive days with any tx ending today/yesterday
java.util.Set<Long> recordDays = new java.util.HashSet<>();
for (DbHelper.Tx t: db.list(null, 10000)) recordDays.add(startOfDay(t.ts));
int streak = 0;
long cursor = startOfDay(System.currentTimeMillis());
if (!recordDays.contains(cursor)) cursor -= 86400000L;
while (recordDays.contains(cursor)) { streak++; cursor -= 86400000L;}
int score = FeatureLogic.healthScore(savingsRate, budgetRatio, debtRatio, streak);
double[] parts = FeatureLogic.healthParts(savingsRate, budgetRatio, debtRatio, streak);

// v25: one plain conclusion first, gauge + four thin bars, data after.
String conclusion = score >= 80 ? "这个月状态不错，继续保持。"
        : score >= 60 ? "整体稳得住，有一两处可以收一收。"
        : "这个月花得有点紧，先盯住大头。";
if (topUp != null && maxUp > 0) {
    conclusion += "「" + topUp + "」比上月多花了 " + money(maxUp) + "。";
}
TextView concl = text(conclusion, DesignTokens.BODY_SP, C_INK, false);
concl.setPadding(0, 0, 0, dp(12));
c.addView(concl);
LinearLayout gaugeRow = new LinearLayout(this);
gaugeRow.setOrientation(LinearLayout.HORIZONTAL);
gaugeRow.setGravity(Gravity.CENTER_VERTICAL);
Charts.GaugeView gauge = new Charts.GaugeView(this);
gauge.setScore(score, FeatureLogic.healthLabel(score),
        score >= 70 ? C_INCOME : score >= 50 ? C_WARN : C_EXPENSE,
        C_TRACK, C_INK, C_MUTED);
gaugeRow.addView(gauge, new LinearLayout.LayoutParams(
        dp(DesignTokens.GAUGE_DP), dp(DesignTokens.GAUGE_DP)));
LinearLayout bars = new LinearLayout(this);
bars.setOrientation(LinearLayout.VERTICAL);
bars.setPadding(dp(16), 0, 0, 0);
String[] partNames = {"储蓄", "预算", "负债", "记录"};
double[] partMax = {40, 30, 15, 15};
for (int i = 0; i < 4; i++) {
    LinearLayout line = new LinearLayout(this);
    line.setOrientation(LinearLayout.HORIZONTAL);
    line.setGravity(Gravity.CENTER_VERTICAL);
    line.setPadding(0, dp(3), 0, dp(3));
    line.addView(text(partNames[i], DesignTokens.SUB_TEXT_SP, C_MUTED, false),
            new LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.WRAP_CONTENT));
    line.addView(bar(parts[i] / partMax[i],
            parts[i] / partMax[i] >= 0.7 ? C_INCOME
                    : parts[i] / partMax[i] >= 0.4 ? C_WARN : C_EXPENSE),
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    TextView pv = text(Math.round(parts[i]) + "/" + (int) partMax[i],
            DesignTokens.SUB_TEXT_SP, C_MUTED, false);
    pv.setGravity(Gravity.END);
    LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
            dp(44), ViewGroup.LayoutParams.WRAP_CONTENT);
    pvLp.leftMargin = dp(8);
    line.addView(pv, pvLp);
    bars.addView(line);
}
gaugeRow.addView(bars, new LinearLayout.LayoutParams(
        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
c.addView(gaugeRow);

StringBuilder sb = new StringBuilder();
if (topDown != null) sb.append("降得最多：").append(topDown)
        .append(" ").append(money(maxDown)).append("\n");
if (biggest != null) sb.append("最高单笔：").append(biggest.title)
        .append(" ").append(money(biggest.amountCents)).append("\n");
if (topMerchant != null) sb.append("高频商户：").append(topMerchant)
        .append(" ×").append(topMerchantN)
        .append("，共 ").append(money(merchantAmt.get(topMerchant))).append("\n");
sb.append("消费 ").append(spendDays.size()).append(" 天 · 零支出 ")
        .append(zeroDays).append(" 天");
if (s[0] > 0) sb.append(" · 餐饮占比 ")
        .append(String.format(Locale.CHINA, "%.0f%%", foodOut * 100.0 / s[0]));
if (budget > 0) sb.append("\n预算执行率 ")
        .append(String.format(Locale.CHINA, "%.0f%%", budgetRatio * 100));
sb.append(" · 储蓄率 ").append(String.format(Locale.CHINA, "%.0f%%", savingsRate * 100))
        .append(" · 连续记录 ").append(streak).append(" 天");
TextView body = text(sb.toString(), DesignTokens.BODY_SP, C_INK, false);
body.setLineSpacing(0, DesignTokens.LINE_HEIGHT);
body.setPadding(0, dp(12), 0, dp(4));
c.addView(body);
c.addView(text("健康分：储蓄 40 + 预算 30 + 负债 15 + 连续记录 15，满分 100。",
        DesignTokens.SUB_TEXT_SP, C_MUTED, false));
return c;
}

    private void showSettingsPage() {
        LinearLayout box = new LinearLayout(this);
        box.addView(sectionTitle("主题（全部解锁）"));
        List<String> themes = new ArrayList<>();
        for (String t : DesignTokens.THEME_NAMES) themes.add(t);
        int curTheme = 0;
        try { curTheme = Integer.parseInt(getSharedPreferences("billagg_ui", MODE_PRIVATE)
                .getString("theme_index", "0")); } catch (Exception ignored) { }
        box.addView(menuRow("当前主题", themes.get(Math.min(curTheme, themes.size() - 1)), () ->
                pickFromList("选择主题", themes, pick -> {
                    int idx = themes.indexOf(pick);
                    getSharedPreferences("billagg_ui", MODE_PRIVATE).edit()
                            .putString("theme_index", String.valueOf(idx)).apply();
                    toast("主题已切换，重启生效");
                    recreate();
                })));
        box.addView(toggleRow("自动跟随夜间模式", "theme_auto_night", true));
        box.addView(sectionTitle("首页壁纸"));
        String wpMode = WallpaperLogic.normalizeMode(setting("wallpaper_mode", WallpaperLogic.MODE_DAILY));
        String wpInfo = WallpaperLogic.modeLabel(wpMode);
        String wpDate = setting("wallpaper_date", "");
        String wpSrc = setting("wallpaper_source", "");
        if (!wpDate.isEmpty()) wpInfo += " · " + wpDate;
        if (!wpSrc.isEmpty()) wpInfo += " · " + wpSrc;
        box.addView(menuRow("壁纸模式", wpInfo, () -> {
            List<String> items = new ArrayList<>();
            items.add("每日随机（每天自动换一张）");
            items.add("自定义图片");
            items.add("内置封面");
            pickFromList("首页壁纸", items, pick -> {
                if (pick.startsWith("自定义")) { pickWallpaperImage(); return; }
                setSetting("wallpaper_mode", pick.startsWith("内置")
                        ? WallpaperLogic.MODE_BUILTIN : WallpaperLogic.MODE_DAILY);
                toast("壁纸模式：" + pick);
                closeOverlay(); showTab(0);
            });
        }));
        box.addView(menuRow("立即换一张", "联网随机取一张新壁纸（失败保留当前）", () -> {
            setSetting("wallpaper_mode", WallpaperLogic.MODE_DAILY);
            toast("正在换壁纸…");
            maybeFetchWallpaper(true);
            closeOverlay(); showTab(0);
        }));
        box.addView(menuRow("自定义图片", "从相册选一张作首页封面", this::pickWallpaperImage));
        box.addView(menuRow("恢复内置封面", "程序化风景封面，点此换一张", () -> {
            int seed = 1;
            try { seed = Integer.parseInt(setting("cover_seed", "1")); } catch (Exception ignored) { }
            setSetting("cover_seed", String.valueOf(seed + 1));
            setSetting("wallpaper_mode", WallpaperLogic.MODE_BUILTIN);
            toast("已恢复内置封面");
            closeOverlay(); showTab(0);
        }));
        box.addView(menuRow("桌面小部件", "长按桌面添加「聚合账单」小部件，显示本月收支", () -> {
            updateWidgetPrefs();
            toast("小部件数据已刷新；长按桌面空白处添加小部件");
        }));
        box.addView(sectionTitle("记账页"));
        box.addView(menuRow("分类管理（自定义）", "添加一级/二级分类、排序、改名", () -> {
            showTxDialog(null);
            if (lastEntryState != null) renderCategoryManage(lastEntryState);
        }));
        box.addView(menuRow("记账键盘", "工具条胶囊显隐：账本/今天/报销/图片/标记等", () -> {
            showTxDialog(null);
            if (lastEntryState != null) renderKeyboardSettings(lastEntryState);
        }));
        box.addView(sectionTitle("自动记账"));
        box.addView(menuRow("自动记账状态", "通知监听 / 无障碍识别 / 电池白名单", () -> { closeOverlay(); showTab(2); }));
        box.addView(menuRow("截图记账", "选一张支付截图附到新账单，手动确认金额", () ->
                pickImage(path -> {
                    pendingImagePath = path;
                    closeOverlay();
                    showTxDialog(null);
                    toast("截图已附上，请确认金额后保存（不冒称 AI 识别）");
                })));
        box.addView(toggleRow("账单图片", "bill_image", true));
        box.addView(toggleRow("自动提取备注", "auto_note", true));
        box.addView(menuRow("重复账单检测", setting("dup_mode", "ask").equals("skip") ? "自动跳过" : "弹窗确认", () -> {
            List<String> items = new ArrayList<>();
            items.add("弹窗确认"); items.add("自动跳过");
            pickFromList("重复账单检测", items, pick -> {
                setSetting("dup_mode", pick.contains("跳过") ? "skip" : "ask");
                showSettingsPage();
            });
        }));
        box.addView(menuRow("日志信息", "通知日志与无障碍诊断日志", () -> { closeOverlay(); showTab(2); }));
        box.addView(sectionTitle("货币"));
        box.addView(toggleRow("多币种", "multi_currency", false));
        box.addView(menuRow("默认货币", setting("default_currency", "CNY 人民币"), () -> {
            List<String> items = new ArrayList<>();
            for (String s : new String[]{"CNY 人民币","USD 美元","EUR 欧元","JPY 日元","HKD 港币"}) items.add(s);
            pickFromList("默认货币", items, pick -> { setSetting("default_currency", pick); showSettingsPage(); });
        }));
        box.addView(toggleRow("显示货币符号", "show_currency_symbol", true));
        box.addView(sectionTitle("记账与显示"));
        box.addView(toggleRow("金额千分位", "thousands", true));
        box.addView(toggleRow("按键震动", "key_haptic", true));
        box.addView(toggleRow("首页预算模块", "home_budget_module", true));
        box.addView(toggleRow("首页本周/最近汇总", "home_week_module", true));
        box.addView(toggleRow("展开二级分类", "expand_subcategory", true));
        box.addView(toggleRow("列表显示资产名称", "list_show_account", false));
        box.addView(toggleRow("统计分类环比", "stat_mom", true));
        box.addView(menuRow("金额颜色", setting("amount_color", "红支出绿收入"), () -> {
            List<String> items = new ArrayList<>();
            items.add("红支出绿收入"); items.add("绿支出红收入");
            pickFromList("金额颜色", items, pick -> {
                setSetting("amount_color", pick);
                getSharedPreferences("billagg_ui", MODE_PRIVATE).edit()
                        .putBoolean("amount_color_swap", pick.startsWith("绿支出")).apply();
                recreate();
            });
        }));
        box.addView(menuRow("标签管理", "多标签，记账时可填", this::showTagsPage));
        box.addView(sectionTitle("数据"));
        box.addView(menuRow("账单导出（CSV）", "导出全部账单为 CSV 并分享", this::exportCsv));
        box.addView(menuRow("备份（JSON）", "账单+账本+账户+计划完整备份", this::exportBackup));
        box.addView(menuRow("恢复备份", "选择 JSON 备份文件恢复", () -> {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.setType("*/*");
            it.addCategory(Intent.CATEGORY_OPENABLE);
            try { startActivityForResult(it, REQ_IMPORT_BACKUP); }
            catch (Exception e) { toast("打不开文件选择器"); }
        }));
        box.addView(menuRow("卡片备份", "把备份文件存到 App 目录", () -> {
            try {
                File f = new File(getExternalFilesDir(null), "billagg-backup.json");
                FileOutputStream fos = new FileOutputStream(f);
                fos.write(buildBackupJson().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                fos.close();
                toast("已备份到 " + f.getAbsolutePath());
            } catch (Exception e) { toast("备份失败：" + e.getMessage()); }
        }));
        box.addView(menuRow("清除账单", "删除全部账单（二次确认）", () ->
                confirm("清除账单", "全部账单将被删除，账本/账户保留。确定？", () ->
                        confirm("再次确认", "真的删除全部账单？此操作不可恢复。", () -> {
                            db.rawDb().delete("txs", null, null);
                            toast("账单已清除");
                            refreshOverview(); refreshDetail();
                        }))));
        box.addView(sectionTitle("实验室"));
        box.addView(toggleRow("实验：日历热力", "lab_heat", true));
        box.addView(toggleRow("实验：报表环形图旋转", "lab_donut_rotate", true));
        box.addView(toggleRow("实验：图表动画", "lab_chart_anim", true));
        box.addView(sectionTitle("安全与启动"));
        box.addView(menuRow("密码保护", setting("pin_hash", "").isEmpty() ? "未设置 PIN" : "已设置 PIN（点此修改/关闭）",
                this::showPinDialog));
        box.addView(menuRow("语言设置", "简体中文（当前唯一语言）", () ->
                toast("当前只有简体中文")));
        box.addView(toggleRow("秒开模式（启动直达记一笔）", "quick_open", false));
        box.addView(sectionTitle("关于"));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        logo.setContentDescription("聚合账单标志：绿蓝橙三弧环抱一本账");
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(72), dp(72));
        logoLp.bottomMargin = dp(8);
        logo.setLayoutParams(logoLp);
        box.addView(logo);
        box.addView(text("聚合账单 v37\n微信 · 支付宝 · 饭卡自动记账 + 完整记账功能\n标志「三弧抱账」：绿（微信）蓝（支付宝）橙（饭卡）三弧环抱一本账，Kumu 选定，先信达、后雅。\n数据只存本机，不上传。全部功能免费，无 VIP 付费墙。",
                14, C_MUTED, false));
        box.addView(menuRow("第三方许可", "离线 OCR 组件与许可证（MIT / Apache-2.0）",
                this::showLicensesPage));
        showOverlay("设置 · 关于", scrollBox(box));
    }
    /** v33: third-party attribution (only MIT/Apache components). */
    private void showLicensesPage() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(text("离线 OCR 只用了 MIT / Apache-2.0 组件；"
                + "GPL 项目只借鉴思路、未复制代码；闭源与付费组件未使用。\n\n"
                + "· ONNX Runtime 1.17.3 — Microsoft，MIT License\n"
                + "· PP-OCRv4 移动模型（检测/识别）— PaddleOCR（百度），Apache-2.0；"
                + "ONNX 转换由 RapidOCR（RapidAI）发布，Apache-2.0，未修改使用\n"
                + "· 识别流水线（预处理/文本框提取/CTC 解码）为本软件自写\n\n"
                + "许可证全文随软件打包在 assets/licenses/，下面可直接查看。",
                14, C_INK, false));
        String[][] files = {
                {"ONNX Runtime（MIT）", "licenses/onnxruntime-MIT.txt"},
                {"PaddleOCR（Apache-2.0）", "licenses/paddleocr-Apache-2.0.txt"},
                {"RapidOCR（Apache-2.0）", "licenses/rapidocr-Apache-2.0.txt"},
        };
        for (String[] f : files) {
            final String path = f[1];
            box.addView(menuRow(f[0], "查看许可证全文", () -> {
                try {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(
                            getAssets().open(path), java.nio.charset.StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line).append('\n');
                    }
                    LinearLayout b2 = new LinearLayout(this);
                    b2.setOrientation(LinearLayout.VERTICAL);
                    TextView tv = text(sb.toString(), 12, C_MUTED, false);
                    tv.setTextIsSelectable(true);
                    b2.addView(tv);
                    showOverlay("许可证", scrollBox(b2));
                } catch (Exception e) {
                    toast("许可证文件读不出来");
                }
            }));
        }
        showOverlay("第三方许可", scrollBox(box));
    }

    private void showTagsPage() {
        LinearLayout box = new LinearLayout(this);
        box.addView(sectionTitle("标签"));
        for (Map<String,String> t : db.queryRows("tags", null, null, "id ASC")) {
            LinearLayout c = card();
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(text("#" + t.get("name"), 16, C_INK, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            final long id = parseLongSafe(t.get("id"));
            Button del = dangerButton("删除");
            del.setOnClickListener(v -> { db.deleteRow("tags", id); showTagsPage(); });
            row.addView(del);
            c.addView(row);
            box.addView(c);
        }
        Button add = primaryButton("+ 新增标签");
        add.setOnClickListener(v -> promptText("新增标签", "如 出差、聚餐", "", false, name -> {
            if (name.isEmpty()) return;
            android.content.ContentValues vals = new android.content.ContentValues();
            vals.put("name", name);
            db.rawDb().insertWithOnConflict("tags", null, vals,
                    android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE);
            showTagsPage();
        }));
        box.addView(add);
        showOverlay("标签管理", scrollBox(box));
    }
    private void showPinDialog() {
        List<String> items = new ArrayList<>();
        items.add("设置/修改 PIN"); items.add("关闭密码保护");
        pickFromList("密码保护", items, pick -> {
            if (pick.contains("关闭")) {
                setSetting("pin_hash", "");
                toast("密码保护已关闭");
                showSettingsPage();
            } else {
                promptText("设置 PIN（4-6 位数字）", "PIN", "", true, pin -> {
                    if (pin.length() < 4 || pin.length() > 6) { toast("PIN 要 4-6 位"); return; }
                    setSetting("pin_hash", sha256(pin));
                    toast("PIN 已设置，下次打开 App 生效");
                    showSettingsPage();
                });
            }
        });
    }
    private String sha256(String s) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(("billagg:" + s).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : dig) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }
    private void checkPinLock() {
        String hash = setting("pin_hash", "");
        if (hash.isEmpty()) return;
        EditText et = input("输入 PIN", "");
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        box.addView(et);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("密码保护").setView(box).setCancelable(false)
                .setPositiveButton("解锁", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    if (sha256(et.getText().toString().trim()).equals(hash)) dialog.dismiss();
                    else toast("PIN 不对");
                }));
        dialog.show();
    }
    private void exportCsv() {
        StringBuilder sb = new StringBuilder("时间,类型,方向,金额,分类,标题,来源,账本,账户,标签,备注\n");
        for (DbHelper.Tx t : db.list(null, 10000)) {
            sb.append(DF_FULL.format(new Date(t.ts))).append(',')
              .append(csv(t.txType)).append(',').append(csv(t.direction)).append(',')
              .append(String.format(Locale.CHINA, "%.2f", t.amountCents / 100.0)).append(',')
              .append(csv(t.category)).append(',').append(csv(t.title)).append(',')
              .append(csv(t.source)).append(',').append(csv(bookName(t.bookId))).append(',')
              .append(csv(accountName(t.accountId))).append(',').append(csv(t.tags)).append(',')
              .append(csv(t.note)).append('\n');
        }
        shareText("聚合账单导出.csv", sb.toString());
    }
    private String csv(String s) {
        if (s == null) return "";
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
    private String buildBackupJson() throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "billagg");
        root.put("version", 15);
        JSONArray txs = new JSONArray();
        for (DbHelper.Tx t : db.list(null, 10000)) {
            JSONObject o = new JSONObject();
            o.put("source", t.source); o.put("amount_cents", t.amountCents);
            o.put("direction", t.direction); o.put("title", t.title);
            o.put("ts", t.ts); o.put("category", t.category); o.put("note", t.note);
            o.put("book_id", t.bookId); o.put("account_id", t.accountId);
            o.put("tags", t.tags); o.put("flags", t.flags);
            o.put("reimburse_status", t.reimburseStatus);
            o.put("image_path", t.imagePath); o.put("tx_type", t.txType);
            txs.put(o);
        }
        root.put("txs", txs);
        for (String table : new String[]{"books","accounts","budgets","recurring",
                "installments","savings","savings_records","tags"}) {
            JSONArray arr = new JSONArray();
            for (Map<String,String> row : db.queryRows(table, null, null, "id ASC")) {
                JSONObject o = new JSONObject();
                for (Map.Entry<String,String> e : row.entrySet()) o.put(e.getKey(), e.getValue());
                arr.put(o);
            }
            root.put(table, arr);
        }
        return root.toString();
    }
    private void exportBackup() {
        try { shareText("billagg-backup.json", buildBackupJson()); }
        catch (Exception e) { toast("备份失败：" + e.getMessage()); }
    }
    private void importBackupJson(String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONArray txs = root.optJSONArray("txs");
            int added = 0;
            if (txs != null) {
                for (int i = 0; i < txs.length(); i++) {
                    JSONObject o = txs.getJSONObject(i);
                    DbHelper.Tx t = new DbHelper.Tx();
                    t.source = o.optString("source", DbHelper.SRC_MANUAL);
                    t.amountCents = o.optLong("amount_cents");
                    t.direction = o.optString("direction", DbHelper.DIR_OUT);
                    t.title = o.optString("title");
                    t.ts = o.optLong("ts");
                    t.category = o.optString("category");
                    t.note = o.optString("note");
                    t.bookId = o.optLong("book_id", 1);
                    t.accountId = o.optLong("account_id");
                    t.tags = o.optString("tags");
                    t.flags = o.optInt("flags");
                    t.reimburseStatus = o.optInt("reimburse_status");
                    t.imagePath = o.optString("image_path");
                    t.txType = o.optString("tx_type", t.direction);
                    // dedup by exact key check
                    boolean exists = false;
                    for (DbHelper.Tx x : db.list(null, 10000)) {
                        if (x.ts == t.ts && x.amountCents == t.amountCents
                                && x.title.equals(t.title) && x.source.equals(t.source)) {
                            exists = true; break;
                        }
                    }
                    if (!exists && insertTxFull(t)) added++;
                }
            }
            toast("恢复完成，新增 " + added + " 笔（重复已跳过）");
            refreshOverview(); refreshDetail();
        } catch (Exception e) {
            toast("恢复失败：文件格式不对");
        }
    }
    private void updateWidgetPrefs() {
        try {
            long start = monthStartOffset(0);
            long[] s = sums(txsBetween(start, monthStartOffset(1), currentBookId()));
            Calendar mc = Calendar.getInstance();
            getSharedPreferences("billagg_widget", MODE_PRIVATE).edit()
                    .putString("month_label", (mc.get(Calendar.MONTH) + 1) + "月")
                    .putString("month_income", money(s[1]))
                    .putString("month_expense", money(s[0]))
                    .putString("month_balance", money(s[1] - s[0]))
                    .apply();
            BillWidgetProvider.refresh(this);
        } catch (Exception ignored) { }
    }


}
