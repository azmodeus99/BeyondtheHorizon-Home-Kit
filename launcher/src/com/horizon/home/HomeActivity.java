package com.horizon.home;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Horizon Home, Veil-style: artwork (or a living XGIMI scene) fills the wall, a calm hero tells you
 * what's next, and three pill rows hold Continue watching, Nuvio's streaming services and your apps.
 */
public class HomeActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static float EDGE = 64;
    /** Backdrops sit under a dark shade and drift slowly: 1280 px wide looks the same and uses half the memory of 1920. */
    static final int WALL_W = 1280;

    private SharedPreferences prefs;
    private FrameLayout root, ui;
    private String mode;
    private ScenePlayer player;
    private HeroWall wall;
    private Shade shade;

    // top bar
    private TextView profileText, clock, weatherText, privacyText, memText;
    private FrameLayout memBar;
    private View memFill;
    private final Runnable memTick = new Runnable() {
        @Override public void run() {
            updateMemory();
            if (started) U.MAIN.postDelayed(this, 15000);
        }
    };
    private Icon weatherIcon, wifiIcon, privacyIcon, nightIcon, memIcon;
    private View nightBtn, memBtn, privBtn;
    private boolean memHigh, topBarAutoHidden;
    private final Runnable autoHideTopBar = this::hideTopBarNow;

    // hero
    private LinearLayout cwPage, heroHost, hero;
    private TextView heroLabel, heroTitle, heroLine, heroRemaining;
    private ImageView heroLogo;
    private LinearLayout heroProgRow;
    private View heroProgFill;
    private Object heroKey;
    private Bitmap currentHeroBm, lastPage1Bm;
    private Integer lastPage1Glow;
    private int heroToken, page2BgToken;
    private boolean cwHeroVisible, cwFocusedOnce;

    // 2-page fade deck (Page 1: Continue Watching + Hero, Page 2: Streaming Services / All Apps / AI Picks)
    private FrameLayout pageDeck, page2Wrap;
    private ImageView page2Bg;
    private ViewGroup[] pages;
    private int activePage = 0, pageAnimToken;
    private LinearLayout profileBtn;
    private LinearLayout cwBlock, cwRow, svcRow, appsRow, aiBlock, aiRow;
    private TextView cwCount, cwTonight, aiSub;
    private LinearLayout page2;
    private PosterScreensaverView ambientSaver;
    private int defaultFocusId = View.NO_ID;
    private boolean firstFocusDone;

    // data
    private List<Apps.App> apps = new ArrayList<>();
    private Nuvio.Result nuvio;
    private long nuvioAt;
    private final List<Nuvio.Item> cwItems = new ArrayList<>();
    private List<AiPicks.Pick> aiData = new ArrayList<>();

    // state
    private boolean ambient, started, coldStart = true, swallowUp, receiversOn;
    private long lastInput = System.currentTimeMillis();
    private ConnectivityManager.NetworkCallback netCb;
    private View gifHost;
    private AnimatedImageDrawable gifPlaying;

    private final Runnable idleTick = new Runnable() {
        @Override public void run() {
            if (!started) return;
            int mins = prefs.getInt(U.P_AMBIENT_MIN, 3);
            if (!ambient && mins > 0 && System.currentTimeMillis() - lastInput > mins * 60000L) enterAmbient();
            U.MAIN.postDelayed(this, 10000);
        }
    };

    private final Runnable resumeWall = () -> { if (started && !ambient && wall != null) wall.resume(); };

    private final BroadcastReceiver timeRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateClock(); }
    };
    private final BroadcastReceiver pkgRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };

    // ================================================================== lifecycle

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        U.init(this);
        V.init(this);
        prefs = U.prefs(this);
        applyIntentExtras(getIntent());
        prefs.registerOnSharedPreferenceChangeListener(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(V.BG);
        setContentView(root);
        getWindow().setBackgroundDrawable(null); // root paints the background; skip one full-screen fill per frame
        V.unclipAll(root);
        askPermissions();
        build();
        loadApps();
        Img.trim(this);
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        lastInput = System.currentTimeMillis();
        registerReceivers();
        updateClock();
        updateNetwork();
        updatePrivacy();
        updateNightButton();
        NightFilter.apply(this);
        loadWeather();
        BetterPosters.loadSlideshow(this, false, slides -> {
            // Warm cache for the 4s BetterPosters screensaver + fallback backdrop when Continue Watching is empty
            if (cwItems.isEmpty() && currentHeroBm == null && slides != null && !slides.isEmpty()) {
                String bg = slides.get(0).background;
                if (!TextUtils.isEmpty(bg)) Img.load(this, Img.sized(bg, "w1280"), WALL_W, bm -> {
                    if (bm != null && currentHeroBm == null) {
                        currentHeroBm = bm;
                        lastPage1Bm = bm;
                        Glass.setBackdrop(bm);
                        if (wall != null) wall.show(bm);
                        refreshPage2Bg();
                    }
                });
            }
        });
        if (NextDnsStats.configured(this)) U.IO.execute(() -> { NextDnsStats.load(getApplicationContext()); U.MAIN.post(this::updatePrivacy); });
        startBackground();
        U.MAIN.removeCallbacks(idleTick);
        U.MAIN.postDelayed(idleTick, 10000);
        U.MAIN.removeCallbacks(memTick);
        U.MAIN.post(memTick);
        showTopBarAndScheduleHide(false);
    }

    @Override protected void onResume() {
        super.onResume();
        lastInput = System.currentTimeMillis();
        V.loadTheme(this);
        Glass.invalidateAll();
        if (System.currentTimeMillis() - nuvioAt > 45000) loadNuvio();
        if (currentHeroBm != null) Glass.setBackdrop(currentHeroBm);
        showTopBarAndScheduleHide(true);
    }

    @Override protected void onStop() {
        super.onStop();
        started = false;
        if (player != null) player.stop();
        if (wall != null) wall.pause();
        stopGif();
        U.MAIN.removeCallbacks(idleTick);
        U.MAIN.removeCallbacks(memTick);
        U.MAIN.removeCallbacks(resumeWall);
        U.MAIN.removeCallbacks(autoHideTopBar);
        unregisterReceivers();
        if (ambient) exitAmbient(false);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            // Home is out of sight (a film is playing): hand back cached pictures and animations.
            Img.clear();
            stopGif();
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        prefs.unregisterOnSharedPreferenceChangeListener(this);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        applyIntentExtras(intent);
        if (ambient) exitAmbient(true);
        focusDefault();
    }

    @Override public void onBackPressed() {
        if (ambient) { exitAmbient(true); return; }
        if (activePage != homePage()) { focusDefault(); return; }
        View f = getCurrentFocus();
        if (f != null && f.getId() != defaultFocusId) focusDefault(); else enterAmbient();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        lastInput = System.currentTimeMillis();
        if (ambient) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                int k = e.getKeyCode();
                if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) return super.dispatchKeyEvent(e);
                exitAmbient(true);
                swallowUp = true;
            }
            return true;
        }
        if (swallowUp && e.getAction() == KeyEvent.ACTION_UP) { swallowUp = false; return true; }
        if (wall != null && e.getAction() == KeyEvent.ACTION_DOWN) {
            wall.pause();
            U.MAIN.removeCallbacks(resumeWall);
            U.MAIN.postDelayed(resumeWall, 1500);
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN && handlePageDpad(e.getKeyCode())) return true;
        return super.dispatchKeyEvent(e);
    }

    /** Deterministic 1-press Up/Down navigation across the 2 fade-in/fade-out Home pages. */
    private boolean handlePageDpad(int keyCode) {
        if (keyCode != KeyEvent.KEYCODE_DPAD_DOWN && keyCode != KeyEvent.KEYCODE_DPAD_UP) return false;
        View f = getCurrentFocus();
        if (f == null) return false;

        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (isDescendant(topBar, f)) {
                View t = activePage == 0 ? firstChild(cwRow) : firstChild(svcRow);
                if (t != null) { t.requestFocus(); return true; }
            }
            if (activePage == 0 && isDescendant(cwRow, f)) {
                showPage(1, true, firstChild(svcRow));
                return true;
            }
            if (activePage == 1) {
                if (isDescendant(svcRow, f)) {
                    View t = firstChild(appsRow);
                    if (t != null) { t.requestFocus(); return true; }
                } else if (isDescendant(appsRow, f)) {
                    View t = firstChild(aiRow);
                    if (t != null) { t.requestFocus(); return true; }
                    return true;
                } else if (isDescendant(aiRow, f)) {
                    return true; // already at bottom of Page 2
                }
            }
        } else { // KEYCODE_DPAD_UP
            if (activePage == 0 && isDescendant(cwRow, f)) {
                showTopBarAndScheduleHide(true);
                if (profileBtn != null) { profileBtn.requestFocus(); return true; }
            }
            if (activePage == 1) {
                if (isDescendant(svcRow, f)) {
                    if (!cwItems.isEmpty()) {
                        showPage(0, true, firstChild(cwRow));
                        return true;
                    }
                    showTopBarAndScheduleHide(true);
                    if (profileBtn != null) { profileBtn.requestFocus(); return true; }
                } else if (isDescendant(appsRow, f)) {
                    View t = firstChild(svcRow);
                    if (t != null) { t.requestFocus(); return true; }
                } else if (isDescendant(aiRow, f)) {
                    View t = firstChild(appsRow);
                    if (t != null) { t.requestFocus(); return true; }
                }
            }
        }
        return false;
    }

    private View firstChild(ViewGroup g) {
        return (g != null && g.getChildCount() > 0) ? g.getChildAt(0) : null;
    }

    private int homePage() {
        return cwItems.isEmpty() ? 1 : 0;
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (key == null || key.startsWith("last_") || key.startsWith("count_") || key.equals("svc")) return;
        if (U.P_MODE.equals(key) || "edge".equals(key) || "theme".equals(key) || "art_colours".equals(key)) {
            V.loadTheme(this);
            if (player != null) player.stop();
            build();
            if (started) startBackground();
            fillRows();
        } else if (U.P_SCENE_SECS.equals(key) || U.P_SCENES_OFF.equals(key) || U.P_LIFT.equals(key) || U.P_SOUND.equals(key)) {
            if (player != null) { player.stop(); configurePlayer(); if (started) player.start(false); }
        } else if (U.P_NAME.equals(key) || U.P_GREET.equals(key)) {
            updateProfileLabel();
        } else if (V.P_PILL_STYLE.equals(key)) {
            V.loadTheme(this);
            Glass.invalidateAll();
        } else if ("auto_hide_topbar".equals(key)) {
            showTopBarAndScheduleHide(true);
        } else if ("hero_black_tint".equals(key)) {
            if (currentHeroBm != null && cwHeroVisible && shade != null) {
                shade.setBlurred(currentHeroBm, V.BG, lastPage1Glow, heroBlackTint());
            }
            refreshPage2Bg();
        } else if (U.P_HERO_FILL.equals(key) || "tmdb_key".equals(key)) {
            loadNuvio();
            fillRows();
        } else if (key.startsWith("cat_") || key.startsWith("hide_") || key.startsWith("pin_")) {
            loadApps();
        }
    }

    private void applyIntentExtras(Intent i) {
        if (i == null) return;
        String m = i.getStringExtra("mode");
        if (U.MODE_NUVIO.equals(m) || U.MODE_SCENES.equals(m)) U.prefs(this).edit().putString(U.P_MODE, m).apply();
        String nid = i.getStringExtra("nextdns_id"), nkey = i.getStringExtra("nextdns_key");
        if (nid != null) U.prefs(this).edit().putString("nextdns_id", nid.trim()).apply();
        if (nkey != null) U.prefs(this).edit().putString("nextdns_key", nkey.trim()).apply();
        String os = i.getStringExtra("open_service");
        if (os != null) startActivity(new Intent(this, ServiceActivity.class).putExtra("service", os));
        String tk = i.getStringExtra("tmdb");
        if (tk != null) U.prefs(this).edit().putString("tmdb_key", tk.trim()).apply();
        String nm = i.getStringExtra("name");
        if (nm != null) U.prefs(this).edit().putString(U.P_NAME, nm.trim()).apply();
        String lt = i.getStringExtra("livetv");   // your Live TV addon link (without /manifest.json)
        if (lt != null) U.prefs(this).edit().putString(GuideActivity.P_SRC, lt.trim().replaceAll("/manifest\\.json$", "")).apply();
        if (i.hasExtra("black_tint")) U.prefs(this).edit().putBoolean("hero_black_tint", i.getBooleanExtra("black_tint", false)).apply();
        String tu = i.getStringExtra("trakt_user"), tid = i.getStringExtra("trakt_id"), tsec = i.getStringExtra("trakt_secret");
        if (tu != null || tid != null || tsec != null) {
            SharedPreferences.Editor ed = U.prefs(this).edit();
            if (tu != null) ed.putString(WatchlistStore.P_TRAKT_USER, tu.trim());
            if (tid != null) ed.putString(WatchlistStore.P_TRAKT_ID, tid.trim());
            if (tsec != null) ed.putString(WatchlistStore.P_TRAKT_SECRET, tsec.trim());
            ed.apply();
            WatchlistStore.clearCache();
        }
        if (i.getBooleanExtra("open_watchlist", false)) startActivity(new Intent(this, WatchlistActivity.class));
        if (i.getBooleanExtra("open_sports", false)) startActivity(new Intent(this, SportsHubActivity.class));
    }

    private boolean heroBlackTint() {
        return prefs != null && prefs.getBoolean("hero_black_tint", false);
    }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        for (String p : new String[] {Manifest.permission.READ_EXTERNAL_STORAGE,
                "com.android.providers.tv.permission.READ_EPG_DATA", "android.permission.READ_TV_LISTINGS"}) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        }
        if (!need.isEmpty()) try { requestPermissions(need.toArray(new String[0]), 7); } catch (Throwable ignored) {}
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (player != null) { player.stop(); configurePlayer(); if (started) player.start(true); }
        loadNuvio();
    }

    // ================================================================== build

    private boolean artMode() { return U.MODE_NUVIO.equals(mode); }

    private void build() {
        mode = U.mode(this);
        EDGE = V.edge(this);
        panel = null; memPanel = null; scrim = null;
        root.removeAllViews();
        root.setBackgroundColor(V.BG);
        player = null;
        wall = null;
        heroKey = null;
        ambient = false;
        V.artAccent = null;

        if (artMode()) {
            wall = new HeroWall(this);
            wall.setDriftMs(24000);
            wall.setAlpha(0f);
            root.addView(wall, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
        } else {
            player = new ScenePlayer(this);
            root.addView(player, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
            configurePlayer();
            player.setListener(new ScenePlayer.Listener() {
                @Override public void onScene(Scene s, int index, int count) {
                    if (prefs.getBoolean("art_colours", true)) setAccent(s.accent);
                    if (heroKey == null) showGreeting();
                }
                @Override public void onProgress(float f) {}
            });
        }
        shade = new Shade(this);
        root.addView(shade, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
        shade.set(V.BG, null);

        ui = new FrameLayout(this);
        root.addView(ui, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));

        ambientSaver = new PosterScreensaverView(this);
        ambientSaver.setVisibility(View.GONE);
        ambientSaver.setAlpha(0f);
        root.addView(ambientSaver, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));

        // 4-Page Full-Viewport Crossfade Deck (fade-in / fade-out transitions instead of vertical scrolling)
        pageDeck = new FrameLayout(this);
        pageDeck.setClipChildren(false);
        pageDeck.setClipToPadding(false);
        ui.addView(pageDeck, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));

        int topReserve = V.dp(74 + (EDGE - 48) / 2);

        // Page 0 (100% viewport): Top Bar + cinematic Hero + Continue watching pills
        cwPage = new LinearLayout(this);
        cwPage.setOrientation(LinearLayout.VERTICAL);
        cwPage.setGravity(Gravity.BOTTOM);
        cwPage.setClipChildren(false);
        cwPage.setClipToPadding(false);
        cwPage.setPadding(0, topReserve, 0, V.dp(30 + (EDGE - 48) / 2));
        pageDeck.addView(cwPage, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));

        heroHost = new LinearLayout(this);
        heroHost.setOrientation(LinearLayout.VERTICAL);
        heroHost.setClipChildren(false);
        buildHero(heroHost);
        heroHost.addView(space(22));
        hero.setAlpha(0f);
        cwPage.addView(heroHost, new LinearLayout.LayoutParams(U.MATCH, U.WRAP));

        buildContinue(cwPage);

        // Page 1 (100% viewport): 100% Gaussian-blurred Page 1 background + Streaming services / Apps / AI Picks
        page2Wrap = new FrameLayout(this);
        page2Wrap.setClipChildren(true);
        page2Wrap.setBackgroundColor(V.BG);

        page2Bg = V.image(this, ImageView.ScaleType.CENTER_CROP);
        page2Wrap.addView(page2Bg, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));

        page2 = new LinearLayout(this);
        page2.setOrientation(LinearLayout.VERTICAL);
        page2.setGravity(Gravity.CENTER_VERTICAL);
        page2.setClipChildren(false);
        page2.setClipToPadding(false);
        page2.setPadding(0, V.dp(24), 0, V.dp(24));
        buildServices(page2);
        page2.addView(space(24));
        buildApps(page2);
        page2.addView(space(26));
        buildAiPicks(page2);
        page2Wrap.addView(page2, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
        pageDeck.addView(page2Wrap, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));

        pages = new ViewGroup[] {cwPage, page2Wrap};
        activePage = 0;
        for (int i = 0; i < pages.length; i++) {
            boolean show = (i == activePage);
            pages[i].setVisibility(show ? View.VISIBLE : View.INVISIBLE);
            pages[i].setAlpha(show ? 1f : 0f);
            pages[i].setDescendantFocusability(show ? ViewGroup.FOCUS_AFTER_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }

        // Top Bar sits cleanly above pageDeck on the Home page and fades out on other pages
        buildTopBar();

        cwHeroVisible = false;
        cwFocusedOnce = false;
        updateClock();
        updateNetwork();
        updatePrivacy();
        updateMemory();
        loadWeather();
    }

    private boolean isTopBarPage() {
        return activePage == homePage();
    }

    private boolean autoHideTopBarOn() {
        return prefs != null && prefs.getBoolean("auto_hide_topbar", true);
    }

    private void hideTopBarNow() {
        if (!started || topBar == null || !autoHideTopBarOn()) return;
        if (topBar.hasFocus() || !isTopBarPage()) return;
        topBarAutoHidden = true;
        topBar.animate().cancel();
        topBar.animate().alpha(0f).translationY(-V.dpf(18)).setDuration(320)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    private void showTopBarAndScheduleHide(boolean animate) {
        if (topBar == null) return;
        U.MAIN.removeCallbacks(autoHideTopBar);
        if (!isTopBarPage()) {
            if (topBar instanceof ViewGroup) ((ViewGroup) topBar).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            topBar.animate().cancel();
            if (animate) topBar.animate().alpha(0f).setDuration(180).start();
            else topBar.setAlpha(0f);
            return;
        }
        if (topBar instanceof ViewGroup) ((ViewGroup) topBar).setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        topBarAutoHidden = false;
        topBar.animate().cancel();
        if (animate) {
            topBar.animate().alpha(1f).translationY(0f).setDuration(200)
                    .setInterpolator(new DecelerateInterpolator()).start();
        } else {
            topBar.setAlpha(1f);
            topBar.setTranslationY(0f);
        }
        if (autoHideTopBarOn() && !topBar.hasFocus()) {
            U.MAIN.postDelayed(autoHideTopBar, 3000);
        }
    }

    /** Smooth Fade-Out / Fade-In crossfade between the 4 full-viewport pages. */
    private void showPage(int targetIdx, boolean animate, final View focusTarget) {
        if (pages == null || pages.length == 0) return;
        if (targetIdx == 0 && cwItems.isEmpty()) targetIdx = 1;
        targetIdx = Math.max(0, Math.min(pages.length - 1, targetIdx));

        final int prev = activePage;
        final boolean changed = (targetIdx != prev);
        activePage = targetIdx;
        final int tok = ++pageAnimToken;

        if (changed) {
            stopGif();
            final ViewGroup out = pages[prev];
            final ViewGroup in = pages[targetIdx];

            out.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            in.setVisibility(View.VISIBLE);
            in.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            in.bringToFront();

            if (animate) {
                out.animate().cancel();
                out.animate().alpha(0f).setDuration(200)
                        .setInterpolator(new DecelerateInterpolator())
                        .withEndAction(() -> { if (tok == pageAnimToken && activePage != prev) out.setVisibility(View.INVISIBLE); })
                        .start();
                in.animate().cancel();
                in.setAlpha(0f);
                in.animate().alpha(1f).setDuration(260)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            } else {
                out.animate().cancel();
                out.setAlpha(0f);
                out.setVisibility(View.INVISIBLE);
                in.animate().cancel();
                in.setAlpha(1f);
            }
        } else {
            pages[targetIdx].setVisibility(View.VISIBLE);
            pages[targetIdx].setAlpha(1f);
            pages[targetIdx].setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }

        // Sync topBar + Page 1 hero state
        showTopBarAndScheduleHide(animate);
        setContinueHeroVisible(targetIdx == 0);
        if (focusTarget != null) {
            focusTarget.post(focusTarget::requestFocus);
        }
    }

    private void refreshPage2Bg() {
        if (page2Bg == null || lastPage1Bm == null || lastPage1Bm.isRecycled()) return;
        final Bitmap src = lastPage1Bm;
        final Integer glow = lastPage1Glow;
        final boolean bt = heroBlackTint();
        final int tok = ++page2BgToken;
        U.IO.execute(() -> {
            final Bitmap blurred = Shade.bakeFullBlur(src, 320, 180, V.BG, glow, bt);
            U.MAIN.post(() -> {
                if (tok == page2BgToken && page2Bg != null && blurred != null) page2Bg.setImageBitmap(blurred);
            });
        });
    }

    private View space(float dp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, V.dp(dp)));
        return v;
    }

    // ------------------------------------------------------------------ top bar

    private void buildTopBar() {
        FrameLayout bar = new FrameLayout(this);
        bar.setClipChildren(false);
        ui.addView(bar, U.flp(U.MATCH, V.dp(34), Gravity.TOP, 0, 0, 0, 0));
        topBar = bar;
        ((FrameLayout.LayoutParams) bar.getLayoutParams()).topMargin = V.dp(26 + (EDGE - 48) / 2);
        bar.setPadding(V.dp(EDGE), 0, V.dp(EDGE), 0);

        // Left: User profile pill (name + user icon, opens Home settings) + Sports Hub tab (Football icon)
        LinearLayout menu = V.pill(this, 34, 12, 12);
        profileBtn = menu;
        Icon mi = new Icon(this, Icon.USER);
        menu.addView(mi, new LinearLayout.LayoutParams(V.dp(15), V.dp(15)));
        profileText = V.text(this, profileName(), 14.5f, 800, V.TEXT);
        profileText.setSingleLine(true);
        menu.addView(profileText, lp(U.WRAP, U.WRAP, 7, 0, 6, 0));
        updateProfileLabel();
        Icon chev = new Icon(this, Icon.CHEVRON_DOWN);
        menu.addView(chev, new LinearLayout.LayoutParams(V.dp(11), V.dp(11)));
        V.tint(menu, V.TEXT);
        menu.setContentDescription("Profile and settings");
        menu.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));

        LinearLayout sportsTab = V.pill(this, 34, 14, 14);
        final ImageView spLogo = V.image(this, ImageView.ScaleType.FIT_CENTER);
        spLogo.setTag(V.R_TINT_IMG, Boolean.TRUE);
        sportsTab.addView(spLogo, new LinearLayout.LayoutParams(V.dp(86), V.dp(17)));
        U.IO.execute(() -> {
            Bitmap bm = null;
            try (java.io.InputStream is = getAssets().open("sports_hub_logo.png")) {
                bm = android.graphics.BitmapFactory.decodeStream(is);
            } catch (Throwable ignored) {}
            final Bitmap fbm = bm;
            U.MAIN.post(() -> {
                if (fbm != null) {
                    spLogo.setImageBitmap(fbm);
                    V.tint(sportsTab, sportsTab.hasFocus() ? V.onThemeColor() : V.TEXT);
                }
            });
        });
        V.tint(sportsTab, V.TEXT);
        sportsTab.setContentDescription("Sports Hub");
        sportsTab.setOnClickListener(v -> startActivity(new Intent(this, SportsHubActivity.class)));

        LinearLayout left = U.row(this);
        left.addView(menu, new LinearLayout.LayoutParams(U.WRAP, V.dp(34)));
        left.addView(sportsTab, lp(U.WRAP, V.dp(34), 10, 0, 0, 0));
        bar.addView(left, U.flp(U.WRAP, U.WRAP, Gravity.START | Gravity.CENTER_VERTICAL));

        // Centre: clock + weather
        LinearLayout mid = U.row(this);
        clock = V.text(this, "", 17, 400, V.TEXT);
        clock.setLetterSpacing(0.02f);
        mid.addView(clock);
        weatherIcon = new Icon(this, Icon.SUN);
        weatherIcon.setColor(U.alpha(V.TEXT, 0.9f));
        weatherIcon.setVisibility(View.GONE);
        mid.addView(weatherIcon, lp(V.dp(14), V.dp(14), 12, 0, 4, 0));
        weatherText = V.text(this, "", 14, 400, U.alpha(V.TEXT, 0.9f));
        mid.addView(weatherText);
        left.addView(mid, lp(U.WRAP, U.WRAP, 22, 0, 0, 0));

        // Right: 5 compact round glass icon buttons: Trash (Free memory), Shield (NextDNS), Moon (Night filter), Wi-Fi, Settings
        LinearLayout right = U.row(this);
        right.setClipChildren(false);

        memIcon = new Icon(this, Icon.TRASH);
        memBtn = V.iconButton(this, memIcon, "Free memory");
        memBtn.setOnFocusChangeListener((v, has) -> {
            styleMemButton(has);
            memBtn.animate().scaleX(has ? 1.1f : 1f).scaleY(has ? 1.1f : 1f).setDuration(150).start();
            U.MAIN.removeCallbacks(openMem);
            if (has) U.MAIN.postDelayed(openMem, 200); else hideMem();
        });
        memBtn.setOnClickListener(v -> freeUpMemory());
        styleMemButton(false);

        privacyIcon = new Icon(this, Icon.SHIELD);
        privBtn = V.iconButton(this, privacyIcon, "Privacy & DNS");
        privBtn.setOnFocusChangeListener((v, has) -> {
            privBtn.setBackground(has ? V.focusedFill(15) : V.frosted(privBtn, 15));
            privacyIcon.setColor(has ? V.onThemeColor() : V.TEXT);
            privBtn.animate().scaleX(has ? 1.1f : 1f).scaleY(has ? 1.1f : 1f).setDuration(150).start();
            U.MAIN.removeCallbacks(openPanel);
            if (has) U.MAIN.postDelayed(openPanel, 200); else hidePanel();
        });
        privBtn.setOnClickListener(v -> Toast.makeText(this, privacyMessage(), Toast.LENGTH_LONG).show());

        right.addView(memBtn, new LinearLayout.LayoutParams(V.dp(30), V.dp(30)));
        right.addView(privBtn, lp(V.dp(30), V.dp(30), 9, 0, 0, 0));
        nightIcon = new Icon(this, Icon.MOON);
        nightBtn = V.iconButton(this, nightIcon, "Night filter");
        nightBtn.setOnFocusChangeListener((v, has) -> {
            styleNightButton(has);
            nightBtn.animate().scaleX(has ? 1.1f : 1f).scaleY(has ? 1.1f : 1f).setDuration(150).start();
        });
        nightBtn.setOnClickListener(v -> NightFilter.showDialog(this, this::updateNightButton));
        styleNightButton(false);
        right.addView(nightBtn, lp(V.dp(30), V.dp(30), 9, 0, 0, 0));
        wifiIcon = new Icon(this, Icon.WIFI);
        View wifi = V.iconButton(this, wifiIcon, "Wi-Fi");
        wifi.setOnClickListener(v -> openSetting(Settings.ACTION_WIFI_SETTINGS));
        right.addView(wifi, lp(V.dp(30), V.dp(30), 9, 0, 0, 0));
        right.addView(roundButton(Icon.GEAR, "Projector settings", v -> openProjectorSettings()), lp(V.dp(30), V.dp(30), 9, 0, 0, 0));
        bar.addView(right, U.flp(U.WRAP, U.WRAP, Gravity.END | Gravity.CENTER_VERTICAL));

        bar.getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> {
            if (topBar == null) return;
            boolean inBar = isDescendant(topBar, newF);
            boolean wasInBar = isDescendant(topBar, oldF);
            if (inBar) {
                U.MAIN.removeCallbacks(autoHideTopBar);
                if (topBarAutoHidden || topBar.getAlpha() < 0.99f) {
                    topBarAutoHidden = false;
                    topBar.animate().cancel();
                    topBar.animate().alpha(1f).translationY(0f).setDuration(180)
                            .setInterpolator(new DecelerateInterpolator()).start();
                }
            } else if (wasInBar && autoHideTopBarOn()) {
                U.MAIN.removeCallbacks(autoHideTopBar);
                U.MAIN.postDelayed(autoHideTopBar, 3000);
            }
        });
    }

    private boolean isDescendant(View parent, View child) {
        if (parent == null || child == null) return false;
        View cur = child;
        while (cur != null) {
            if (cur == parent) return true;
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
        return false;
    }

    private void styleMemButton(boolean focused) {
        if (memBtn == null || memIcon == null) return;
        if (focused) {
            memBtn.setBackground(V.focusedFill(15));
            memIcon.setColor(V.onThemeColor());
        } else {
            memBtn.setBackground(V.frosted(memBtn, 15));
            memIcon.setColor(memHigh ? 0xFFFF6B5C : V.TEXT);
        }
    }

    private void updateNightButton() {
        if (nightBtn != null) styleNightButton(nightBtn.hasFocus());
    }

    private void styleNightButton(boolean focused) {
        if (nightBtn == null || nightIcon == null) return;
        boolean on = NightFilter.isActive(this);
        if (focused) {
            nightBtn.setBackground(V.focusedFill(15));
            nightIcon.setColor(V.onThemeColor());
        } else {
            nightBtn.setBackground(V.frosted(nightBtn, 15));
            nightIcon.setColor(on ? 0xFFFFC168 : V.TEXT);
        }
    }

    // ------------------------------------------------------------------ privacy panel (NextDNS)

    private LinearLayout panel;
    private View scrim, topBar;
    private final Runnable openPanel = this::showPanel;

    private void showPanel() {
        if (panel == null) {
            panel = U.col(this);
            panel.setPadding(V.dp(16), V.dp(16), V.dp(16), V.dp(16));
            panel.setBackground(V.shape(U.alpha(U.mix(V.BG, 0xFFFFFFFF, 0.16f), 0.98f), 20, 0x40FFFFFF));
            FrameLayout.LayoutParams lp = U.flp(V.dp(330), U.WRAP, Gravity.TOP | Gravity.END);
            lp.topMargin = V.dp(26 + (EDGE - 48) / 2 + 34 + 8);
            lp.rightMargin = V.dp(EDGE + 3 * 39);
            if (scrim == null) {
                scrim = new View(this);
                scrim.setBackgroundColor(0x8C000000);
                scrim.setAlpha(0f);
                ui.addView(scrim, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
            }
            ui.addView(panel, lp);
            panel.setAlpha(0f);
        }
        scrim.bringToFront();
        topBar.bringToFront();
        panel.bringToFront();
        scrim.animate().cancel();
        scrim.animate().alpha(1f).setDuration(200).start();
        fillPanel(NextDnsStats.cached());
        panel.animate().cancel();
        panel.setTranslationY(-V.dpf(12));
        panel.animate().alpha(1f).translationY(0).setDuration(200).withLayer().start();
        if (NextDnsStats.configured(this)) {
            U.IO.execute(() -> {
                final NextDnsStats.Stats st = NextDnsStats.load(getApplicationContext());
                U.MAIN.post(() -> { if (panel != null && panel.getAlpha() > 0) fillPanel(st); updatePrivacy(); });
            });
        }
    }

    // ------------------------------------------------------------------ memory panel

    private LinearLayout memPanel;
    private final Runnable openMem = this::showMem;

    private void showMem() {
        if (memPanel == null) {
            memPanel = U.col(this);
            memPanel.setPadding(V.dp(16), V.dp(16), V.dp(16), V.dp(16));
            memPanel.setBackground(V.shape(U.alpha(U.mix(V.BG, 0xFFFFFFFF, 0.16f), 0.98f), 20, 0x40FFFFFF));
            FrameLayout.LayoutParams lp = U.flp(V.dp(330), U.WRAP, Gravity.TOP | Gravity.END);
            lp.topMargin = V.dp(26 + (EDGE - 48) / 2 + 34 + 8);
            lp.rightMargin = V.dp(EDGE + 3 * 39);
            if (scrim == null) {
                scrim = new View(this);
                scrim.setBackgroundColor(0x8C000000);
                scrim.setAlpha(0f);
                ui.addView(scrim, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
            }
            ui.addView(memPanel, lp);
            memPanel.setAlpha(0f);
        }
        scrim.bringToFront();
        topBar.bringToFront();
        memPanel.bringToFront();
        fillMem(MemStats.cached(), null);
        scrim.animate().cancel();
        scrim.animate().alpha(1f).setDuration(200).start();
        memPanel.animate().cancel();
        memPanel.setTranslationY(-V.dpf(12));
        memPanel.animate().alpha(1f).translationY(0).setDuration(200).withLayer().start();
        memLoading = true;
        U.IO.execute(() -> {
            final MemStats.Stats st = MemStats.load(getApplicationContext(), false);
            U.MAIN.post(() -> { memLoading = false; if (memPanel != null && memPanel.getAlpha() > 0) fillMem(st, null); });
        });
        U.MAIN.postDelayed(() -> {
            if (memLoading && "waiting".equals(AdbLocal.state) && memPanel != null && memPanel.getAlpha() > 0) {
                MemStats.Stats w = new MemStats.Stats();
                w.noPermission = true;
                MemStats.Stats c = MemStats.cached();
                if (c != null) { w.totalKb = c.totalKb; w.availKb = c.availKb; }
                fillMem(c == null ? null : w, null);
                if (c == null) fillMem(w, null);
            }
        }, 1500);
    }

    private void hideMem() {
        if (scrim != null) { scrim.animate().cancel(); scrim.animate().alpha(0f).setDuration(120).start(); }
        if (memPanel != null) memPanel.animate().alpha(0f).translationY(-V.dpf(12)).setDuration(120).withLayer().start();
    }

    private boolean freeing, memLoading;

    private void freeUpMemory() {
        if (freeing) return;
        freeing = true;
        if (memPanel != null) fillMem(MemStats.cached(), "Closing background apps\u2026");
        U.IO.execute(() -> {
            final long freed = MemStats.freeUp(getApplicationContext());
            final MemStats.Stats st = MemStats.cached();
            U.MAIN.post(() -> {
                freeing = false;
                updateMemory();
                if (memPanel != null && memPanel.getAlpha() > 0) fillMem(st, freed > 1024 ? "Freed " + MemStats.mb(freed) : "Nothing more to free right now");
            });
        });
    }

    private void fillMem(MemStats.Stats st, String note) {
        memPanel.removeAllViews();
        LinearLayout head = U.row(this);
        LinearLayout ht = U.col(this);
        ht.addView(V.text(this, "Memory", 13, 800, V.TEXT));
        String sub = st == null ? "Checking\u2026" : MemStats.mb(st.availKb) + " free of " + MemStats.mb(st.totalKb);
        ht.addView(V.dim(V.text(this, sub, 9, 500, V.TEXT), 0.7f), lp(U.WRAP, U.WRAP, 0, 2, 0, 0));
        head.addView(ht, new LinearLayout.LayoutParams(0, U.WRAP, 1f));
        memPanel.addView(head);
        if (st != null) {
            FrameLayout track = new FrameLayout(this);
            track.setBackground(V.shape(0x33FFFFFF, 3, 0));
            View fill = new View(this);
            float used = 1f - st.availKb / (float) Math.max(1, st.totalKb);
            fill.setBackground(V.shape(used > 0.85f ? 0xFFFF6B5C : V.accent(), 3, 0));
            track.addView(fill, new FrameLayout.LayoutParams(Math.round(V.dp(298) * used), U.MATCH));
            memPanel.addView(track, lp(U.MATCH, V.dp(5), 0, 10, 0, 0));
        }
        if (st != null && st.noPermission) {
            String msg;
            if ("waiting".equals(AdbLocal.state)) msg = "On screen now: \u201cAllow network debugging?\u201d \u2014 tick Always allow and choose Allow. Horizon only uses it to read memory and close background apps.";
            else if ("denied".equals(AdbLocal.state)) msg = "Permission was declined. Open this again to get the prompt back.";
            else msg = "Network debugging is off on the projector, so per-app memory can't be read. Turn it on in Developer options to see it here.";
            memPanel.addView(V.dim(V.text(this, msg, 10, 500, V.TEXT), 0.8f), lp(U.MATCH, U.WRAP, 0, 12, 0, 0));
        } else if (st != null) {
            memPanel.addView(V.dim(V.caps(this, "Using the most", 8, V.TEXT), 0.6f), lp(U.WRAP, U.WRAP, 0, 14, 0, 6));
            long max = st.apps.isEmpty() ? 1 : st.apps.get(0).kb;
            int shown = 0;
            for (MemStats.App a : st.apps) {
                if (shown >= 7) break;
                shown++;
                LinearLayout r = U.row(this);
                TextView n = V.text(this, a.label + (a.self ? " (this home screen)" : ""), 10, 600, V.TEXT);
                V.ellipsize(n);
                r.addView(n, new LinearLayout.LayoutParams(0, U.WRAP, 1f));
                FrameLayout bar = new FrameLayout(this);
                View f = new View(this);
                f.setBackground(V.shape(a.system ? 0x59FFFFFF : V.accent(), 2, 0));
                bar.addView(f, new FrameLayout.LayoutParams(Math.max(V.dp(2), Math.round(V.dp(60) * a.kb / (float) max)), U.MATCH));
                r.addView(bar, lp(V.dp(60), V.dp(4), 8, 0, 8, 0));
                TextView mbv = V.dim(V.text(this, MemStats.mb(a.kb), 10, 500, V.TEXT), 0.75f);
                mbv.setGravity(Gravity.END);
                r.addView(mbv, new LinearLayout.LayoutParams(V.dp(52), U.WRAP));
                memPanel.addView(r, lp(U.MATCH, U.WRAP, 0, 3, 0, 3));
            }
        }
        String foot = note != null ? note : "OK closes background apps you aren't using \u00b7 grey = Android itself";
        memPanel.addView(V.dim(V.text(this, foot, 8.5f, 500, V.TEXT), note != null ? 0.9f : 0.5f), lp(U.WRAP, U.WRAP, 0, 12, 0, 0));
    }

    private void hidePanel() {
        if (scrim != null) { scrim.animate().cancel(); scrim.animate().alpha(0f).setDuration(120).start(); }
        if (panel != null) panel.animate().alpha(0f).translationY(-V.dpf(12)).setDuration(120).withLayer().start();
    }

    private void fillPanel(NextDnsStats.Stats st) {
        panel.removeAllViews();
        boolean on = nextDnsOn();
        LinearLayout head = U.row(this);
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(V.shape(V.GLASS_STRONG, 8, 0));
        Icon sh = new Icon(this, on ? Icon.SHIELD : Icon.SHIELD_OFF);
        sh.setColor(V.TEXT);
        badge.addView(sh, U.flp(V.dp(15), V.dp(15), Gravity.CENTER));
        head.addView(badge, new LinearLayout.LayoutParams(V.dp(30), V.dp(30)));
        LinearLayout ht = U.col(this);
        ht.addView(V.text(this, "NextDNS", 13, 800, V.TEXT));
        ht.addView(V.dim(V.text(this, "Encrypted DNS \u00b7 DNS-over-TLS", 8.5f, 500, V.TEXT), 0.6f), lp(U.WRAP, U.WRAP, 0, 2, 0, 0));
        head.addView(ht, new LinearLayout.LayoutParams(0, U.WRAP, 1f));
        ((LinearLayout.LayoutParams) ht.getLayoutParams()).leftMargin = V.dp(10);
        TextView chip = V.caps(this, on ? "Active" : "Off", 8, on ? V.INK : U.alpha(V.TEXT, 0.75f));
        chip.setPadding(V.dp(8), V.dp(3), V.dp(8), V.dp(3));
        chip.setBackground(V.shape(on ? V.accent() : 0x1FFFFFFF, 10, 0));
        head.addView(chip);
        panel.addView(head);

        if (st == null) {
            panel.addView(V.dim(V.text(this, NextDnsStats.configured(this) ? "Loading today's numbers\u2026" : "Add your NextDNS API key to see what's being blocked.", 10, 500, V.TEXT), 0.75f), lp(U.WRAP, U.WRAP, 0, 12, 0, 0));
            return;
        }
        if (st.error != null) {
            panel.addView(V.dim(V.text(this, "Couldn't reach NextDNS right now.", 10, 500, V.TEXT), 0.75f), lp(U.WRAP, U.WRAP, 0, 12, 0, 0));
            return;
        }
        java.text.NumberFormat nf = java.text.NumberFormat.getIntegerInstance();
        panel.addView(V.text(this, nf.format(st.blocked) + " trackers stopped at the door.", 14, 800, V.TEXT), lp(U.WRAP, U.WRAP, 0, 12, 0, 0));
        TextView body = V.dim(V.text(this, "Every lookup your projector makes is encrypted and filtered before it leaves the house. Ads and trackers never get an answer.", 9, 500, V.TEXT), 0.7f);
        body.setLineSpacing(V.dpf(2), 1f);
        panel.addView(body, lp(U.MATCH, U.WRAP, 0, 6, 0, 0));

        LinearLayout boxes = U.row(this);
        long pct = st.total > 0 ? Math.round(st.blocked * 100.0 / st.total) : 0;
        boxes.addView(statBox(nf.format(st.blocked), "Blocked", true), new LinearLayout.LayoutParams(0, U.WRAP, 1f));
        boxes.addView(statBox(nf.format(st.total), "Lookups", false), lp(0, U.WRAP, 8, 0, 0, 0));
        ((LinearLayout.LayoutParams) boxes.getChildAt(1).getLayoutParams()).weight = 1f;
        boxes.addView(statBox(pct + "%", "Blocked %", false), lp(0, U.WRAP, 8, 0, 0, 0));
        ((LinearLayout.LayoutParams) boxes.getChildAt(2).getLayoutParams()).weight = 1f;
        panel.addView(boxes, lp(U.MATCH, U.WRAP, 0, 12, 0, 0));

        if (!st.topBlocked.isEmpty()) {
            panel.addView(V.dim(V.caps(this, "Most blocked \u00b7 24 h", 8, V.TEXT), 0.6f), lp(U.WRAP, U.WRAP, 0, 14, 0, 6));
            for (String[] d : st.topBlocked) {
                LinearLayout r = U.row(this);
                View dot = new View(this);
                dot.setBackground(V.shape(V.accent(), 3, 0));
                r.addView(dot, new LinearLayout.LayoutParams(V.dp(5), V.dp(5)));
                TextView dn = V.text(this, d[0], 10, 600, V.TEXT);
                V.ellipsize(dn);
                r.addView(dn, lp(0, U.WRAP, 8, 0, 8, 0));
                ((LinearLayout.LayoutParams) dn.getLayoutParams()).weight = 1f;
                r.addView(V.dim(V.text(this, d[1], 10, 500, V.TEXT), 0.7f));
                panel.addView(r, lp(U.MATCH, U.WRAP, 0, 3, 0, 3));
            }
        }

        panel.addView(V.dim(V.caps(this, "This week", 8, V.TEXT), 0.6f), lp(U.WRAP, U.WRAP, 0, 14, 0, 4));
        LinearLayout wk = U.row(this);
        wk.setGravity(Gravity.BOTTOM);
        LinearLayout wl = U.col(this);
        LinearLayout big = U.row(this);
        big.setGravity(Gravity.BOTTOM);
        TextView n = V.text(this, nf.format(st.weekBlocked), 16, 800, V.accent());
        big.addView(n);
        big.addView(V.dim(V.text(this, " blocked", 9, 500, V.TEXT), 0.7f));
        wl.addView(big);
        if (st.topWeek != null) wl.addView(V.dim(V.text(this, "Top: " + st.topWeek, 8.5f, 500, V.TEXT), 0.6f), lp(U.WRAP, U.WRAP, 0, 3, 0, 0));
        wk.addView(wl, new LinearLayout.LayoutParams(0, U.WRAP, 1f));
        long max = 1;
        for (long x : st.week) max = Math.max(max, x);
        LinearLayout bars = U.row(this);
        bars.setGravity(Gravity.BOTTOM);
        for (int i = 0; i < 7; i++) {
            View b = new View(this);
            b.setBackground(V.shape(i == 6 ? V.accent() : 0x40FFFFFF, 2, 0));
            int h = Math.max(V.dp(2), Math.round(V.dp(26) * st.week[i] / (float) max));
            bars.addView(b, lp(V.dp(7), h, 2, 0, 2, 0));
        }
        wk.addView(bars, new LinearLayout.LayoutParams(U.WRAP, V.dp(28)));
        panel.addView(wk, lp(U.MATCH, U.WRAP, 0, 0, 0, 0));
        panel.addView(V.dim(V.text(this, "Last 24 hours \u00b7 profile " + NextDnsStats.profile(this), 8, 500, V.TEXT), 0.5f), lp(U.WRAP, U.WRAP, 0, 12, 0, 0));
    }

    private View statBox(String value, String label, boolean accent) {
        LinearLayout b = U.col(this);
        b.setPadding(V.dp(10), V.dp(8), V.dp(10), V.dp(8));
        b.setBackground(V.shape(V.GLASS, 10, 0));
        TextView v = V.text(this, value, 14, 800, accent ? V.accent() : V.TEXT);
        V.ellipsize(v);
        b.addView(v);
        b.addView(V.dim(V.text(this, label, 8, 500, V.TEXT), 0.6f), lp(U.WRAP, U.WRAP, 0, 3, 0, 0));
        return b;
    }

    private void updateMemory() {
        if (memBtn == null) return;
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            float used = 1f - mi.availMem / (float) mi.totalMem;
            memHigh = used > 0.85f;
            styleMemButton(memBtn.hasFocus());
        } catch (Throwable ignored) {}
    }

    private View roundButton(int icon, String label, View.OnClickListener l) {
        View b = V.iconButton(this, new Icon(this, icon), label);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams lp(int w, int h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(V.dp(l), V.dp(t), V.dp(r), V.dp(b));
        return p;
    }

    // ------------------------------------------------------------------ hero

    private void buildHero(LinearLayout col) {
        hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(V.dp(EDGE), 0, V.dp(EDGE), 0);
        heroLabel = V.caps(this, "", 10, V.accent());
        hero.addView(heroLabel);
        heroLogo = V.image(this, ImageView.ScaleType.FIT_START);
        heroLogo.setAdjustViewBounds(true);
        heroLogo.setMaxHeight(V.dp(118));
        heroLogo.setMaxWidth(V.dp(480));
        heroLogo.setVisibility(View.GONE);
        hero.addView(heroLogo, lp(U.WRAP, U.WRAP, 0, 8, 0, 0));
        heroTitle = V.text(this, "", 44, 800, V.TEXT);
        heroTitle.setLetterSpacing(-0.03f);
        heroTitle.setMaxLines(2);
        heroTitle.setEllipsize(TextUtils.TruncateAt.END);
        heroTitle.setLineSpacing(0, 0.92f);
        heroTitle.setMaxWidth(V.dp(520));
        hero.addView(heroTitle, lp(U.WRAP, U.WRAP, 0, 6, 0, 0));
        heroLine = V.text(this, "", 14, 400, U.alpha(V.TEXT, 0.85f));
        V.ellipsize(heroLine);
        heroLine.setMaxWidth(V.dp(560));
        hero.addView(heroLine, lp(U.WRAP, U.WRAP, 0, 8, 0, 0));
        heroProgRow = U.row(this);
        FrameLayout track = new FrameLayout(this);
        track.setBackground(V.shape(0x40FFFFFF, 2, 0));
        heroProgFill = new View(this);
        heroProgFill.setBackground(V.shape(V.accent(), 2, 0));
        heroProgFill.setPivotX(0);
        track.addView(heroProgFill, new FrameLayout.LayoutParams(V.dp(120), U.MATCH));
        heroProgRow.addView(track, new LinearLayout.LayoutParams(V.dp(120), V.dp(2.5f)));
        heroRemaining = V.text(this, "", 11, 400, U.alpha(V.TEXT, 0.8f));
        heroProgRow.addView(heroRemaining, lp(U.WRAP, U.WRAP, 9, 0, 0, 0));
        hero.addView(heroProgRow, lp(U.WRAP, U.WRAP, 0, 10, 0, 0));
        col.addView(hero, new LinearLayout.LayoutParams(U.MATCH, V.dp(174)));
        hero.setGravity(Gravity.BOTTOM);
    }

    /** Hero text glides in: old fades out quickly, new fades in and rises 12 dp. */
    private Runnable pendingHero;

    private void setHero(final Object key, final String label, final String title, final String logoUrl, final String line,
                         final float progress, final String remaining, final String art) {
        if (key != null && key.equals(heroKey)) { if (pendingHero != null) U.MAIN.removeCallbacks(pendingHero); return; }
        if (pendingHero != null) U.MAIN.removeCallbacks(pendingHero);
        pendingHero = () -> setHeroNow(key, label, title, logoUrl, line, progress, remaining, art);
        U.MAIN.postDelayed(pendingHero, heroKey == null && "greet".equals(key) ? 0 : 140);
    }

    private void setContinueHeroVisible(boolean show) {
        if (cwHeroVisible == show) return;
        cwHeroVisible = show;
        if (!show) {
            if (pendingHero != null) U.MAIN.removeCallbacks(pendingHero);
            heroToken++;
            heroKey = null;
            if (hero != null) {
                hero.animate().cancel();
                hero.animate().alpha(0f).setDuration(160).withLayer().start();
            }
            // Keep wall/shade underneath so Page 2's 100%-blurred background crossfades seamlessly over Page 1
        } else {
            if (wall != null) {
                wall.animate().cancel();
                wall.animate().alpha(1f).setDuration(260).start();
            }
            if (shade != null) {
                shade.animate().cancel();
                shade.animate().alpha(1f).setDuration(260).start();
            }
            if (hero != null) {
                hero.animate().cancel();
                hero.animate().alpha(ambient ? 0f : 1f).setDuration(220).withLayer().start();
            }
        }
    }

    /** Smoothly crossfades to the requested full-viewport page (fade-in / fade-out). */
    private void snapToPage(View page) {
        if (pages == null) return;
        int idx = 0;
        if (page == null || page == cwPage) idx = 0;
        else if (page == page2 || page == page2Wrap) idx = 1;
        if (idx != activePage) showPage(idx, true, null);
    }

    private void setHeroNow(Object key, String label, String title, String logoUrl, String line,
                            float progress, String remaining, String art) {
        if (!cwHeroVisible) return;
        if (key != null && key.equals(heroKey)) return;
        heroKey = key;
        final int token = ++heroToken;
        hero.animate().cancel();
        hero.animate().alpha(0f).setDuration(140).withLayer().withEndAction(() -> {
            if (token != heroToken || !cwHeroVisible) return;
            heroLabel.setText(label == null ? "" : label);
            U.gone(heroLabel, TextUtils.isEmpty(label));
            heroLabel.setTextColor(V.accent());
            heroTitle.setText(title);
            heroTitle.setVisibility(View.VISIBLE);
            heroLogo.setVisibility(View.GONE);
            heroLogo.setImageDrawable(null);
            heroLine.setText(line == null ? "" : line);
            U.gone(heroLine, TextUtils.isEmpty(line));
            heroProgRow.setVisibility(progress > 0 || !TextUtils.isEmpty(remaining) ? View.VISIBLE : View.GONE);
            heroProgFill.setScaleX(Math.max(0.01f, progress));
            heroProgFill.setVisibility(progress > 0 ? View.VISIBLE : View.INVISIBLE);
            ((View) heroProgFill.getParent()).setVisibility(progress > 0 ? View.VISIBLE : View.GONE);
            heroRemaining.setText(remaining == null ? "" : remaining);
            hero.setTranslationY(V.dpf(12));
            hero.animate().alpha(ambient || !cwHeroVisible ? 0f : 1f).translationY(0).setStartDelay(60).setDuration(420)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).withLayer().start();
            if (!TextUtils.isEmpty(logoUrl)) {
                Img.load(this, logoUrl, V.dp(480), bm -> {
                    if (token != heroToken || !cwHeroVisible || bm == null) return;
                    heroLogo.setImageBitmap(bm);
                    heroLogo.setVisibility(View.VISIBLE);
                    heroTitle.setVisibility(View.GONE);
                });
            }
        }).start();
        if (!TextUtils.isEmpty(art)) {
            final boolean first = wall == null || !wall.hasImage();
            U.MAIN.postDelayed(() -> {
                if (token != heroToken || !cwHeroVisible) return;
                Img.load(this, art, WALL_W, bm -> {
                    if (token != heroToken || !cwHeroVisible || bm == null) return;
                    if (wall != null) {
                        wall.show(bm);
                        wall.animate().cancel();
                        wall.animate().alpha(1f).setDuration(260).start();
                    }
                    currentHeroBm = bm;
                    lastPage1Bm = bm;
                    Glass.setBackdrop(bm);
                    if (shade != null) {
                        shade.animate().cancel();
                        shade.animate().alpha(1f).setDuration(260).start();
                    }
                    U.IO.execute(() -> {
                        final Integer c = (artMode() && prefs.getBoolean("art_colours", true)) ? ArtColor.extract(bm) : null;
                        final Integer glow = c == null ? null : ArtColor.asGlow(c);
                        U.MAIN.post(() -> {
                            lastPage1Glow = glow;
                            refreshPage2Bg();
                            if (token != heroToken || !cwHeroVisible) return;
                            if (shade != null) shade.setBlurred(bm, V.BG, glow, heroBlackTint());
                            if (c != null) setAccent(c);
                        });
                    });
                });
            }, first ? 0 : 420);
        }
    }

    private void setAccent(Integer raw) {
        V.artAccent = raw == null ? null : ArtColor.asAccent(raw);
        Integer glow = raw == null ? null : ArtColor.asGlow(raw);
        if (currentHeroBm != null && cwHeroVisible) {
            shade.setBlurred(currentHeroBm, V.BG, glow, heroBlackTint());
        } else {
            shade.set(V.BG, glow);
        }
        heroLabel.setTextColor(V.accent());
        heroProgFill.setBackground(V.shape(V.accent(), 2, 0));
        Ui.accent = V.accent();
    }

    private void showGreeting() {
        Calendar cal = Calendar.getInstance();
        String name = prefs.getString(U.P_NAME, "");
        String hi = U.greeting(cal.get(Calendar.HOUR_OF_DAY)) + (TextUtils.isEmpty(name) ? "" : ", " + name);
        String label;
        label = "Horizon";
        heroKey = null;
        setHero("greet", label, hi, null, DateFormat.format("EEEE, d MMMM", new Date()).toString(), 0, null, null);
    }

    // ------------------------------------------------------------------ rows

    private TextView header(LinearLayout block, String title) {
        LinearLayout h = U.row(this);
        h.setGravity(Gravity.BOTTOM);
        h.setPadding(V.dp(EDGE), 0, V.dp(EDGE), 0);
        h.addView(V.text(this, title, 12, 700, V.TEXT));
        TextView extra = V.text(this, "", 9, 400, U.alpha(V.TEXT, 0.6f));
        h.addView(extra, lp(U.WRAP, U.WRAP, 7, 0, 0, 1));
        block.addView(h);
        return extra;
    }

    private LinearLayout row(LinearLayout block, float spacing) {
        HorizontalScrollView hs = new AnchoredRow(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setHorizontalFadingEdgeEnabled(false);
        hs.setFocusable(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        LinearLayout r = U.row(this);
        r.setPadding(V.dp(EDGE), V.dp(12), V.dp(EDGE), V.dp(14));
        r.setClipChildren(false);
        r.setTag(spacing);
        hs.addView(r, new FrameLayout.LayoutParams(U.WRAP, U.WRAP));
        block.addView(hs, new LinearLayout.LayoutParams(U.MATCH, U.WRAP));
        return r;
    }

    private void buildContinue(LinearLayout col) {
        cwBlock = U.col(this);
        LinearLayout h = U.row(this);
        h.setGravity(Gravity.BOTTOM);
        h.setPadding(V.dp(EDGE), 0, V.dp(EDGE), 0);
        h.addView(V.text(this, "Continue watching", 12, 700, V.TEXT));
        cwCount = V.text(this, "", 9, 400, U.alpha(V.TEXT, 0.6f));
        h.addView(cwCount, lp(U.WRAP, U.WRAP, 7, 0, 0, 1));
        cwTonight = V.text(this, "", 9, 400, U.alpha(V.TEXT, 0.6f));
        h.addView(cwTonight, lp(U.WRAP, U.WRAP, 7, 0, 0, 1));
        cwBlock.addView(h);
        cwRow = row(cwBlock, 11);
        cwBlock.addView(space(8));
        col.addView(cwBlock, new LinearLayout.LayoutParams(U.MATCH, U.WRAP));
        cwBlock.setVisibility(View.GONE);
    }

    private void buildServices(LinearLayout col) {
        LinearLayout block = U.col(this);
        header(block, "Streaming services").setText("on Nuvio");
        svcRow = row(block, 12);
        col.addView(block, new LinearLayout.LayoutParams(U.MATCH, U.WRAP));
    }

    private void buildApps(LinearLayout col) {
        LinearLayout block = U.col(this);
        header(block, "Apps");
        appsRow = row(block, 10);
        col.addView(block, new LinearLayout.LayoutParams(U.MATCH, U.WRAP));
    }

    private void buildAiPicks(LinearLayout col) {
        aiBlock = U.col(this);
        aiSub = header(aiBlock, "AI Recommendations");
        aiSub.setText("Personalized from your watching \u00b7 Movies & Series");
        aiRow = row(aiBlock, 14);
        col.addView(aiBlock, new LinearLayout.LayoutParams(U.MATCH, U.WRAP));
    }

    private void addToRow(LinearLayout r, View v) {
        float sp = (Float) r.getTag();
        if (v.getId() == View.NO_ID) v.setId(View.generateViewId());
        LinearLayout.LayoutParams p = v.getLayoutParams() instanceof LinearLayout.LayoutParams
                ? (LinearLayout.LayoutParams) v.getLayoutParams()
                : new LinearLayout.LayoutParams(U.WRAP, U.WRAP);
        p.rightMargin = V.dp(sp);
        r.addView(v, p);
    }

    private void fillRows() {
        if (cwRow == null) return;
        boolean hadFocus = getCurrentFocus() != null && ui.hasFocus();
        fillContinue();
        fillServices();
        fillApps();
        fillAiPicks();
        defaultFocusId = cwRow.getChildCount() > 0 ? cwRow.getChildAt(0).getId()
                : svcRow.getChildCount() > 0 ? svcRow.getChildAt(0).getId()
                : appsRow.getChildCount() > 0 ? appsRow.getChildAt(0).getId() : View.NO_ID;
        if (!hadFocus || (!firstFocusDone && !apps.isEmpty())) {
            focusDefault();
            if (!apps.isEmpty()) firstFocusDone = true;
        }
    }

    private void focusDefault() {
        if (defaultFocusId == View.NO_ID) return;
        final View v = findViewById(defaultFocusId);
        if (v != null) {
            showPage(homePage(), activePage != homePage(), v);
            v.post(() -> {
                ViewGroup p = (ViewGroup) v.getParent();
                if (p != null && p.getParent() instanceof HorizontalScrollView) ((HorizontalScrollView) p.getParent()).smoothScrollTo(0, 0);
            });
        }
    }

    // --- continue watching (from Nuvio's own Continue Watching list)

    private void fillContinue() {
        cwRow.removeAllViews();
        cwItems.clear();
        if (nuvio != null) for (Nuvio.Item it : nuvio.continueWatching) { if (cwItems.size() < 12) cwItems.add(it); }
        cwBlock.setVisibility(cwItems.isEmpty() ? View.GONE : View.VISIBLE);
        if (heroHost != null) heroHost.setVisibility(cwItems.isEmpty() ? View.GONE : View.VISIBLE);
        if (cwItems.isEmpty() && activePage == 0) {
            showPage(1, false, firstChild(svcRow));
        }
        int queued = 0;
        for (int i = 0; i < cwItems.size(); i++) {
            final Nuvio.Item it = cwItems.get(i);
            final int idx = i;
            long left = it.durationMs > 0 ? Math.max(0, it.durationMs - it.positionMs) : 0;
            queued += left / 60000;
            LinearLayout p = V.pill(this, 54, 6, 17);
            p.setBackground(V.frosted(p, 27, 0.35f));
            FrameLayout thumb = new FrameLayout(this);
            thumb.setBackground(V.shape(0x1AFFFFFF, 21, 0));
            V.round(thumb, -1);
            ImageView iv = V.image(this, ImageView.ScaleType.CENTER_CROP);
            thumb.addView(iv, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
            Img.load(this, Img.sized(it.cardArt(), "w500"), V.dp(80), b -> { if (b != null) iv.setImageBitmap(b); });
            if (it.progress() > 0) {
                View shadeV = Ui.gradient(this, GradientDrawable.Orientation.TOP_BOTTOM, 0x00000000, 0x8C000000);
                thumb.addView(shadeV, U.flp(U.MATCH, V.dp(14), Gravity.BOTTOM));
                FrameLayout bar = new FrameLayout(this);
                bar.setBackground(V.shape(0x59FFFFFF, 2, 0));
                View fill = new View(this);
                fill.setBackground(V.shape(V.accent(), 2, 0));
                fill.setPivotX(0);
                fill.setScaleX(it.progress());
                bar.addView(fill, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
                FrameLayout.LayoutParams blp = U.flp(U.MATCH, V.dp(2), Gravity.BOTTOM);
                blp.setMargins(V.dp(13), 0, V.dp(13), V.dp(5));
                thumb.addView(bar, blp);
            }
            p.addView(thumb, new LinearLayout.LayoutParams(V.dp(74), V.dp(42)));
            LinearLayout tx = U.col(this);
            TextView t = V.text(this, it.title, 12, 700, V.TEXT);
            V.ellipsize(t);
            String sub = !TextUtils.isEmpty(it.episode) ? it.episode : remainingLine(it);
            TextView s = V.dim(V.text(this, sub == null ? "Movie" : sub, 9.5f, 500, V.TEXT), 0.72f);
            V.ellipsize(s);
            // Fixed width from the longer line (wrap_content cut titles short on this TV).
            int tw = (int) Math.ceil(Math.max(t.getPaint().measureText(t.getText().toString()),
                    s.getPaint().measureText(s.getText().toString()))) + V.dp(2);
            tw = Math.min(tw, V.dp(220));
            tx.addView(t, new LinearLayout.LayoutParams(tw, U.WRAP));
            tx.addView(s, lp(tw, U.WRAP, 0, 3, 0, 0));
            p.addView(tx, lp(U.WRAP, U.WRAP, 10, 0, 0, 0));
            final float r = 27;
            p.setOnFocusChangeListener((v, has) -> {
                V.stylePill(p, has, r, 0.35f, null);
                if (has) {
                    cwCount.setText(cwItems.size() > 1 ? (idx + 1) + " of " + cwItems.size() : "");
                    showItem(it, "Continue");
                }
            });
            p.setOnClickListener(v -> Nuvio.open(this, it));
            addToRow(cwRow, p);
        }
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        cwTonight.setText((hour >= 17 || hour < 3) && queued >= 10 ? "·  Tonight · about " + Nuvio.duration(queued * 60000L) + " to catch up" : "");
        wirePageFocus();
        prefetchContinueLogos();
    }

    /** Ensure 1-press D-pad Down from Continue watching jumps smoothly to Streaming services (and Up back). */
    private void wirePageFocus() {
        if (cwRow == null || svcRow == null) return;
        int firstSvc = svcRow.getChildCount() > 0 ? svcRow.getChildAt(0).getId() : View.NO_ID;
        int firstCw = cwRow.getChildCount() > 0 ? cwRow.getChildAt(0).getId() : View.NO_ID;
        for (int i = 0; i < cwRow.getChildCount(); i++) {
            cwRow.getChildAt(i).setNextFocusDownId(firstSvc);
        }
        for (int i = 0; i < svcRow.getChildCount(); i++) {
            svcRow.getChildAt(i).setNextFocusUpId(firstCw);
        }
    }

    /** Smoothly upgrades the active Home hero background & logo once BetterPosters resolves HD artwork. */
    private void applyBetterPosterArt(final Object k, final String artUrl, final String logoUrl) {
        if (!cwHeroVisible || k == null || !k.equals(heroKey)) return;
        final int token = heroToken;
        if (!TextUtils.isEmpty(logoUrl)) {
            Img.load(this, logoUrl, V.dp(480), bm -> {
                if (token != heroToken || !cwHeroVisible || !k.equals(heroKey) || bm == null) return;
                heroLogo.setImageBitmap(bm);
                heroLogo.setVisibility(View.VISIBLE);
                heroTitle.setVisibility(View.GONE);
            });
        }
        if (!TextUtils.isEmpty(artUrl)) {
            Img.load(this, artUrl, WALL_W, bm -> {
                if (token != heroToken || !cwHeroVisible || !k.equals(heroKey) || bm == null) return;
                if (wall != null) {
                    wall.show(bm);
                    wall.animate().cancel();
                    wall.animate().alpha(1f).setDuration(260).start();
                }
                currentHeroBm = bm;
                lastPage1Bm = bm;
                Glass.setBackdrop(bm);
                U.IO.execute(() -> {
                    final Integer c = (artMode() && prefs.getBoolean("art_colours", true)) ? ArtColor.extract(bm) : null;
                    final Integer glow = c == null ? null : ArtColor.asGlow(c);
                    U.MAIN.post(() -> {
                        lastPage1Glow = glow;
                        refreshPage2Bg();
                        if (token != heroToken || !cwHeroVisible) return;
                        if (shade != null) shade.setBlurred(bm, V.BG, glow, heroBlackTint());
                        if (c != null) setAccent(c);
                    });
                });
            });
        }
    }

    /** Enriches Continue Watching items via StrayBer/nuvio-better-posters-addon (HD backgrounds + PNG logos). */
    private void prefetchContinueLogos() {
        if (cwItems.isEmpty()) return;
        final List<Nuvio.Item> batch = new ArrayList<>();
        for (int i = 0; i < Math.min(8, cwItems.size()); i++) batch.add(cwItems.get(i));
        final Context app = getApplicationContext();
        U.IO.execute(() -> {
            for (final Nuvio.Item it : batch) {
                boolean updated = BetterPosters.enrichItemSync(it);
                if (TextUtils.isEmpty(it.logo) && !TextUtils.isEmpty(Streaming.tmdbKey(app))) {
                    String l = Streaming.tmdbLogo(app, it);
                    if (!TextUtils.isEmpty(l)) { it.logo = l; updated = true; }
                }
                if (updated) {
                    final Object k = it.key();
                    final String artUrl = Img.sized(it.art(), "w1280");
                    final String logoUrl = it.logo;
                    U.MAIN.post(() -> applyBetterPosterArt(k, artUrl, logoUrl));
                }
            }
        });
    }

    private String remainingLine(Nuvio.Item it) {
        if (it.durationMs <= 0) return it.meta();
        long left = Math.max(0, it.durationMs - it.positionMs);
        return Nuvio.duration(left) + " left";
    }

    private void showItem(Nuvio.Item it, String label) {
        setContinueHeroVisible(true);
        String remaining = null;
        if (it.durationMs > 0) {
            long left = Math.max(0, it.durationMs - it.positionMs);
            remaining = Nuvio.duration(left) + " left";
        }
        String logo = it.logo;
        final Object k = it.key();
        setHero(k, "", it.title, logo, null, it.progress(), remaining, Img.sized(it.art(), "w1280"));
        U.IO.execute(() -> {
            boolean updated = BetterPosters.enrichItemSync(it);
            if (TextUtils.isEmpty(it.logo) && !TextUtils.isEmpty(Streaming.tmdbKey(getApplicationContext()))) {
                String l = Streaming.tmdbLogo(getApplicationContext(), it);
                if (!TextUtils.isEmpty(l)) { it.logo = l; updated = true; }
            }
            if (updated) {
                final String artUrl = Img.sized(it.art(), "w1280");
                final String logoUrl = it.logo;
                U.MAIN.post(() -> applyBetterPosterArt(k, artUrl, logoUrl));
            }
        });
    }

    // --- streaming services (Nuvio Personalized folders)

    private void fillServices() {
        svcRow.removeAllViews();
        int th = V.dp(63), tw = V.dp(112);
        addLiveTile(tw, th);
        for (final Streaming.Service sv : Streaming.ALL) {
            final V.GlowCard t = new V.GlowCard(this, 12);
            t.setLayoutParams(new LinearLayout.LayoutParams(tw, th));
            t.setCardBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[] {U.mix(sv.color, 0xFF000000, 0.55f), 0xFF08090C}));
            final TextView name = V.text(this, sv.name, 12, 800, V.TEXT);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(2);
            t.body.addView(name, U.flp(U.MATCH, U.WRAP, Gravity.CENTER, 4, 0, 4, 0));
            final ImageView cover = V.image(this, ImageView.ScaleType.CENTER_CROP);
            t.body.addView(cover, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
            Img.load(this, sv.cover, tw, b -> { if (b != null) { cover.setImageBitmap(b); name.setVisibility(View.GONE); } });
            final ImageView gif = V.image(this, ImageView.ScaleType.CENTER_CROP);
            gif.setAlpha(0f);
            t.body.addView(gif, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
            t.setContentDescription(sv.name);
            t.setOnFocusChangeListener((v, has) -> {
                t.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f)
                        .setDuration(170).setInterpolator(new DecelerateInterpolator()).start();
                t.setGlowFocused(has);
                if (has) {
                    setContinueHeroVisible(false);
                    snapToPage(page2);
                    playGif(t.body, gif, Streaming.gif(sv.key), tw, th);
                } else if (gifHost == t.body) {
                    stopGif();
                }
            });
            t.setOnClickListener(v -> openService(sv.key));
            addToRow(svcRow, t);
        }
        wirePageFocus();
    }

    private void addLiveTile(int tw, int th) {
        final V.GlowCard t = new V.GlowCard(this, 12);
        t.setLayoutParams(new LinearLayout.LayoutParams(tw, th));
        t.setCardBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {0xFF7A1420, 0xFF1A0A0E}));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        col.setPadding(V.dp(14), 0, V.dp(10), 0);
        TextView dot = V.caps(this, "● Live", 8.5f, 0xFFFF6B6B);
        dot.setSingleLine(true);
        col.addView(dot, new LinearLayout.LayoutParams(-2, -2));
        TextView name = V.text(this, "TV Guide", 13, 800, V.TEXT);
        name.setSingleLine(true);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-2, -2);
        np.topMargin = V.dp(2);
        col.addView(name, np);
        t.body.addView(col, new FrameLayout.LayoutParams(tw, th, Gravity.CENTER));
        t.setContentDescription("Live TV guide");
        t.setOnFocusChangeListener((v, has) -> {
            t.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f)
                    .setDuration(170).setInterpolator(new DecelerateInterpolator()).start();
            t.setGlowFocused(has);
            if (has) {
                stopGif();
                setContinueHeroVisible(false);
                snapToPage(page2);
            }
        });
        t.setOnClickListener(v -> startActivity(new Intent(this, GuideActivity.class)));
        addToRow(svcRow, t);
    }

    private void playGif(final View host, final ImageView target, String url, int w, int h) {
        stopGif();
        gifHost = host;
        if (url == null) return;
        Anim.load(this, url, w, h, d -> {
            if (gifHost != host || !host.hasFocus() || d == null) return;
            target.setImageDrawable(d);
            if (d instanceof AnimatedImageDrawable) { gifPlaying = (AnimatedImageDrawable) d; gifPlaying.start(); }
            target.animate().alpha(1f).setDuration(220).start();
        });
    }

    private void stopGif() {
        if (gifPlaying != null) { try { gifPlaying.stop(); } catch (Throwable ignored) {} gifPlaying = null; }
        if (gifHost != null) {
            View g = ((ViewGroup) gifHost).getChildAt(2);
            if (g instanceof ImageView) { g.animate().alpha(0f).setDuration(150).start(); final ImageView gi = (ImageView) g; g.postDelayed(() -> { if (gifHost == null || gifHost != gi.getParent()) gi.setImageDrawable(null); }, 200); }
        }
        gifHost = null;
    }

    private void openService(String key) {
        Streaming.Service s = Streaming.find(key);
        if (!Streaming.canBrowse(this, s)) { Apps.launchPackage(this, U.NUVIO); return; }
        startActivity(new Intent(this, ServiceActivity.class).putExtra("service", key));
    }

    // --- apps (pinned) + All apps

    private void fillApps() {
        appsRow.removeAllViews();
        for (final Apps.App a : pinned()) {
            LinearLayout p = V.pill(this, 42, 6, 16);
            ImageView ic = V.image(this, ImageView.ScaleType.CENTER_CROP);
            ic.setImageDrawable(a.icon);
            ic.setBackground(V.shape(V.GLASS_STRONG, 15, 0));
            V.circle(ic);
            p.addView(ic, new LinearLayout.LayoutParams(V.dp(30), V.dp(30)));
            p.addView(V.text(this, a.label, 11.5f, 600, V.TEXT), lp(U.WRAP, U.WRAP, 10, 0, 0, 0));
            p.setContentDescription(a.label);
            p.setOnFocusChangeListener((v, has) -> {
                V.stylePill(p, has, 21, null);
                if (has) { stopGif(); setContinueHeroVisible(false); snapToPage(page2); }
            });
            p.setOnClickListener(v -> Apps.launch(this, a));
            p.setOnLongClickListener(v -> { appMenu(a); return true; });
            addToRow(appsRow, p);
        }
        LinearLayout all = V.pill(this, 42, 6, 18);
        FrameLayout dot = new FrameLayout(this);
        dot.setBackground(V.shape(0x24FFFFFF, 15, 0));
        Icon g = new Icon(this, Icon.GRID4);
        dot.addView(g, U.flp(V.dp(13), V.dp(13), Gravity.CENTER));
        all.addView(dot, new LinearLayout.LayoutParams(V.dp(30), V.dp(30)));
        all.addView(V.text(this, "All apps", 11.5f, 600, V.TEXT), lp(U.WRAP, U.WRAP, 10, 0, 0, 0));
        V.tint(all, V.TEXT);
        all.setOnFocusChangeListener((v, has) -> {
            V.stylePill(all, has, 21, null);
            if (has) { stopGif(); setContinueHeroVisible(false); snapToPage(page2); }
        });
        all.setOnClickListener(v -> startActivity(new Intent(this, AllAppsActivity.class)));
        addToRow(appsRow, all);
    }

    /** Pinned apps: your own pins first, otherwise your most-used apps (Nuvio always first). */
    private List<Apps.App> pinned() {
        List<Apps.App> out = new ArrayList<>();
        for (Apps.App a : apps) if (prefs.getBoolean("pin_" + a.pkg, false)) out.add(a);
        if (out.size() < 3) {
            for (Apps.App a : Apps.favourites(this, apps, 7)) {
                if (out.size() >= 7) break;
                if (!out.contains(a)) out.add(a);
            }
        }
        return out;
    }

    private void appMenu(final Apps.App a) {
        final boolean pinnedNow = prefs.getBoolean("pin_" + a.pkg, false);
        final String[] items = {pinnedNow ? "Unpin from Home" : "Pin to Home", "Hide from Home", "App info"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(a.label)
                .setItems(items, (d, which) -> {
                    if (which == 0) prefs.edit().putBoolean("pin_" + a.pkg, !pinnedNow).apply();
                    else if (which == 1) prefs.edit().putBoolean("hide_" + a.pkg, true).putBoolean("pin_" + a.pkg, false).apply();
                    else Apps.start(this, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)));
                })
                .show();
    }

    // --- AI recommendations (personalized from Continue Watching + TMDB, opens in Nuvio)

    private void fillAiPicks() {
        if (aiRow == null) return;
        aiRow.removeAllViews();
        List<AiPicks.Pick> list = !aiData.isEmpty() ? aiData : AiPicks.cached();
        if (list == null || list.isEmpty()) {
            aiSub.setText(TextUtils.isEmpty(Streaming.tmdbKey(this))
                    ? "Add a TMDB key in Settings to unlock AI picks"
                    : "Curating movies & series from your watch history\u2026");
            return;
        }
        aiSub.setText(cwItems.isEmpty()
                ? "Trending movies & series \u00b7 opens in Nuvio"
                : "Tailored from your watching \u00b7 Movies & Series");

        // Larger 16:9 widescreen cards sized so exactly 3 cards fit cleanly across the viewport
        int cw = Math.round((U.W - V.dp(EDGE * 2) - V.dp(14) * 2) / 3f);
        int ch = Math.round(cw * 9f / 16f);
        for (final AiPicks.Pick p : list) {
            final Nuvio.Item it = p.item;
            final V.GlowCard card = new V.GlowCard(this, 14);
            card.setLayoutParams(new LinearLayout.LayoutParams(cw, ch));
            card.setCardBackgroundColor(0xFF151822);

            final ImageView iv = V.image(this, ImageView.ScaleType.CENTER_CROP);
            card.body.addView(iv, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
            Img.load(this, Img.sized(it.cardArt(), "w780"), cw, b -> { if (b != null) iv.setImageBitmap(b); });

            // Bottom dark scrim for legible text
            View scrimV = Ui.gradient(this, GradientDrawable.Orientation.TOP_BOTTOM, 0x00000000, 0xEC08090D);
            card.body.addView(scrimV, U.flp(U.MATCH, V.dp(106), Gravity.BOTTOM));

            // Top-left frosted type/rating chip
            String chipTxt = ("series".equals(it.type) ? "SERIES" : "MOVIE")
                    + (!TextUtils.isEmpty(it.rating) ? "  " + it.rating : "");
            TextView chip = V.caps(this, chipTxt, 8.5f, V.TEXT);
            chip.setSingleLine(true);
            chip.setPadding(V.dp(8), V.dp(3), V.dp(8), V.dp(3));
            chip.setBackground(V.frosted(chip, 8));
            FrameLayout.LayoutParams clp = U.flp(U.WRAP, U.WRAP, Gravity.TOP | Gravity.START);
            clp.setMargins(V.dp(12), V.dp(11), 0, 0);
            card.body.addView(chip, clp);

            // Bottom title + genre/year + personalized reason
            LinearLayout tx = U.col(this);
            tx.setPadding(V.dp(14), 0, V.dp(14), V.dp(12));
            TextView titleTv = V.text(this, it.title, 15, 800, V.TEXT);
            V.ellipsize(titleTv);
            tx.addView(titleTv);
            String sub = !TextUtils.isEmpty(it.year) && !TextUtils.isEmpty(it.genre)
                    ? it.year + " \u00b7 " + it.genre
                    : (!TextUtils.isEmpty(it.genre) ? it.genre : (it.year == null ? "" : it.year));
            TextView subTv = V.dim(V.text(this, sub, 10.5f, 500, V.TEXT), 0.8f);
            V.ellipsize(subTv);
            tx.addView(subTv, lp(U.MATCH, U.WRAP, 0, 2, 0, 0));
            if (!TextUtils.isEmpty(p.reason)) {
                TextView rTv = V.text(this, p.reason, 9.5f, 600, V.accent());
                V.ellipsize(rTv);
                tx.addView(rTv, lp(U.MATCH, U.WRAP, 0, 3, 0, 0));
            }
            card.body.addView(tx, U.flp(U.MATCH, U.WRAP, Gravity.BOTTOM));

            card.setContentDescription(it.title);
            card.setOnFocusChangeListener((v, has) -> {
                card.animate().scaleX(has ? 1.045f : 1f).scaleY(has ? 1.045f : 1f)
                        .setDuration(160).setInterpolator(new DecelerateInterpolator()).start();
                card.setGlowFocused(has);
                if (has) {
                    stopGif();
                    setContinueHeroVisible(false);
                    snapToPage(page2);
                    if (aiSub != null) aiSub.setText(p.reason + " \u00b7 opens in Nuvio");
                }
            });
            card.setOnClickListener(v -> Streaming.open(this, it));
            card.setOnLongClickListener(v -> {
                boolean added = WatchlistStore.toggleLocal(this, it);
                Toast.makeText(this, (added ? "Saved to " : "Removed from ") + "My Watchlist: " + it.title, Toast.LENGTH_SHORT).show();
                return true;
            });
            addToRow(aiRow, card);
        }
    }

    private void showAiPick(AiPicks.Pick p) {
        Nuvio.Item it = p.item;
        String meta = it.meta();
        String line = !TextUtils.isEmpty(meta) && !TextUtils.isEmpty(it.desc)
                ? meta + "  \u00b7  " + it.desc
                : (!TextUtils.isEmpty(meta) ? meta : it.desc);
        final Object k = "ai:" + it.type + ":" + it.tmdbId;
        setHero(k, "AI Pick  \u00b7  " + p.reason, it.title, it.logo,
                line, 0, null, Img.sized(it.art(), "w1280"));
        if (TextUtils.isEmpty(it.logo) && it.tmdbId > 0) {
            U.IO.execute(() -> {
                String l = Streaming.tmdbLogo(getApplicationContext(), it);
                if (l != null) U.MAIN.post(() -> {
                    it.logo = l;
                    if (k.equals(heroKey)) Img.load(this, l, V.dp(420), bm -> {
                        if (bm != null && k.equals(heroKey)) {
                            heroLogo.setImageBitmap(bm);
                            heroLogo.setVisibility(View.VISIBLE);
                            heroTitle.setVisibility(View.GONE);
                        }
                    });
                });
            });
        }
    }

    private View focusRing() {
        View ring = new View(this);
        GradientDrawable rg = V.shape(0, 12, 0);
        rg.setStroke(V.dp(2), V.TEXT);
        ring.setBackground(new android.graphics.drawable.InsetDrawable(rg, V.dp(1)));
        ring.setAlpha(0f);
        return ring;
    }

    private void loadAiPicks() {
        AiPicks.load(this, cwItems, picks -> {
            aiData = picks != null ? picks : new ArrayList<>();
            fillAiPicks();
        });
    }

    // ================================================================== data

    private void loadApps() {
        U.IO.execute(() -> {
            final List<Apps.App> list = Apps.load(getApplicationContext());
            U.MAIN.post(() -> { apps = list; fillRows(); });
        });
    }

    private void loadNuvio() {
        nuvioAt = System.currentTimeMillis();
        final boolean fill = prefs.getBoolean(U.P_HERO_FILL, true);
        U.IO.execute(() -> {
            final Nuvio.Result r = Nuvio.load(getApplicationContext(), fill);
            U.MAIN.post(() -> {
                nuvio = r;
                View f = getCurrentFocus();
                boolean onCw = f != null && f.getParent() == cwRow;
                fillContinue();
                loadAiPicks();
                defaultFocusId = cwRow.getChildCount() > 0 ? cwRow.getChildAt(0).getId()
                        : svcRow.getChildCount() > 0 ? svcRow.getChildAt(0).getId() : defaultFocusId;
                if (onCw || getCurrentFocus() == null || (!cwFocusedOnce && cwRow.getChildCount() > 0)) {
                    if (cwRow.getChildCount() > 0) cwFocusedOnce = true;
                    focusDefault();
                }
            });
        });
    }

    private void loadWeather() {
        if (!prefs.getBoolean("weather", true)) { weatherIcon.setVisibility(View.GONE); weatherText.setText(""); return; }
        U.IO.execute(() -> {
            try {
                double lat = Double.longBitsToDouble(prefs.getLong("wx_lat", Double.doubleToLongBits(Double.NaN)));
                double lon = Double.longBitsToDouble(prefs.getLong("wx_lon", Double.doubleToLongBits(Double.NaN)));
                if (Double.isNaN(lat)) {
                    JSONObject loc = new JSONObject(Http.get("https://ipapi.co/json/"));
                    lat = loc.getDouble("latitude");
                    lon = loc.getDouble("longitude");
                    prefs.edit().putLong("wx_lat", Double.doubleToLongBits(lat)).putLong("wx_lon", Double.doubleToLongBits(lon))
                            .putString("wx_city", loc.optString("city")).apply();
                }
                JSONObject w = new JSONObject(Http.get("https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                        + "&current=temperature_2m,weather_code,is_day")).getJSONObject("current");
                final int temp = (int) Math.round(w.getDouble("temperature_2m"));
                final int code = w.optInt("weather_code");
                final boolean day = w.optInt("is_day", 1) == 1;
                U.MAIN.post(() -> {
                    weatherIcon.setType(code >= 51 ? Icon.RAIN : code >= 2 ? Icon.CLOUD : day ? Icon.SUN : Icon.MOON);
                    weatherIcon.setVisibility(View.VISIBLE);
                    weatherText.setText(temp + "°");
                });
            } catch (Throwable ignored) {}
        });
    }

    // ================================================================== background

    private void configurePlayer() {
        if (player == null) return;
        player.configure(Scene.rotation(this), prefs.getInt(U.P_SCENE_SECS, 30),
                prefs.getBoolean(U.P_LIFT, true), prefs.getBoolean(U.P_SOUND, false));
    }

    private void startBackground() {
        if (player != null) {
            if (player.count() == 0) configurePlayer();
            player.start(coldStart && prefs.getBoolean(U.P_START_MARS, true));
            coldStart = false;
        }
        if (wall != null) wall.resume();
        loadNuvio();
    }

    // ================================================================== ambient

    private void enterAmbient() {
        if (ambient) return;
        ambient = true;
        stopGif();
        ui.animate().cancel();
        ui.animate().alpha(0f).setDuration(900).withLayer().start();
        shade.animate().alpha(0.35f).setDuration(900).start();
        if (player != null) player.animateLift(0f);
        if (ambientSaver != null) {
            ambientSaver.setVisibility(View.VISIBLE);
            ambientSaver.setAlpha(0f);
            ambientSaver.bringToFront();
            ambientSaver.start();
            ambientSaver.animate().cancel();
            ambientSaver.animate().alpha(1f).setDuration(750).start();
        }
    }

    private void exitAmbient(boolean animate) {
        ambient = false;
        int d = animate ? 420 : 0;
        if (ambientSaver != null) {
            ambientSaver.animate().cancel();
            ambientSaver.stop();
            ambientSaver.setAlpha(0f);
            ambientSaver.setVisibility(View.GONE);
        }
        ui.animate().cancel();
        ui.animate().alpha(1f).setDuration(d).withLayer().start();
        hero.setAlpha(cwHeroVisible ? 1f : 0f);
        shade.animate().alpha(cwHeroVisible ? 1f : 0f).setDuration(d).start();
        if (player != null) player.animateLift(1f);
        if (getCurrentFocus() == null) focusDefault();
    }

    // ================================================================== top bar data

    private void updateClock() {
        if (clock == null) return;
        clock.setText(DateFormat.getTimeFormat(this).format(new Date()));
    }

    private boolean nextDnsOn() {
        try {
            String m = Settings.Global.getString(getContentResolver(), "private_dns_mode");
            String h = Settings.Global.getString(getContentResolver(), "private_dns_specifier");
            return "hostname".equals(m) && h != null && h.length() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private void updatePrivacy() {
        if (privacyIcon == null) return;
        boolean on = nextDnsOn();
        privacyIcon.setType(on ? Icon.SHIELD : Icon.SHIELD_OFF);
    }

    private String privacyMessage() {
        if (!nextDnsOn()) return "Ad and tracker blocking is off.";
        String h = Settings.Global.getString(getContentResolver(), "private_dns_specifier");
        return "Encrypted DNS through " + (h != null && h.contains("nextdns") ? "NextDNS" : h) + ": ads and trackers are blocked before they load.";
    }

    private void updateNetwork() {
        if (wifiIcon == null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null) { wifiIcon.setType(Icon.WIFI_OFF); return; }
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) { wifiIcon.setType(Icon.ETHERNET); return; }
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            WifiInfo wi = wm.getConnectionInfo();
            int level = wi == null ? 0 : WifiManager.calculateSignalLevel(wi.getRssi(), 5);
            wifiIcon.setType(Icon.WIFI);
            wifiIcon.setLevel(Math.max(1, level));
        } catch (Throwable t) {
            wifiIcon.setType(Icon.WIFI);
        }
    }

    private void registerReceivers() {
        if (receiversOn) return;
        receiversOn = true;
        IntentFilter tf = new IntentFilter();
        tf.addAction(Intent.ACTION_TIME_TICK);
        tf.addAction(Intent.ACTION_TIME_CHANGED);
        tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeRx, tf);
        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        registerReceiver(pkgRx, pf);
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) { U.MAIN.post(HomeActivity.this::updateNetwork); }
                @Override public void onLost(Network network) { U.MAIN.post(HomeActivity.this::updateNetwork); }
                @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities c) { U.MAIN.post(HomeActivity.this::updateNetwork); }
            };
            cm.registerDefaultNetworkCallback(netCb);
        } catch (Throwable ignored) {}
    }

    private void unregisterReceivers() {
        if (!receiversOn) return;
        receiversOn = false;
        try { unregisterReceiver(timeRx); } catch (Throwable ignored) {}
        try { unregisterReceiver(pkgRx); } catch (Throwable ignored) {}
        try { if (netCb != null) ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb); } catch (Throwable ignored) {}
        netCb = null;
    }

    // ================================================================== actions

    private String profileName() {
        String n = prefs == null ? "" : prefs.getString(U.P_NAME, "");
        return TextUtils.isEmpty(n) ? "Maneesh" : n.trim();
    }

    private void updateProfileLabel() {
        if (profileText == null) return;
        String name = profileName();
        profileText.setText(name);
        int w = (int) Math.ceil(profileText.getPaint().measureText(name)) + V.dp(6);
        ViewGroup.LayoutParams p = profileText.getLayoutParams();
        if (p != null) { p.width = w; profileText.setLayoutParams(p); }
    }

    private void openMusic() {
        if (Apps.launchPackage(this, "com.music.bitchord.tv")) return;
        if (Apps.launchPackage(this, "com.google.android.youtube.tvmusic")) return;
        if (Apps.launchPackage(this, "com.google.android.youtube.tv")) return;
        Toast.makeText(this, "Install BitChord TV to open Music", Toast.LENGTH_SHORT).show();
    }

    private void openSetting(String action) {
        if (!Apps.start(this, new Intent(action))) Apps.start(this, new Intent(Settings.ACTION_SETTINGS));
    }

    private void openProjectorSettings() {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setComponent(new ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings"));
        if (!Apps.start(this, i)) openSetting(Settings.ACTION_SETTINGS);
    }

    private void openHdmi() {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setComponent(new ComponentName("com.xgimi.xhplayer", "com.xgimi.xhplayer.InputActivity"));
        if (Apps.start(this, i)) return;
        try {
            TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
            if (tim != null) for (TvInputInfo info : tim.getTvInputList()) {
                if (info.isPassthroughInput() && info.getType() == TvInputInfo.TYPE_HDMI) {
                    if (Apps.start(this, new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.getId())))) return;
                }
            }
        } catch (Throwable ignored) {}
        Toast.makeText(this, "Couldn't open the HDMI input", Toast.LENGTH_SHORT).show();
    }

    /**
     * Rows scroll so the focused card always sits at the left margin (like Google TV / Apple TV),
     * so nothing is ever pushed against the screen edge where the focus ring and scale get clipped.
     */
    static final class AnchoredRow extends HorizontalScrollView {
        AnchoredRow(Context c) { super(c); setSmoothScrollingEnabled(true); }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) {
            if (getChildCount() == 0) return 0;
            int max = Math.max(0, getChildAt(0).getWidth() - getWidth());
            int target = Math.max(0, Math.min(max, r.left - V.dp(EDGE)));
            return target - getScrollX();
        }
    }

    /**
     * Full-screen vertical scroll container for the 4 snapped full-viewport pages:
     * Page 1 (Continue watching) -> Page 2 (Streaming/Apps/AI) -> Page 3 (Real Madrid Hero) -> Page 4 (Tables & Sports Hub).
     * Returns 0 from default focus-scroll so exact snapToPage() transitions stay silky-smooth with zero jitter.
     */
    final class AnchoredColumn extends ScrollView {
        AnchoredColumn(Context c) { super(c); setSmoothScrollingEnabled(true); }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) {
            return 0;
        }
    }
}
