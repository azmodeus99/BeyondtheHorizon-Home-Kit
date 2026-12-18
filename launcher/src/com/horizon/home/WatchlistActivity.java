package com.horizon.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * My Watchlist page — mirrors ServiceActivity's exact spotlight + rows layout:
 *  - Top-left: <Heart icon> My Watchlist (with source subtitle)
 *  - Top-right: Home-style glass pills (Trakt Connect/Account, Open Nuvio, Refresh)
 *  - Spotlight backdrop + official TMDB title logo + synopsis on top half
 *  - Poster rows below (Saved Movies, Saved Series, Continue Watching on Nuvio), opening directly in Nuvio
 */
public class WatchlistActivity extends Activity {
    private static final float EDGE = 48, TOP_H = 292, BACK_W = 640;

    private int loadToken;
    private final ImageView[] back = new ImageView[2];
    private int backFront = -1;
    private LinearLayout info, grid, topActions;
    private TextView subBadge, traktPillText;
    private ImageView titleLogo;
    private TextView kicker, titleText, meta, desc, status;
    private ScrollView scroll;
    private List<Nuvio.Item> items = new ArrayList<>();
    private List<Streaming.Row> rows = new ArrayList<>();
    private int shown = -1, pending = -1;
    private final Runnable showPending = () -> { if (pending >= 0) show(pending); };
    private volatile boolean pollingAuth;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        U.init(this);
        V.init(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(V.BG);
        getWindow().setBackgroundDrawable(null);

        // Spotlight backdrop: top-right, blended cleanly into the page
        FrameLayout backBox = new FrameLayout(this);
        for (int i = 0; i < 2; i++) {
            back[i] = new ImageView(this);
            back[i].setScaleType(ImageView.ScaleType.CENTER_CROP);
            back[i].setAlpha(0f);
            backBox.addView(back[i], new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
        }
        View fadeL = new View(this);
        fadeL.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] {V.BG, U.alpha(V.BG, 0.75f), U.alpha(V.BG, 0.25f), 0x00000000}));
        backBox.addView(fadeL, U.flp(V.dp(300), U.MATCH, Gravity.START));
        View fadeB = new View(this);
        fadeB.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[] {V.BG, U.alpha(V.BG, 0.6f), 0x00000000}));
        backBox.addView(fadeB, U.flp(U.MATCH, V.dp(110), Gravity.BOTTOM));
        View fadeT = new View(this);
        fadeT.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {U.alpha(V.BG, 0.55f), 0x00000000}));
        backBox.addView(fadeT, U.flp(U.MATCH, V.dp(70), Gravity.TOP));
        root.addView(backBox, U.flp(V.dp(BACK_W), V.dp(TOP_H), Gravity.TOP | Gravity.END));

        // Top-left: <Heart Icon> My Watchlist badge + focused title's logo & synopsis
        info = U.col(this);
        LinearLayout badge = U.row(this);
        FrameLayout heartBox = new FrameLayout(this);
        heartBox.setBackground(V.shape(V.GLASS_STRONG, 15, V.LINE));
        Icon hi = new Icon(this, Icon.HEART);
        hi.setColor(0xFFFF6B8A);
        heartBox.addView(hi, U.flp(V.dp(15), V.dp(15), Gravity.CENTER));
        badge.addView(heartBox, new LinearLayout.LayoutParams(V.dp(30), V.dp(30)));

        LinearLayout bt = U.col(this);
        bt.addView(V.text(this, "My Watchlist", 15, 800, V.TEXT));
        subBadge = V.dim(V.caps(this, "Saved on Nuvio", 7.5f, V.TEXT), 0.65f);
        bt.addView(subBadge);
        badge.addView(bt, lpm(U.WRAP, U.WRAP, 10, 0, 0, 0));
        info.addView(badge);

        kicker = V.caps(this, "MY WATCHLIST", 8.5f, V.accent());
        info.addView(kicker, lpm(U.WRAP, U.WRAP, 0, 24, 0, 0));
        titleLogo = new ImageView(this);
        titleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        titleLogo.setVisibility(View.GONE);
        info.addView(titleLogo, lpm(V.dp(300), V.dp(78), 0, 8, 0, 0));
        titleText = V.text(this, "My Watchlist", 32, 800, V.TEXT);
        titleText.setLetterSpacing(-0.02f);
        titleText.setMaxLines(2);
        titleText.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(titleText, lpm(V.dp(420), U.WRAP, 0, 6, 0, 0));
        meta = V.dim(V.text(this, "", 10.5f, 500, V.TEXT), 0.8f);
        info.addView(meta, lpm(U.WRAP, U.WRAP, 0, 10, 0, 0));
        desc = V.dim(V.text(this, "", 10.5f, 400, V.TEXT), 0.75f);
        desc.setMaxLines(3);
        desc.setEllipsize(TextUtils.TruncateAt.END);
        desc.setLineSpacing(V.dpf(2.5f), 1f);
        info.addView(desc, lpm(V.dp(380), U.WRAP, 0, 8, 0, 0));

        root.addView(info, U.flp(U.WRAP, U.WRAP, Gravity.TOP | Gravity.START, 0, 0, 0, 0));
        FrameLayout.LayoutParams ip = (FrameLayout.LayoutParams) info.getLayoutParams();
        ip.leftMargin = V.dp(EDGE);
        ip.topMargin = V.dp(30);

        // Top-right action bar (exact Home top bar V.pill glass guidelines!)
        buildTopActions(root);

        // Rows container below spotlight
        scroll = new AnchoredScroll(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(false);
        grid = U.col(this);
        grid.setPadding(0, V.dp(6), 0, V.dp(160));
        scroll.addView(grid, new FrameLayout.LayoutParams(U.MATCH, U.WRAP));
        FrameLayout.LayoutParams sp = U.flp(U.MATCH, U.MATCH, Gravity.TOP);
        sp.topMargin = V.dp(TOP_H);
        root.addView(scroll, sp);

        status = V.dim(V.text(this, "Loading your Watchlist\u2026", 11, 500, V.TEXT), 0.75f);
        FrameLayout.LayoutParams stp = U.flp(U.WRAP, U.WRAP, Gravity.TOP | Gravity.START);
        stp.leftMargin = V.dp(EDGE);
        stp.topMargin = V.dp(TOP_H + 20);
        root.addView(status, stp);

        setContentView(root);
        V.unclipAll(grid);
        loadWatchlist(false);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        pollingAuth = false;
    }

    private void buildTopActions(FrameLayout root) {
        topActions = U.row(this);
        topActions.setClipChildren(false);
        topActions.setClipToPadding(false);

        // Trakt Sync pill
        LinearLayout traktPill = V.pill(this, 30, 12, 12);
        traktPillText = V.text(this, traktPillLabel(), 11, 600, V.TEXT);
        traktPillText.setSingleLine(true);
        traktPill.addView(traktPillText, new LinearLayout.LayoutParams(measureWidth(traktPillText, traktPillLabel()), U.WRAP));
        V.tint(traktPill, V.TEXT);
        traktPill.setOnClickListener(v -> openTraktMenu());
        topActions.addView(traktPill, new LinearLayout.LayoutParams(U.WRAP, V.dp(30)));

        // Open Nuvio pill
        LinearLayout nuvioPill = V.pill(this, 30, 12, 12);
        TextView nt = V.text(this, "Open Nuvio", 11, 600, V.TEXT);
        nt.setSingleLine(true);
        nuvioPill.addView(nt, new LinearLayout.LayoutParams(measureWidth(nt, "Open Nuvio"), U.WRAP));
        V.tint(nuvioPill, V.TEXT);
        nuvioPill.setOnClickListener(v -> Apps.launchPackage(this, U.NUVIO));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(U.WRAP, V.dp(30));
        nlp.leftMargin = V.dp(9);
        topActions.addView(nuvioPill, nlp);

        // Refresh pill
        LinearLayout refPill = V.pill(this, 30, 11, 11);
        TextView rt = V.text(this, "\u21bb", 13, 700, V.TEXT);
        rt.setSingleLine(true);
        refPill.addView(rt, new LinearLayout.LayoutParams(V.dp(14), U.WRAP));
        V.tint(refPill, V.TEXT);
        refPill.setContentDescription("Refresh Watchlist");
        refPill.setOnClickListener(v -> loadWatchlist(true));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(U.WRAP, V.dp(30));
        rlp.leftMargin = V.dp(9);
        topActions.addView(refPill, rlp);

        FrameLayout.LayoutParams lp = U.flp(U.WRAP, U.WRAP, Gravity.TOP | Gravity.END);
        lp.topMargin = V.dp(26 + (EDGE - 48) / 2);
        lp.rightMargin = V.dp(EDGE);
        root.addView(topActions, lp);
    }

    private String traktPillLabel() {
        String u = WatchlistStore.traktUser(this);
        if (WatchlistStore.isTraktConfigured(this) && !TextUtils.isEmpty(u)) return "Trakt: @" + u;
        if (!TextUtils.isEmpty(WatchlistStore.traktToken(this))) return "Trakt Connected";
        return "Connect Trakt";
    }

    private void updateTraktLabel() {
        if (traktPillText == null) return;
        String lbl = traktPillLabel();
        traktPillText.setText(lbl);
        if (traktPillText.getLayoutParams() != null) {
            traktPillText.getLayoutParams().width = measureWidth(traktPillText, lbl);
            traktPillText.requestLayout();
        }
    }

    private int measureWidth(TextView tv, String s) {
        return (int) Math.ceil(tv.getPaint().measureText(s)) + V.dp(6);
    }

    private void openTraktMenu() {
        List<String> opts = new ArrayList<>();
        if (!TextUtils.isEmpty(WatchlistStore.traktClientId(this))) {
            opts.add("Sign in with Trakt (TV Code)");
        }
        opts.add("Set Trakt Username (public watchlist)");
        opts.add("Set Trakt Client ID");
        if (!TextUtils.isEmpty(WatchlistStore.traktToken(this))) opts.add("Sign out of Trakt");
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Trakt Watchlist Sync (Nuvio)")
                .setItems(opts.toArray(new String[0]), (d, which) -> {
                    String pick = opts.get(which);
                    if (pick.startsWith("Sign in with Trakt")) startTraktDeviceAuth();
                    else if (pick.startsWith("Set Trakt Username")) promptPref("Trakt Username", WatchlistStore.P_TRAKT_USER, WatchlistStore.traktUser(this));
                    else if (pick.startsWith("Set Trakt Client ID")) promptPref("Trakt Client ID", WatchlistStore.P_TRAKT_ID, WatchlistStore.traktClientId(this));
                    else if (pick.startsWith("Sign out")) {
                        U.prefs(this).edit().remove(WatchlistStore.P_TRAKT_TOKEN).remove(WatchlistStore.P_TRAKT_REFRESH).apply();
                        WatchlistStore.clearCache();
                        updateTraktLabel();
                        loadWatchlist(true);
                    }
                })
                .show();
    }

    private void promptPref(String title, final String key, String current) {
        final EditText ed = new EditText(this);
        ed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        ed.setText(current);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setView(ed)
                .setPositiveButton("Save", (d, w) -> {
                    U.prefs(this).edit().putString(key, ed.getText().toString().trim()).apply();
                    WatchlistStore.clearCache();
                    updateTraktLabel();
                    loadWatchlist(true);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void startTraktDeviceAuth() {
        pollingAuth = true;
        Toast.makeText(this, "Requesting Trakt code\u2026", Toast.LENGTH_SHORT).show();
        U.IO.execute(() -> {
            try {
                final WatchlistStore.DeviceCode dc = WatchlistStore.requestDeviceCode(getApplicationContext());
                U.MAIN.post(() -> {
                    final AlertDialog dlg = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Activate Trakt")
                            .setMessage("On your phone or PC, open:\n\n" + dc.verificationUrl
                                    + "\n\nand enter code:\n\n" + dc.userCode
                                    + "\n\nWaiting for confirmation\u2026")
                            .setNegativeButton("Cancel", (d, w) -> pollingAuth = false)
                            .setOnDismissListener(d -> pollingAuth = false)
                            .show();
                    U.IO.execute(() -> {
                        long deadline = System.currentTimeMillis() + dc.expiresInSec * 1000L;
                        while (pollingAuth && System.currentTimeMillis() < deadline) {
                            try { Thread.sleep(dc.intervalSec * 1000L); } catch (InterruptedException ignored) { break; }
                            if (!pollingAuth) break;
                            try {
                                if (WatchlistStore.pollDeviceToken(getApplicationContext(), dc.deviceCode)) {
                                    pollingAuth = false;
                                    U.MAIN.post(() -> {
                                        if (dlg.isShowing()) dlg.dismiss();
                                        updateTraktLabel();
                                        Toast.makeText(this, "Trakt connected! Syncing Watchlist\u2026", Toast.LENGTH_SHORT).show();
                                        loadWatchlist(true);
                                    });
                                    return;
                                }
                            } catch (Throwable ignored) {}
                        }
                    });
                });
            } catch (Throwable t) {
                pollingAuth = false;
                U.MAIN.post(() -> Toast.makeText(this, "Trakt auth failed: " + t.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void loadWatchlist(boolean force) {
        final int tok = ++loadToken;
        shown = -1;
        pending = -1;
        U.MAIN.removeCallbacks(showPending);
        status.setText(force ? "Refreshing My Watchlist\u2026" : "Loading My Watchlist\u2026");
        status.setVisibility(View.VISIBLE);
        grid.removeAllViews();
        scroll.scrollTo(0, 0);

        WatchlistStore.load(this, force, res -> {
            if (tok != loadToken) return;
            updateTraktLabel();
            if (subBadge != null && !TextUtils.isEmpty(res.sourceNote)) subBadge.setText(res.sourceNote);

            List<Nuvio.Item> all = new ArrayList<>();
            for (Streaming.Row r : res.rows) all.addAll(r.items);
            items = all;
            rows = res.rows;

            if (all.isEmpty()) {
                String msg = !TextUtils.isEmpty(res.error)
                        ? "Trakt sync notice: " + res.error + "\nUse 'Connect Trakt' above or long-press any movie/series to save it here."
                        : "Your Watchlist is empty. Connect Trakt above to sync your Nuvio Library, or long-press any title in Streaming Services to save it here.";
                status.setText(msg);
                status.setVisibility(View.VISIBLE);
                return;
            }
            status.setVisibility(View.GONE);
            buildGrid();
        });
    }

    private void buildGrid() {
        grid.removeAllViews();
        int cw = V.dp(106), ch = V.dp(158), gap = V.dp(12);
        View first = null;
        int idx = 0;

        for (int r = 0; r < rows.size(); r++) {
            Streaming.Row row = rows.get(r);
            if (row.items.isEmpty()) continue;

            TextView h = V.text(this, row.title, 12, 700, V.TEXT);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(U.WRAP, U.WRAP);
            hp.setMargins(V.dp(EDGE), V.dp(r == 0 ? 4 : 18), V.dp(EDGE), V.dp(8));
            grid.addView(h, hp);

            HorizontalScrollView hs = new AnchoredRow(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setFocusable(false);
            hs.setClipToPadding(false);
            hs.setClipChildren(false);

            LinearLayout strip = U.row(this);
            strip.setPadding(V.dp(EDGE), V.dp(4), V.dp(EDGE), V.dp(10));
            strip.setClipChildren(false);
            strip.setClipToPadding(false);

            for (int c = 0; c < row.items.size(); c++) {
                final int at = idx++;
                final Nuvio.Item it = row.items.get(c);
                final FrameLayout card = posterCard(it, cw, ch, at);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cw, ch);
                cp.rightMargin = gap;
                strip.addView(card, cp);
                if (first == null) first = card;
            }
            hs.addView(strip, new FrameLayout.LayoutParams(U.WRAP, U.WRAP));
            grid.addView(hs, new LinearLayout.LayoutParams(U.MATCH, U.WRAP));
        }

        if (first != null) {
            final View f = first;
            f.post(() -> { f.requestFocus(); show(0); });
        }
    }

    private FrameLayout posterCard(final Nuvio.Item it, int w, int h, final int at) {
        final V.GlowCard card = new V.GlowCard(this, 10);
        card.setCardBackgroundColor(0xFF1A1C22);

        final ImageView iv = V.image(this, ImageView.ScaleType.CENTER_CROP);
        card.body.addView(iv, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
        String pUrl = !TextUtils.isEmpty(it.posterTall) ? it.posterTall : it.cardArt();
        if (!TextUtils.isEmpty(pUrl)) Img.load(this, pUrl, w, bm -> { if (bm != null) iv.setImageBitmap(bm); });

        card.setContentDescription(it.title);
        card.setOnFocusChangeListener((v, has) -> {
            card.animate().scaleX(has ? 1.07f : 1f).scaleY(has ? 1.07f : 1f)
                    .setDuration(150).setInterpolator(new DecelerateInterpolator()).start();
            card.setGlowFocused(has);
            if (has) {
                pending = at;
                U.MAIN.removeCallbacks(showPending);
                U.MAIN.postDelayed(showPending, 140);
            }
        });
        card.setOnClickListener(v -> {
            if (it.tmdbId > 0 || !TextUtils.isEmpty(it.imdbId)) Streaming.open(this, it);
            else Nuvio.open(this, it);
        });
        card.setOnLongClickListener(v -> {
            if (WatchlistStore.isSavedLocally(this, it)) {
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle(it.title)
                        .setItems(new String[] {"Open in Nuvio", "Remove from Local Watchlist"}, (d, which) -> {
                            if (which == 0) {
                                if (it.tmdbId > 0 || !TextUtils.isEmpty(it.imdbId)) Streaming.open(this, it);
                                else Nuvio.open(this, it);
                            } else {
                                WatchlistStore.toggleLocal(this, it);
                                loadWatchlist(true);
                            }
                        })
                        .show();
                return true;
            }
            return false;
        });
        return card;
    }

    private void show(int index) {
        if (index < 0 || index >= items.size() || index == shown) return;
        shown = index;
        final Nuvio.Item it = items.get(index);
        kicker.setText("series".equals(it.type) ? "SERIES" : "FILM");
        titleText.setText(it.title);
        titleText.setVisibility(View.VISIBLE);
        titleLogo.setVisibility(View.GONE);
        titleLogo.setImageDrawable(null);
        meta.setText(it.meta());
        desc.setText(it.desc == null ? "" : it.desc);

        String art = Img.sized(it.art(), "w1280");
        if (!TextUtils.isEmpty(art)) {
            Img.load(this, art, HomeActivity.WALL_W, bm -> { if (bm != null && shown == index) showBack(bm); });
        }
        if (!TextUtils.isEmpty(it.logo)) {
            Img.load(this, it.logo, V.dp(300), bm -> {
                if (bm != null && shown == index) {
                    titleLogo.setImageBitmap(bm);
                    titleLogo.setVisibility(View.VISIBLE);
                    titleText.setVisibility(View.GONE);
                }
            });
        } else if (!TextUtils.isEmpty(Streaming.tmdbKey(this))) {
            U.IO.execute(() -> {
                final String l = Streaming.tmdbLogo(getApplicationContext(), it);
                if (l != null) {
                    it.logo = l;
                    U.MAIN.post(() -> {
                        if (shown == index) Img.load(this, l, V.dp(300), bm -> {
                            if (bm != null && shown == index) {
                                titleLogo.setImageBitmap(bm);
                                titleLogo.setVisibility(View.VISIBLE);
                                titleText.setVisibility(View.GONE);
                            }
                        });
                    });
                }
            });
        }
    }

    private void showBack(android.graphics.Bitmap bm) {
        Glass.setBackdrop(bm);
        int next = backFront < 0 ? 0 : 1 - backFront;
        back[next].setImageBitmap(bm);
        back[next].bringToFront();
        back[next].animate().cancel();
        back[next].setAlpha(0f);
        back[next].animate().alpha(1f).setDuration(320).start();
        if (backFront >= 0) {
            final int old = backFront;
            back[old].animate().alpha(0f).setDuration(320).start();
        }
        backFront = next;
    }

    private LinearLayout.LayoutParams lpm(int w, int h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(V.dp(l), V.dp(t), V.dp(r), V.dp(b));
        return p;
    }

    static final class AnchoredRow extends HorizontalScrollView {
        AnchoredRow(Context c) { super(c); setSmoothScrollingEnabled(true); }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
            if (getChildCount() == 0) return 0;
            int max = Math.max(0, getChildAt(0).getWidth() - getWidth());
            int target = Math.max(0, Math.min(max, r.left - V.dp(EDGE)));
            return target - getScrollX();
        }
    }

    static final class AnchoredScroll extends ScrollView {
        AnchoredScroll(Context c) { super(c); setSmoothScrollingEnabled(true); }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
            if (getChildCount() == 0) return 0;
            int max = Math.max(0, getChildAt(0).getHeight() - getHeight());
            int target = Math.max(0, Math.min(max, r.top - V.dp(30)));
            return target - getScrollY();
        }
    }
}
