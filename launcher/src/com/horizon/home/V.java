package com.horizon.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * Design tokens and building blocks in the style of Veil (github.com/trbrnt/Veil): calm dark base,
 * artwork-led accent, Manrope type, glass pills that turn solid white when focused.
 * Sizes are in Veil's dp: the UI is drawn for 1920x1080 at 2 px per dp.
 */
final class V {
    private V() {}

    static int BG = 0xFF15171C;
    static final int TEXT = 0xFFF4F5F7;
    static final int INK = 0xFF111318;
    static final int GLASS = 0x14FFFFFF;
    static final int GLASS_STRONG = 0x1FFFFFFF;
    static final int LINE = 0x29FFFFFF;

    /** Themes: id, name, background, accent. "ember" is the Mars-orange house theme. */
    static final String[][] THEMES = {
            {"ember", "Ember", "#1B1411", "#FFA45C"},
            {"veil", "Veil", "#15171C", "#D9FF6B"},
            {"aurora", "Aurora", "#0E1621", "#5EF0C2"},
            {"haze", "Haze", "#17131F", "#C9B8FF"},
            {"glacier", "Glacier", "#0F1820", "#8FD3FF"},
            {"bloom", "Bloom", "#1D1217", "#FF8FB1"},
            {"mono", "Mono", "#121212", "#F4F5F7"},
            {"gilded", "Gilded", "#0F1116", "#F2C94C"},
    };

    static int themeAccent = 0xFFFFA45C;
    /** Accent picked from the current artwork (null = theme accent). */
    static Integer artAccent;

    static final String P_PILL_STYLE = "pill_style";
    static final String STYLE_GAUSSIAN = "gaussian";
    static final String STYLE_LIQUID = "liquid";
    static boolean liquidGlass = false;

    static int accent() { return artAccent != null ? artAccent : themeAccent; }

    /** Exact accent color of the user's chosen theme (never overridden by poster art). */
    static int themeColor() { return themeAccent; }

    /** High-contrast foreground (dark ink on light themes, light text on dark themes). */
    static int onThemeColor() {
        int c = themeColor();
        double lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0;
        return lum > 0.45 ? INK : TEXT;
    }

    /** 100% Gaussian-blurred or Apple Liquid Glass pill/button background depending on user preference. */
    static Drawable frosted(View host, float radiusDp) {
        return new Glass.BlurDrawable(host, dpf(radiusDp), 1f);
    }

    static Drawable frosted(View host, float radiusDp, float opacity) {
        return new Glass.BlurDrawable(host, dpf(radiusDp), opacity);
    }

    /** Focused pill/button background: clean solid user theme color with ZERO outlines. */
    static Drawable focusedFill(float radiusDp) {
        int c = themeColor();
        float r = dpf(radiusDp);
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {U.mix(c, 0xFFFFFFFF, 0.10f), c});
        g.setCornerRadius(r);
        return g;
    }

    /** Unclipped card container with a pulsating theme-colored OUTER neon glow strictly outside the card. */
    static final class GlowCard extends FrameLayout {
        private final OuterGlow halo;
        final FrameLayout body;
        private final int pad;

        GlowCard(Context c, float radiusDp) {
            super(c);
            setClipChildren(false);
            setClipToPadding(false);
            setFocusable(true);
            setFocusableInTouchMode(true);
            pad = dp(13);

            halo = new OuterGlow(c, radiusDp, pad);
            super.addView(halo, new LayoutParams(0, 0));

            body = new FrameLayout(c);
            round(body, radiusDp);
            super.addView(body, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int bodyWSpec = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY
                    ? MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(wSpec), MeasureSpec.EXACTLY)
                    : wSpec;
            int bodyHSpec = MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY
                    ? MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(hSpec), MeasureSpec.EXACTLY)
                    : hSpec;
            body.measure(bodyWSpec, bodyHSpec);
            int mw = resolveSize(body.getMeasuredWidth(), wSpec);
            int mh = resolveSize(body.getMeasuredHeight(), hSpec);
            if (body.getMeasuredWidth() != mw || body.getMeasuredHeight() != mh) {
                body.measure(
                        MeasureSpec.makeMeasureSpec(mw, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(mh, MeasureSpec.EXACTLY));
            }
            halo.measure(
                    MeasureSpec.makeMeasureSpec(mw + pad * 2, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(mh + pad * 2, MeasureSpec.EXACTLY));
            setMeasuredDimension(mw, mh);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int w = r - l, h = b - t;
            halo.layout(-pad, -pad, w + pad, h + pad);
            body.layout(0, 0, w, h);
        }

        void setGlowFocused(boolean focused) { halo.setFocused(focused); }
        void setCardBackground(Drawable d) { body.setBackground(d); }
        void setCardBackgroundColor(int color) { body.setBackgroundColor(color); }
    }

    /** Draws layered outward-radiating pulsating neon glow rings strictly outside the card perimeter. */
    static final class OuterGlow extends View {
        private final float radiusDp;
        private final int pad;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rf = new RectF();
        private ValueAnimator pulse;
        private float phase = 0f;
        private boolean active;

        OuterGlow(Context c, float radiusDp, int padPx) {
            super(c);
            this.radiusDp = radiusDp;
            this.pad = padPx;
            p.setStyle(Paint.Style.STROKE);
            setAlpha(0f);
            setWillNotDraw(false);
        }

        void setFocused(boolean focused) {
            if (active == focused) return;
            active = focused;
            animate().cancel();
            if (focused) {
                animate().alpha(1f).setDuration(150).start();
                startPulse();
            } else {
                stopPulse();
                animate().alpha(0f).setDuration(140).start();
            }
        }

        private void startPulse() {
            stopPulse();
            pulse = ValueAnimator.ofFloat(0f, 1f);
            pulse.setDuration(1150);
            pulse.setRepeatMode(ValueAnimator.REVERSE);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.setInterpolator(new AccelerateDecelerateInterpolator());
            pulse.addUpdateListener(a -> {
                phase = (Float) a.getAnimatedValue();
                invalidate();
            });
            pulse.start();
        }

        private void stopPulse() {
            if (pulse != null) { pulse.cancel(); pulse = null; }
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            stopPulse();
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= pad * 2 || h <= pad * 2) return;
            int col = themeColor();
            float r = dpf(radiusDp);
            float glow = 0.50f + 0.50f * phase;

            // Concentric outward-only glow shells (inner edge of every stroke sits >= 0dp outside card)
            float[] dists  = {1.1f, 2.5f + 0.3f * phase, 4.4f + 0.6f * phase, 6.6f + 1.0f * phase, 8.9f + 1.4f * phase, 10.6f + 1.6f * phase};
            float[] widths = {2.2f, 2.9f,                3.6f,                4.2f,                4.4f,                3.6f};
            float[] alphas = {0.88f, 0.54f,              0.33f,               0.19f,               0.10f,               0.045f};

            for (int i = dists.length - 1; i >= 0; i--) {
                float d = dpf(dists[i]);
                float sw = dpf(widths[i]);
                rf.set(pad - d, pad - d, w - pad + d, h - pad + d);
                p.setStrokeWidth(sw);
                int ringCol = i == 0 ? U.mix(col, 0xFFFFFFFF, 0.22f * phase) : col;
                p.setColor(U.alpha(ringCol, alphas[i] * (i == 0 ? (0.78f + 0.22f * phase) : glow)));
                c.drawRoundRect(rf, r + d, r + d, p);
            }
        }
    }

    static void loadTheme(Context c) {
        android.content.SharedPreferences sp = U.prefs(c);
        liquidGlass = STYLE_LIQUID.equals(sp.getString(P_PILL_STYLE, STYLE_GAUSSIAN));
        String id = sp.getString("theme", "ember");
        for (String[] t : THEMES) if (t[0].equals(id)) { BG = Color.parseColor(t[2]); themeAccent = Color.parseColor(t[3]); return; }
    }

    static float scale = 1f;

    static void init(Context c) {
        int w = Math.max(c.getResources().getDisplayMetrics().widthPixels, c.getResources().getDisplayMetrics().heightPixels);
        scale = w / 960f; // 960 dp across the screen, like Veil
        loadTheme(c);
    }

    static int dp(float v) { return Math.round(v * scale); }
    static float dpf(float v) { return v * scale; }

    // ------------------------------------------------------------------ Manrope

    private static final Map<Integer, Typeface> fonts = new HashMap<>();

    static Typeface font(Context c, int weight) {
        Typeface t = fonts.get(weight);
        if (t != null) return t;
        try {
            t = new Typeface.Builder(c.getAssets(), "manrope.ttf")
                    .setFontVariationSettings("'wght' " + weight)
                    .setWeight(weight)
                    .build();
        } catch (Throwable e) {
            t = Typeface.create("sans-serif", weight >= 600 ? Typeface.BOLD : Typeface.NORMAL);
        }
        fonts.put(weight, t);
        return t;
    }

    static TextView text(Context c, String s, float sp, int weight, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, dpf(sp));
        t.setTypeface(font(c, weight));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    static TextView caps(Context c, String s, float sp, int color) {
        TextView t = text(c, s, sp, 700, color);
        t.setLetterSpacing(0.14f);
        t.setAllCaps(true);
        return t;
    }

    static GradientDrawable shape(int fill, float radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dpf(radiusDp));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    static void round(View v, final float radiusDp) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) {
                float r = radiusDp < 0 ? view.getHeight() / 2f : dpf(radiusDp);
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    static void circle(View v) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) { o.setOval(0, 0, view.getWidth(), view.getHeight()); }
        });
        v.setClipToOutline(true);
    }

    // ------------------------------------------------------------------ pills

    /** Borderless 100% Gaussian-blurred capsule pill; turns the user's chosen theme color when focused. */
    static LinearLayout pill(Context c, float heightDp, float padStart, float padEnd) {
        final LinearLayout p = new LinearLayout(c);
        p.setOrientation(LinearLayout.HORIZONTAL);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(dp(padStart), 0, dp(padEnd), 0);
        p.setFocusable(true);
        p.setFocusableInTouchMode(true);
        p.setBackground(frosted(p, heightDp / 2f));
        p.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(heightDp)));
        final float r = heightDp / 2f;
        p.setOnFocusChangeListener((v, has) -> stylePill(p, has, r, null));
        return p;
    }

    static void stylePill(ViewGroup p, boolean focused, float radiusDp, Runnable extra) {
        stylePill(p, focused, radiusDp, 1f, extra);
    }

    static void stylePill(ViewGroup p, boolean focused, float radiusDp, float frostOpacity, Runnable extra) {
        p.setBackground(focused ? focusedFill(radiusDp) : frosted(p, radiusDp, frostOpacity));
        tint(p, focused ? onThemeColor() : TEXT);
        p.animate().scaleX(focused ? 1.04f : 1f).scaleY(focused ? 1.04f : 1f)
                .setDuration(160).setInterpolator(new DecelerateInterpolator()).start();
        if (extra != null) extra.run();
    }

    /** Recolour text and icons inside a pill (dim lines keep their dimness). */
    static void tint(View v, int color) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            Object dim = t.getTag(R_DIM);
            t.setTextColor(dim != null ? U.alpha(color, (Float) dim) : color);
        } else if (v instanceof Icon) {
            ((Icon) v).setColor(color);
        } else if (v instanceof ImageView && Boolean.TRUE.equals(v.getTag(R_TINT_IMG))) {
            ((ImageView) v).setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) tint(g.getChildAt(i), color);
        }
    }

    static final int R_DIM = 0x7f0f0101;
    static final int R_TINT_IMG = 0x7f0f0102;

    static TextView dim(TextView t, float alpha) {
        t.setTag(R_DIM, alpha);
        t.setTextColor(U.alpha(TEXT, alpha));
        return t;
    }

    static void ellipsize(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
    }

    /** Round glass icon button (30 dp), white when focused. */
    /** Shrinks the whole page a little so edges and focus rings stay on the physical screen (projector overscan). */
    /**
     * Focused items grow a little and their outline sits on their edge, so no container may cut them off:
     * every container stops clipping at its padding, and non-scrolling containers stop clipping children.
     * Re-applied after each layout so rows filled in later are covered too (setters are no-ops when unchanged).
     */
    static void unclipAll(final View root) {
        unclip(root);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> unclip(root));
    }

    private static void unclip(View v) {
        if (!(v instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup g = (android.view.ViewGroup) v;
        g.setClipToPadding(false);
        boolean scrolls = g instanceof android.widget.ScrollView || g instanceof android.widget.HorizontalScrollView
                || g instanceof android.widget.AbsListView;
        if (!scrolls) g.setClipChildren(false);
        for (int i = 0; i < g.getChildCount(); i++) unclip(g.getChildAt(i));
    }

    static int edge(Context c) { return U.prefs(c).getInt("edge", 64); }

    /** Backgrounds (the first {@code bleed} children of root) stay full screen; the content moves in from the edges. */
    static void fit(android.app.Activity a, int bleed) {
        View content = a.findViewById(android.R.id.content);
        if (content != null) unclipAll(content);
        if (!(content instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup holder = (android.view.ViewGroup) content;
        if (holder.getChildCount() == 0 || !(holder.getChildAt(0) instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup root = (android.view.ViewGroup) holder.getChildAt(0);
        float s = 1f - 2f * (edge(a) - 48) / 960f;
        for (int i = bleed; i < root.getChildCount(); i++) {
            root.getChildAt(i).setScaleX(s);
            root.getChildAt(i).setScaleY(s);
        }
    }

    static View iconButton(Context c, Icon icon, String label) {
        final android.widget.FrameLayout b = new android.widget.FrameLayout(c);
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
        b.setContentDescription(label);
        b.setBackground(frosted(b, 15));
        b.addView(icon, U.flp(dp(13), dp(13), Gravity.CENTER));
        icon.setColor(TEXT);
        b.setOnFocusChangeListener((v, has) -> {
            b.setBackground(has ? focusedFill(15) : frosted(b, 15));
            icon.setColor(has ? onThemeColor() : TEXT);
            b.animate().scaleX(has ? 1.1f : 1f).scaleY(has ? 1.1f : 1f).setDuration(150).start();
        });
        return b;
    }

    static ImageView image(Context c, ImageView.ScaleType st) {
        ImageView iv = new ImageView(c);
        iv.setScaleType(st);
        return iv;
    }
}
