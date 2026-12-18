package com.horizon.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** All apps, Veil-style: big app banners on a calm background, grouped Watch / Play / Listen / Tools. */
public class AllAppsActivity extends Activity {
    private LinearLayout list;
    private SharedPreferences prefs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        U.init(this);
        V.init(this);
        prefs = U.prefs(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(V.BG);
        View glow = Ui.gradient(this, GradientDrawable.Orientation.BL_TR, U.alpha(V.accent(), 0.10f), 0x00000000, 0x00000000);
        root.addView(glow, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(V.dp(30));
        sv.setClipToPadding(false);
        list = U.col(this);
        list.setPadding(V.dp(48), V.dp(34), V.dp(48), V.dp(40));
        list.setClipChildren(false);
        sv.addView(list, new FrameLayout.LayoutParams(U.MATCH, U.WRAP));
        root.addView(sv, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
        setContentView(root);
        V.fit(this, 1);
        U.IO.execute(() -> {
            final List<Apps.App> apps = Apps.load(getApplicationContext(), true);
            U.MAIN.post(() -> build(apps));
        });
    }

    private void build(List<Apps.App> apps) {
        list.removeAllViews();
        // Top header bar matching Home top bar pill guidelines
        LinearLayout topBar = U.row(this);
        topBar.setClipChildren(false);
        topBar.setClipToPadding(false);
        topBar.addView(V.text(this, "All apps", 24, 800, V.TEXT), new LinearLayout.LayoutParams(0, U.WRAP, 1f));

        LinearLayout countPill = V.pill(this, 30, 12, 12);
        countPill.setFocusable(false);
        TextView ct = V.text(this, apps.size() + " apps", 11, 600, V.TEXT);
        ct.setSingleLine(true);
        countPill.addView(ct);
        V.tint(countPill, V.TEXT);
        topBar.addView(countPill, new LinearLayout.LayoutParams(U.WRAP, V.dp(30)));

        LinearLayout settingsPill = V.pill(this, 30, 12, 12);
        Icon gi = new Icon(this, Icon.GEAR);
        settingsPill.addView(gi, new LinearLayout.LayoutParams(V.dp(13), V.dp(13)));
        TextView st = V.text(this, "Settings", 11, 600, V.TEXT);
        st.setSingleLine(true);
        int sw = (int) Math.ceil(st.getPaint().measureText("Settings")) + V.dp(6);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(sw, U.WRAP);
        slp.leftMargin = V.dp(7);
        settingsPill.addView(st, slp);
        V.tint(settingsPill, V.TEXT);
        settingsPill.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(U.WRAP, V.dp(30));
        splp.leftMargin = V.dp(9);
        topBar.addView(settingsPill, splp);

        list.addView(topBar, new LinearLayout.LayoutParams(U.MATCH, U.WRAP));
        String[] cats = {Apps.WATCH, Apps.PLAY, Apps.LISTEN, Apps.TOOLS, Apps.OTHER};
        String[] names = {"Watch", "Play", "Listen", "Tools", "Everything else"};
        View first = null;
        for (int c = 0; c < cats.length; c++) {
            List<Apps.App> in = Apps.inCategory(apps, cats[c]);
            if (in.isEmpty()) continue;
            TextView h = V.caps(this, names[c], 10, V.accent());
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(U.WRAP, U.WRAP);
            hp.setMargins(0, V.dp(22), 0, V.dp(10));
            list.addView(h, hp);
            int per = 5, gap = V.dp(12);
            int w = (U.W - V.dp(96) - gap * (per - 1)) / per, ht = Math.round(w * 9f / 16f);
            LinearLayout row = null;
            for (int i = 0; i < in.size(); i++) {
                if (i % per == 0) {
                    row = U.row(this);
                    row.setClipChildren(false);
                    LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(U.MATCH, U.WRAP);
                    rp.bottomMargin = gap;
                    list.addView(row, rp);
                }
                View t = tile(in.get(i), w, ht);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(w, ht);
                tp.rightMargin = i % per == per - 1 ? 0 : gap;
                row.addView(t, tp);
                if (first == null) first = t;
            }
        }
        if (first != null) { final View f = first; f.post(f::requestFocus); }
    }

    private View tile(final Apps.App a, int w, int h) {
        final V.GlowCard t = new V.GlowCard(this, 14);
        if (a.banner != null) {
            t.setCardBackgroundColor(0xFF1A1C22);
            ImageView iv = V.image(this, ImageView.ScaleType.CENTER_CROP);
            iv.setImageDrawable(a.banner);
            t.body.addView(iv, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
        } else {
            t.setCardBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[] {U.mix(a.color, 0xFFFFFFFF, 0.1f), U.mix(a.color, 0xFF000000, 0.5f)}));
            ImageView iv = V.image(this, ImageView.ScaleType.FIT_CENTER);
            iv.setImageDrawable(a.icon);
            int is = Math.round(h * 0.42f);
            t.body.addView(iv, U.flp(is, is, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, h * 0.14f / U.k, 0, 0));
            TextView tv = V.text(this, a.label, 12, 600, V.TEXT);
            tv.setGravity(Gravity.CENTER);
            V.ellipsize(tv);
            t.body.addView(tv, U.flp(U.MATCH, U.WRAP, Gravity.BOTTOM, 8, 0, 8, 9));
        }
        final boolean hiddenFromHome = prefs.getBoolean("hide_" + a.pkg, false);
        if (hiddenFromHome) {
            TextView hb = V.caps(this, "Hidden", 7.5f, U.alpha(V.TEXT, 0.9f));
            hb.setPadding(V.dp(6), V.dp(2), V.dp(6), V.dp(2));
            hb.setBackground(V.shape(0xB30B0D14, 6, 0));
            FrameLayout.LayoutParams hlp = U.flp(U.WRAP, U.WRAP, Gravity.TOP | Gravity.END);
            hlp.setMargins(0, V.dp(6), V.dp(6), 0);
            t.body.addView(hb, hlp);
        }
        t.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).translationZ(has ? V.dpf(12) : 0)
                    .setDuration(160).setInterpolator(new DecelerateInterpolator()).start();
            t.setGlowFocused(has);
        });
        t.setOnClickListener(v -> Apps.launch(this, a));
        t.setOnLongClickListener(v -> {
            final boolean pinned = prefs.getBoolean("pin_" + a.pkg, false);
            final boolean isHidden = prefs.getBoolean("hide_" + a.pkg, false);
            String[] items = {pinned ? "Unpin from Home" : "Pin to Home", "Move to Watch", "Move to Play", "Move to Listen", "Move to Tools",
                    isHidden ? "Show on Home" : "Hide from Home", "App info"};
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(a.label).setItems(items, (d, which) -> {
                SharedPreferences.Editor e = prefs.edit();
                switch (which) {
                    case 0: e.putBoolean("pin_" + a.pkg, !pinned); if (!pinned) e.putBoolean("hide_" + a.pkg, false); break;
                    case 1: e.putString("cat_" + a.pkg, Apps.WATCH); break;
                    case 2: e.putString("cat_" + a.pkg, Apps.PLAY); break;
                    case 3: e.putString("cat_" + a.pkg, Apps.LISTEN); break;
                    case 4: e.putString("cat_" + a.pkg, Apps.TOOLS); break;
                    case 5: e.putBoolean("hide_" + a.pkg, !isHidden); if (!isHidden) e.putBoolean("pin_" + a.pkg, false); break;
                    case 6: Apps.start(this, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg))); return;
                }
                e.apply();
                recreate();
            }).show();
            return true;
        });
        t.setContentDescription(a.label);
        return t;
    }
}
