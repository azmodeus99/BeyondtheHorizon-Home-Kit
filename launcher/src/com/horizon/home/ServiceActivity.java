package com.horizon.home;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * One streaming service (e.g. Netflix) as it appears in Nuvio. The top half is a fixed spotlight:
 * the focused title's backdrop sits top-right and fades into the page, with its logo and details on
 * the left. Rows of posters scroll only inside the bottom half, so nothing moves behind them.
 */
public class ServiceActivity extends Activity {
    private static final float EDGE = 48, TOP_H = 292, BACK_W = 640;

    private Streaming.Service svc;
    private String region;
    private int loadToken;
    private final ImageView[] back = new ImageView[2];
    private int backFront = -1;
    private LinearLayout info, grid, regionBar;
    private final List<LinearLayout> regionPills = new ArrayList<>();
    private ImageView titleLogo;
    private TextView kicker, titleText, meta, desc, status;
    private ScrollView scroll;
    private List<Nuvio.Item> items = new ArrayList<>();
    private List<Streaming.Row> rows = new ArrayList<>();
    private int shown = -1, pending = -1;
    private final Runnable showPending = () -> { if (pending >= 0) show(pending); };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        U.init(this);
        V.init(this);
        svc = Streaming.find(getIntent().getStringExtra("service"));
        region = Streaming.savedRegion(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(V.BG);
        getWindow().setBackgroundDrawable(null);

        // Spotlight backdrop: fixed size, top-right, blended into the page on its left and bottom.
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

        // Left: service badge, then the focused title's logo and details.
        info = U.col(this);
        LinearLayout badge = U.row(this);
        final ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(V.shape(svc.color, 6, 0));
        cover.setClipToOutline(true);
        badge.addView(cover, new LinearLayout.LayoutParams(V.dp(46), V.dp(26)));
        Img.load(this, svc.cover, V.dp(46), bm -> { if (bm != null) cover.setImageBitmap(bm); });
        LinearLayout bt = U.col(this);
        bt.addView(V.text(this, svc.name, 13, 800, V.TEXT));
        bt.addView(V.dim(V.caps(this, "On Nuvio", 7.5f, V.TEXT), 0.6f));
        badge.addView(bt, lpm(U.WRAP, U.WRAP, 10, 0, 0, 0));
        info.addView(badge);

        kicker = V.caps(this, "", 8.5f, V.accent());
        info.addView(kicker, lpm(U.WRAP, U.WRAP, 0, 26, 0, 0));
        titleLogo = new ImageView(this);
        titleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        titleLogo.setVisibility(View.GONE);
        info.addView(titleLogo, lpm(V.dp(300), V.dp(78), 0, 8, 0, 0));
        titleText = V.text(this, "", 32, 800, V.TEXT);
        titleText.setLetterSpacing(-0.02f);
        titleText.setMaxLines(2);
        titleText.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(titleText, lpm(V.dp(400), U.WRAP, 0, 6, 0, 0));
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
        ip.topMargin = V.dp(34);

        // Top-right Region Selector bar (U.S, U.K, India, South Korea)
        buildRegionBar(root);

        // Rows: their own fixed area below the spotlight.
        scroll = new AnchoredScroll(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(false);
        grid = U.col(this);
        grid.setPadding(0, V.dp(6), 0, V.dp(160));
        scroll.addView(grid, new FrameLayout.LayoutParams(U.MATCH, U.WRAP));
        FrameLayout.LayoutParams sp = U.flp(U.MATCH, U.MATCH, Gravity.TOP);
        sp.topMargin = V.dp(TOP_H);
        root.addView(scroll, sp);

        status = V.dim(V.text(this, "Loading " + svc.name + "…", 11, 500, V.TEXT), 0.7f);
        FrameLayout.LayoutParams stp = U.flp(U.WRAP, U.WRAP, Gravity.TOP | Gravity.START);
        stp.leftMargin = V.dp(EDGE);
        stp.topMargin = V.dp(TOP_H + 20);
        root.addView(status, stp);

        setContentView(root);
        // Only the rows may draw past their edges (focus outlines); the spotlight and the rows area
        // itself stay clipped so nothing slides over the top half.
        V.unclipAll(grid);

        // Start on the service's own backdrop and logo, like Nuvio's folder page.
        kicker.setText("Streaming on Nuvio");
        titleText.setText(svc.name);
        Img.load(this, svc.hero, HomeActivity.WALL_W, bm -> { if (bm != null && shown < 0) showBack(bm); });
        if (svc.logo != null) Img.load(this, svc.logo, V.dp(300), bm -> {
            if (bm != null && shown < 0) { titleLogo.setImageBitmap(bm); titleLogo.setVisibility(View.VISIBLE); titleText.setVisibility(View.GONE); }
        });
        loadRegion(false, false);
    }

    private void buildRegionBar(FrameLayout root) {
        regionBar = U.row(this);
        regionBar.setClipChildren(false);
        regionBar.setClipToPadding(false);
        regionPills.clear();

        for (int i = 0; i < Streaming.REGIONS.length; i++) {
            final String code = Streaming.REGIONS[i][0];
            final String label = Streaming.REGIONS[i][1];
            final LinearLayout pill = V.pill(this, 30, 12, 12);
            pill.setId(View.generateViewId());
            pill.setTag(code);

            View dot = new View(this);
            dot.setTag("dot");
            dot.setBackground(V.shape(V.accent(), 3, 0));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(V.dp(5), V.dp(5));
            dlp.rightMargin = V.dp(6);
            pill.addView(dot, dlp);

            TextView tv = V.text(this, label, 11, 600, V.TEXT);
            tv.setSingleLine(true);
            int tw = (int) Math.ceil(tv.getPaint().measureText(label)) + V.dp(6);
            pill.addView(tv, new LinearLayout.LayoutParams(tw, U.WRAP));
            V.tint(pill, V.TEXT);

            pill.setContentDescription("Region " + label);
            pill.setOnFocusChangeListener((v, has) -> styleRegionPill(pill, has));
            pill.setOnClickListener(v -> {
                if (code.equals(region)) { loadRegion(true, true); return; }
                region = code;
                Streaming.saveRegion(this, code);
                updateRegionPills();
                loadRegion(true, false);
            });
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(U.WRAP, V.dp(30));
            if (i > 0) plp.leftMargin = V.dp(9);
            regionBar.addView(pill, plp);
            regionPills.add(pill);
        }

        // Refresh pill matching exact Home top bar V.pill glass design
        final LinearLayout refPill = V.pill(this, 30, 11, 11);
        refPill.setId(View.generateViewId());
        refPill.setTag("_refresh");
        TextView rtv = V.text(this, "\u21bb", 13, 700, V.TEXT);
        rtv.setSingleLine(true);
        refPill.addView(rtv, new LinearLayout.LayoutParams(V.dp(14), U.WRAP));
        V.tint(refPill, V.TEXT);
        refPill.setContentDescription("Refresh lists");
        refPill.setOnFocusChangeListener((v, has) -> styleRegionPill(refPill, has));
        refPill.setOnClickListener(v -> loadRegion(true, true));
        LinearLayout.LayoutParams rplp = new LinearLayout.LayoutParams(U.WRAP, V.dp(30));
        rplp.leftMargin = V.dp(9);
        regionBar.addView(refPill, rplp);
        regionPills.add(refPill);

        updateRegionPills();

        FrameLayout.LayoutParams rlp = U.flp(U.WRAP, U.WRAP, Gravity.TOP | Gravity.END);
        rlp.topMargin = V.dp(26 + (EDGE - 48) / 2);
        rlp.rightMargin = V.dp(EDGE);
        root.addView(regionBar, rlp);
    }

    private void updateRegionPills() {
        for (LinearLayout pill : regionPills) {
            styleRegionPill(pill, pill.hasFocus());
        }
    }

    private void styleRegionPill(LinearLayout pill, boolean focused) {
        boolean active = region.equals(pill.getTag());
        View dot = pill.findViewWithTag("dot");
        if (dot != null) {
            dot.setVisibility(active ? View.VISIBLE : View.GONE);
            dot.setBackground(V.shape(focused ? V.onThemeColor() : V.themeColor(), 3, 0));
        }
        V.stylePill(pill, focused, 15, null);
    }

    private void loadRegion(final boolean fromPicker, final boolean force) {
        final int tok = ++loadToken;
        shown = -1;
        pending = -1;
        U.MAIN.removeCallbacks(showPending);
        status.setText((force ? "Refreshing " : "Loading ") + svc.name + " (" + Streaming.regionLabel(region) + ")\u2026");
        status.setVisibility(View.VISIBLE);
        if (fromPicker) {
            grid.removeAllViews();
            scroll.scrollTo(0, 0);
        }
        Streaming.load(this, svc.key, region, force, rs -> {
            if (tok != loadToken) return;
            List<Nuvio.Item> list = new ArrayList<>();
            for (Streaming.Row r : rs) list.addAll(r.items);
            items = list;
            rows = rs;
            if (list.isEmpty()) {
                status.setText("Couldn't load " + svc.name + " right now. Check the internet connection.");
                return;
            }
            status.setVisibility(View.GONE);
            buildGrid(fromPicker);
        });
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) Img.clear();
    }

    private LinearLayout.LayoutParams lpm(int w, int h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(V.dp(l), V.dp(t), V.dp(r), V.dp(b));
        return p;
    }

    // ------------------------------------------------------------------ rows

    private void buildGrid(boolean keepRegionFocus) {
        grid.removeAllViews();
        View f = null;
        int base = 0;
        int activePillId = View.NO_ID;
        for (LinearLayout pill : regionPills) {
            if (region.equals(pill.getTag())) { activePillId = pill.getId(); break; }
        }
        View firstRow = null;
        for (Streaming.Row r : rows) {
            List<Integer> idx = new ArrayList<>();
            for (int k = 0; k < r.items.size(); k++) idx.add(base + k);
            base += r.items.size();
            boolean isFirst = (f == null);
            View first = section(r.title, idx, r.ranked, isFirst ? activePillId : View.NO_ID);
            if (f == null) { f = first; firstRow = first; }
        }
        if (firstRow != null) {
            if (firstRow.getId() == View.NO_ID) firstRow.setId(View.generateViewId());
            int firstId = firstRow.getId();
            for (LinearLayout pill : regionPills) pill.setNextFocusDownId(firstId);
        }
        if (f != null && !keepRegionFocus) { final View ff = f; ff.post(ff::requestFocus); }
        else if (!items.isEmpty()) show(0);
    }

    private View section(String title, List<Integer> idx, boolean ranked, int upFocusId) {
        if (idx.isEmpty()) return null;
        TextView h = V.text(this, title, 12, 700, V.TEXT);
        LinearLayout.LayoutParams hp = lpm(U.WRAP, U.WRAP, 0, grid.getChildCount() == 0 ? 0 : 10, 0, 0);
        hp.leftMargin = V.dp(EDGE);
        grid.addView(h, hp);
        HorizontalScrollView hs = new HomeActivity.AnchoredRow(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setHorizontalFadingEdgeEnabled(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        hs.setFocusable(false);
        LinearLayout row = U.row(this);
        row.setPadding(V.dp(EDGE), V.dp(12), V.dp(EDGE), V.dp(14));
        hs.addView(row);
        grid.addView(hs, new LinearLayout.LayoutParams(U.MATCH, U.WRAP));
        int ph = V.dp(132), pw = Math.round(ph * 2f / 3f);
        View first = null;
        for (int k = 0; k < idx.size(); k++) {
            final int i = idx.get(k);
            final Nuvio.Item it = items.get(i);
            View card = posterCard(it, pw, ph, ranked ? (k + 1) : 0, () -> {
                pending = i;
                U.MAIN.removeCallbacks(showPending);
                U.MAIN.postDelayed(showPending, 220);
            });
            card.setOnClickListener(v -> Streaming.open(this, it));
            card.setOnLongClickListener(v -> {
                boolean added = WatchlistStore.toggleLocal(this, it);
                android.widget.Toast.makeText(this,
                        (added ? "Saved to " : "Removed from ") + "My Watchlist: " + it.title,
                        android.widget.Toast.LENGTH_SHORT).show();
                return true;
            });
            if (upFocusId != View.NO_ID) card.setNextFocusUpId(upFocusId);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(pw, ph);
            cp.rightMargin = k == idx.size() - 1 ? 0 : V.dp(10);
            row.addView(card, cp);
            if (first == null) first = card;
        }
        return first;
    }

    /** Tall poster card with pulsating theme-colored OUTER neon glow when focused. */
    private View posterCard(Nuvio.Item it, int w, int h, int rank, Runnable onFocus) {
        final V.GlowCard card = new V.GlowCard(this, 8);
        card.setCardBackgroundColor(0xFF181A20);
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.body.addView(iv, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
        final TextView t = V.text(this, it.title, 10, 600, U.alpha(V.TEXT, 0.8f));
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(3);
        card.body.addView(t, U.flp(U.MATCH, U.WRAP, Gravity.CENTER, 6, 0, 6, 0));
        String art = it.posterTall != null ? it.posterTall : it.cardArt();
        Img.load(this, art, w, b -> { if (b != null) { iv.setImageBitmap(b); t.setVisibility(View.GONE); } });
        if (rank > 0) {
            TextView rb = V.text(this, "#" + rank, 9.5f, 800, V.TEXT);
            rb.setPadding(V.dp(6), V.dp(2), V.dp(6), V.dp(2));
            rb.setBackground(V.shape(0xCC0B0D14, 6, 0));
            FrameLayout.LayoutParams rlp = U.flp(U.WRAP, U.WRAP, Gravity.TOP | Gravity.START);
            rlp.setMargins(V.dp(6), V.dp(6), 0, 0);
            card.body.addView(rb, rlp);
        }
        card.setContentDescription(it.title);
        card.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).setDuration(160)
                    .setInterpolator(new DecelerateInterpolator()).start();
            card.setGlowFocused(has);
            if (has) onFocus.run();
        });
        return card;
    }

    // ------------------------------------------------------------------ spotlight

    private void show(final int i) {
        if (i < 0 || i >= items.size() || i == shown) return;
        shown = i;
        final Nuvio.Item it = items.get(i);
        kicker.setText("series".equals(it.type) ? "Series" : "Film");
        titleText.setText(it.title);
        titleText.setVisibility(View.VISIBLE);
        titleLogo.setVisibility(View.GONE);
        titleLogo.setImageDrawable(null);
        final Img.Cb logoCb = bm -> {
            if (shown != i || bm == null) return;
            titleLogo.setImageBitmap(bm);
            titleLogo.setVisibility(View.VISIBLE);
            titleText.setVisibility(View.GONE);
        };
        if (!TextUtils.isEmpty(it.logo)) Img.load(this, it.logo, V.dp(300), logoCb);
        else if (it.tmdbId > 0) U.IO.execute(() -> {
            String l = Streaming.tmdbLogo(getApplicationContext(), it);
            if (l != null) U.MAIN.post(() -> { it.logo = l; Img.load(this, l, V.dp(300), logoCb); });
        });
        String m = it.meta();
        meta.setText(TextUtils.isEmpty(m) ? "" : m);
        U.gone(meta, TextUtils.isEmpty(m));
        desc.setText(it.desc == null ? "" : it.desc);
        info.setAlpha(0.35f);
        info.animate().alpha(1f).setDuration(260).setInterpolator(new DecelerateInterpolator()).withLayer().start();
        Img.load(this, Img.sized(it.art(), "w1280"), HomeActivity.WALL_W, bm -> { if (shown == i && bm != null) showBack(bm); });
    }

    private void showBack(android.graphics.Bitmap bm) {
        Glass.setBackdrop(bm);
        final int next = backFront < 0 ? 0 : 1 - backFront;
        final int old = backFront;
        ImageView n = back[next];
        n.animate().cancel();
        n.setImageBitmap(bm);
        n.setAlpha(0f);
        n.animate().alpha(1f).setDuration(320).start();
        if (old >= 0) {
            final ImageView o = back[old];
            o.animate().cancel();
            o.animate().alpha(0f).setDuration(320).withEndAction(() -> { if (backFront != old) o.setImageDrawable(null); }).start();
        }
        backFront = next;
    }

    /** Vertical scroller that keeps the focused row's title at the top of the rows area. */
    static final class AnchoredScroll extends ScrollView {
        AnchoredScroll(Context c) { super(c); }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
            if (getChildCount() == 0) return 0;
            int max = Math.max(0, getChildAt(0).getHeight() - getHeight());
            int target = Math.max(0, Math.min(max, r.top - V.dp(30)));
            return target - getScrollY();
        }
    }
}
