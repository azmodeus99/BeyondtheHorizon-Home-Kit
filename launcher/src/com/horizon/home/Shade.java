package com.horizon.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.Random;

/**
 * Home & Sports Hero backdrop scrim: supports both a frosted tinted gradient blur
 * (progressive bokeh blur of the actual background artwork + subtle color tint)
 * and a dithered color-gradient fallback when no image is available.
 * Two layers crossfade smoothly when artwork or accent colour changes.
 */
final class Shade extends FrameLayout {
    private final ImageView a, b;
    private boolean showingA = true;
    private Integer lastGlow = -1;
    private int lastBg;
    private int lastSrcHash;
    private boolean lastBlackTint;
    private int token;

    Shade(Context c) {
        super(c);
        a = new ImageView(c);
        b = new ImageView(c);
        for (ImageView iv : new ImageView[] {a, b}) {
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            addView(iv, new LayoutParams(U.MATCH, U.MATCH));
        }
        b.setAlpha(0f);
    }

    /** Fallback solid-colour gradient when no background bitmap is available. */
    void set(final int bg, final Integer glow) {
        if (lastSrcHash == 0 && (glow == null ? lastGlow == null : glow.equals(lastGlow)) && bg == lastBg) return;
        lastSrcHash = 0;
        lastGlow = glow;
        lastBg = bg;
        final int tok = ++token;
        final int w = Math.max(320, U.W / 2), h = Math.max(180, U.H / 2);
        U.IO.execute(() -> {
            final Bitmap bm = bake(w, h, bg, glow);
            U.MAIN.post(() -> { if (tok == token) crossfade(bm); });
        });
    }

    /** Progressive tinted gradient blur derived directly from the active hero background image. */
    void setBlurred(final Bitmap src, final int bg, final Integer tint, final boolean blackTint) {
        if (src == null || src.isRecycled()) { set(bg, tint); return; }
        int hsh = System.identityHashCode(src);
        if (hsh == lastSrcHash && bg == lastBg && blackTint == lastBlackTint
                && (tint == null ? lastGlow == null : tint.equals(lastGlow))) return;
        lastSrcHash = hsh;
        lastBg = bg;
        lastGlow = tint;
        lastBlackTint = blackTint;
        final int tok = ++token;
        U.IO.execute(() -> {
            final Bitmap bm = bakeTintedBlur(src, 320, 180, bg, tint, blackTint);
            U.MAIN.post(() -> { if (tok == token && bm != null) crossfade(bm); });
        });
    }

    private void crossfade(Bitmap bm) {
        ImageView in = showingA ? b : a, out = showingA ? a : b;
        in.setImageBitmap(bm);
        in.animate().cancel();
        in.setAlpha(0f);
        in.bringToFront();
        in.animate().alpha(1f).setDuration(480)
                .withEndAction(() -> { out.setAlpha(0f); out.setImageDrawable(null); })
                .start();
        showingA = !showingA;
    }

    private static float ramp(float t, float[] stops, float[] values) {
        if (t <= stops[0]) return values[0];
        for (int i = 1; i < stops.length; i++) {
            if (t <= stops[i]) {
                float f = (t - stops[i - 1]) / (stops[i] - stops[i - 1]);
                return values[i - 1] + (values[i] - values[i - 1]) * f;
            }
        }
        return values[values.length - 1];
    }

    // Progressive blur mask ramps (sharp upper-right subject, lush creamy blur on bottom & left + frosted top bar)
    private static final float[] BH_STOPS = {0f, 0.38f, 0.66f, 0.84f};
    private static final float[] BH_ALPHA = {0.95f, 0.64f, 0.14f, 0.0f};
    private static final float[] BV_STOPS = {0f, 0.18f, 0.44f, 0.66f, 0.84f, 1f};
    private static final float[] BV_ALPHA = {0.58f, 0.0f, 0.0f, 0.78f, 1.0f, 1.0f};

    /**
     * Bakes a progressive tinted-blur overlay from {@code src}:
     *  1) Center-crops {@code src} into a small 16:9 buffer matching CENTER_CROP framing
     *  2) Runs a fast 3-pass separable Gaussian-like box blur (radius 11 -> lush ~70px bokeh at 1080p)
     *  3) Softly tints the blurred image with the artwork/team colour + dark glass contrast
     *  4) Applies a smooth progressive alpha gradient so the focal artwork stays razor sharp
     */
    static Bitmap bakeTintedBlur(Bitmap src, int w, int h, int bg, Integer tint, boolean blackTint) {
        if (src == null || src.isRecycled() || src.getWidth() <= 0 || src.getHeight() <= 0) {
            return bake(w, h, bg, tint);
        }
        Bitmap small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(small);
        Paint pt = new Paint(Paint.FILTER_BITMAP_FLAG);

        // Center-crop src into (w x h) so the blurred layer aligns with CENTER_CROP behind it
        int sw = src.getWidth(), sh = src.getHeight();
        float srcAsp = sw / (float) sh;
        float dstAsp = w / (float) h;
        Rect srcRect;
        if (srcAsp > dstAsp) {
            int cw = Math.round(sh * dstAsp);
            int x0 = (sw - cw) / 2;
            srcRect = new Rect(x0, 0, x0 + cw, sh);
        } else {
            int ch = Math.round(sw / dstAsp);
            int y0 = (sh - ch) / 2;
            srcRect = new Rect(0, y0, sw, y0 + ch);
        }
        cv.drawBitmap(src, srcRect, new Rect(0, 0, w, h), pt);

        int[] px = new int[w * h];
        small.getPixels(px, 0, w, 0, 0, w, h);

        // 3-pass separable box blur -> rich, creamy Gaussian bokeh
        int[] tmp = new int[w * h];
        int radius = Math.max(10, Math.round(w / 17f)); // ~19 px on 320px wide -> lush ~115px bokeh at 1080p
        for (int pass = 0; pass < 3; pass++) {
            blurH(px, tmp, w, h, radius);
            blurV(tmp, px, w, h, radius);
        }

        // Subtle glass tint (with optional light black veil when blackTint is enabled)
        int darkBase = blackTint ? 0xFF040508 : 0xFF0A0D14;
        float darkMix = blackTint ? 0.66f : 0.52f;
        int glassTint = tint != null ? U.mix(tint, darkBase, darkMix) : U.mix(bg, darkBase, darkMix);
        float tr = Color.red(glassTint), tg = Color.green(glassTint), tb = Color.blue(glassTint);
        final float baseBlack = blackTint ? 0.18f : 0f;

        float[] hx = new float[w];
        for (int x = 0; x < w; x++) hx[x] = ramp(x / (w - 1f), BH_STOPS, BH_ALPHA);

        Random rnd = new Random(42);
        for (int y = 0; y < h; y++) {
            float vy = ramp(y / (h - 1f), BV_STOPS, BV_ALPHA);
            int row = y * w;
            for (int x = 0; x < w; x++) {
                float mask = 1f - (1f - hx[x]) * (1f - vy);
                float outA = mask + baseBlack * (1f - mask);
                if (mask <= 0.002f) {
                    if (baseBlack <= 0f) {
                        px[row + x] = 0;
                    } else {
                        int A = Math.max(0, Math.min(255, (int) (baseBlack * 255f + rnd.nextFloat() - 0.5f)));
                        px[row + x] = A << 24;
                    }
                    continue;
                }
                int c = px[row + x];
                float br = (c >> 16) & 0xFF;
                float bgC = (c >> 8) & 0xFF;
                float bb = c & 0xFF;

                float tintMix = (blackTint ? 0.46f : 0.36f) + (blackTint ? 0.22f : 0.16f) * mask;
                float rBlur = br * (1f - tintMix) + tr * tintMix;
                float gBlur = bgC * (1f - tintMix) + tg * tintMix;
                float bBlur = bb * (1f - tintMix) + tb * tintMix;

                float scale = mask / outA;
                float r = rBlur * scale;
                float g = gBlur * scale;
                float b = bBlur * scale;

                int A = Math.max(0, Math.min(255, (int) (outA * 255f + rnd.nextFloat() - 0.5f)));
                int R = Math.max(0, Math.min(255, (int) (r + rnd.nextFloat() - 0.5f)));
                int G = Math.max(0, Math.min(255, (int) (g + rnd.nextFloat() - 0.5f)));
                int B = Math.max(0, Math.min(255, (int) (b + rnd.nextFloat() - 0.5f)));
                px[row + x] = (A << 24) | (R << 16) | (G << 8) | B;
            }
        }
        small.setPixels(px, 0, w, 0, 0, w, h);
        return small;
    }

    /**
     * Bakes a 100% full-screen Gaussian blur of {@code src} with a subtle dark glass readability tint
     * for Pages 2 (from Page 1's last background) and 4 (from Page 3's sports background).
     */
    static Bitmap bakeFullBlur(Bitmap src, int w, int h, int bg, Integer tint, boolean blackTint) {
        if (src == null || src.isRecycled() || src.getWidth() <= 0 || src.getHeight() <= 0) {
            return bake(w, h, bg, tint);
        }
        Bitmap small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(small);
        Paint pt = new Paint(Paint.FILTER_BITMAP_FLAG);

        int sw = src.getWidth(), sh = src.getHeight();
        float srcAsp = sw / (float) sh;
        float dstAsp = w / (float) h;
        Rect srcRect;
        if (srcAsp > dstAsp) {
            int cw = Math.round(sh * dstAsp);
            int x0 = (sw - cw) / 2;
            srcRect = new Rect(x0, 0, x0 + cw, sh);
        } else {
            int ch = Math.round(sw / dstAsp);
            int y0 = (sh - ch) / 2;
            srcRect = new Rect(0, y0, sw, y0 + ch);
        }
        cv.drawBitmap(src, srcRect, new Rect(0, 0, w, h), pt);

        int[] px = new int[w * h];
        small.getPixels(px, 0, w, 0, 0, w, h);

        // Full 100% Gaussian bokeh blur across the entire viewport
        int[] tmp = new int[w * h];
        int radius = Math.max(12, Math.round(w / 13f)); // ~25 px on 320px -> ~150px full-screen bokeh at 1080p
        for (int pass = 0; pass < 3; pass++) {
            blurH(px, tmp, w, h, radius);
            blurV(tmp, px, w, h, radius);
        }

        int darkBase = blackTint ? 0xFF040508 : 0xFF0B0D14;
        float darkMix = blackTint ? 0.72f : 0.56f;
        int glassTint = tint != null ? U.mix(tint, darkBase, darkMix) : U.mix(bg, darkBase, darkMix);
        float tr = Color.red(glassTint), tg = Color.green(glassTint), tb = Color.blue(glassTint);
        float tintMix = blackTint ? 0.58f : 0.44f;

        Random rnd = new Random(42);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            float br = (c >> 16) & 0xFF;
            float bgC = (c >> 8) & 0xFF;
            float bb = c & 0xFF;
            float r = br * (1f - tintMix) + tr * tintMix;
            float g = bgC * (1f - tintMix) + tg * tintMix;
            float b = bb * (1f - tintMix) + tb * tintMix;
            int R = Math.max(0, Math.min(255, (int) (r + rnd.nextFloat() - 0.5f)));
            int G = Math.max(0, Math.min(255, (int) (g + rnd.nextFloat() - 0.5f)));
            int B = Math.max(0, Math.min(255, (int) (b + rnd.nextFloat() - 0.5f)));
            px[i] = 0xFF000000 | (R << 16) | (G << 8) | B;
        }
        small.setPixels(px, 0, w, 0, 0, w, h);
        return small;
    }

    /**
     * Progressive bottom-only Gaussian blur overlay for the screensaver:
     * keeps the top half of the poster razor sharp and smoothly ramps into 100% creamy
     * Gaussian blur across the bottom half so the fluid animated gradient + logo float above it.
     */
    static Bitmap bakeBottomGaussian(Bitmap src, int w, int h, int tint) {
        if (src == null || src.isRecycled() || src.getWidth() <= 0 || src.getHeight() <= 0) return null;
        Bitmap small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(small);
        Paint pt = new Paint(Paint.FILTER_BITMAP_FLAG);

        int sw = src.getWidth(), sh = src.getHeight();
        float srcAsp = sw / (float) sh, dstAsp = w / (float) h;
        Rect srcRect;
        if (srcAsp > dstAsp) {
            int cw = Math.round(sh * dstAsp);
            srcRect = new Rect((sw - cw) / 2, 0, (sw + cw) / 2, sh);
        } else {
            int ch = Math.round(sw / dstAsp);
            srcRect = new Rect(0, (sh - ch) / 2, sw, (sh + ch) / 2);
        }
        cv.drawBitmap(src, srcRect, new Rect(0, 0, w, h), pt);

        int[] px = new int[w * h];
        small.getPixels(px, 0, w, 0, 0, w, h);
        int[] tmp = new int[w * h];
        int radius = Math.max(12, Math.round(w / 14f)); // ~23px on 320px -> ultra-creamy 100% Gaussian bokeh
        for (int pass = 0; pass < 3; pass++) {
            blurH(px, tmp, w, h, radius);
            blurV(tmp, px, w, h, radius);
        }

        int glassTint = U.mix(tint, 0xFF070910, 0.52f);
        float tr = Color.red(glassTint), tg = Color.green(glassTint), tb = Color.blue(glassTint);
        float[] stops = {0f, 0.44f, 0.64f, 0.80f, 1f};
        float[] alphas = {0f, 0f, 0.55f, 0.94f, 1f};

        Random rnd = new Random(73);
        for (int y = 0; y < h; y++) {
            float a = ramp(y / (h - 1f), stops, alphas);
            int row = y * w;
            if (a <= 0.002f) {
                for (int x = 0; x < w; x++) px[row + x] = 0;
                continue;
            }
            int A = Math.max(0, Math.min(255, (int) (a * 255f + rnd.nextFloat() - 0.5f)));
            for (int x = 0; x < w; x++) {
                int c = px[row + x];
                float r = ((c >> 16) & 0xFF) * 0.70f + tr * 0.30f;
                float g = ((c >> 8) & 0xFF) * 0.70f + tg * 0.30f;
                float b = (c & 0xFF) * 0.70f + tb * 0.30f;
                int R = Math.max(0, Math.min(255, (int) (r + rnd.nextFloat() - 0.5f)));
                int G = Math.max(0, Math.min(255, (int) (g + rnd.nextFloat() - 0.5f)));
                int B = Math.max(0, Math.min(255, (int) (b + rnd.nextFloat() - 0.5f)));
                px[row + x] = (A << 24) | (R << 16) | (G << 8) | B;
            }
        }
        small.setPixels(px, 0, w, 0, 0, w, h);
        return small;
    }

    private static void blurH(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int c = src[row + Math.max(0, Math.min(w - 1, i))];
                sr += (c >> 16) & 0xFF;
                sg += (c >> 8) & 0xFF;
                sb += c & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                dst[row + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int outC = src[row + Math.max(0, x - r)];
                int inC = src[row + Math.min(w - 1, x + r + 1)];
                sr += ((inC >> 16) & 0xFF) - ((outC >> 16) & 0xFF);
                sg += ((inC >> 8) & 0xFF) - ((outC >> 8) & 0xFF);
                sb += (inC & 0xFF) - (outC & 0xFF);
            }
        }
    }

    private static void blurV(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int x = 0; x < w; x++) {
            int sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int c = src[Math.max(0, Math.min(h - 1, i)) * w + x];
                sr += (c >> 16) & 0xFF;
                sg += (c >> 8) & 0xFF;
                sb += c & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int outC = src[Math.max(0, y - r) * w + x];
                int inC = src[Math.min(h - 1, y + r + 1) * w + x];
                sr += ((inC >> 16) & 0xFF) - ((outC >> 16) & 0xFF);
                sg += ((inC >> 8) & 0xFF) - ((outC >> 8) & 0xFF);
                sb += (inC & 0xFF) - (outC & 0xFF);
            }
        }
    }

    // Solid-color gradient fallback (used only when no hero background image is loaded)
    private static final float[] H_STOPS = {0f, 0.42f, 0.78f};
    private static final float[] H_ALPHA = {0.94f, 0.6f, 0.05f};
    private static final float[] V_STOPS = {0f, 0.22f, 0.55f, 0.8f, 1f};
    private static final float[] V_ALPHA = {0.5f, 0f, 0.5f, 0.97f, 1f};
    private static final float[] G_STOPS = {0f, 0.55f, 1f};
    private static final float[] G_ALPHA = {0.16f, 0.05f, 0f};

    static Bitmap bake(int w, int h, int bg, Integer glow) {
        int[] px = new int[w * h];
        Random rnd = new Random(42);
        float[] hx = new float[w];
        for (int x = 0; x < w; x++) hx[x] = ramp(x / (w - 1f), H_STOPS, H_ALPHA);
        float cx = w * 0.18f, cy = h * 1.02f, radius = w * 0.62f;
        float br = Color.red(bg), bgG = Color.green(bg), bb = Color.blue(bg);
        float gr = glow == null ? 0 : Color.red(glow), gg = glow == null ? 0 : Color.green(glow), gb = glow == null ? 0 : Color.blue(glow);
        for (int y = 0; y < h; y++) {
            float va = ramp(y / (h - 1f), V_STOPS, V_ALPHA);
            float dy = y - cy;
            for (int x = 0; x < w; x++) {
                float a = 1f - (1f - hx[x]) * (1f - va);
                float r = br, g = bgG, bl = bb;
                float outA = a;
                if (glow != null) {
                    float dx = x - cx;
                    float ga = ramp((float) Math.sqrt(dx * dx + dy * dy) / radius, G_STOPS, G_ALPHA);
                    float na = ga + outA * (1f - ga);
                    if (na > 0) {
                        r = (gr * ga + r * outA * (1f - ga)) / na;
                        g = (gg * ga + g * outA * (1f - ga)) / na;
                        bl = (gb * ga + bl * outA * (1f - ga)) / na;
                    }
                    outA = na;
                }
                int A = Math.max(0, Math.min(255, (int) (outA * 255f + rnd.nextFloat() - 0.5f)));
                int R = Math.max(0, Math.min(255, (int) (r + rnd.nextFloat() - 0.5f)));
                int G = Math.max(0, Math.min(255, (int) (g + rnd.nextFloat() - 0.5f)));
                int B = Math.max(0, Math.min(255, (int) (bl + rnd.nextFloat() - 0.5f)));
                px[y * w + x] = (A << 24) | (R << 16) | (G << 8) | B;
            }
        }
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bm.setPixels(px, 0, w, 0, 0, w, h);
        return bm;
    }
}
