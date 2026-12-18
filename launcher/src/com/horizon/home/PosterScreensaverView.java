package com.horizon.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Cinematic BetterPosters slideshow screensaver shared by HorizonDream (Android TV DreamService)
 * and HomeActivity ambient mode:
 *  - Crossfades BetterPosters HD poster backgrounds + official PNG title logos every 10 seconds
 *  - Gentle Ken Burns slow drift/zoom on each slide
 *  - Clean progressive bottom Gaussian blur + subtle bottom scrim for logo & clock legibility
 */
final class PosterScreensaverView extends FrameLayout {
    private static final long SLIDE_INTERVAL_MS = 10000L;
    private static final long CROSSFADE_MS = 850L;

    private final ImageView[] bgLayers = new ImageView[2];
    private final ImageView[] blurLayers = new ImageView[2];
    private final View bottomScrim;
    private final LinearLayout logoBox;
    private final ImageView logoView;
    private final TextView titleFallback, metaView, clockView;

    private List<BetterPosters.Slide> slides = new ArrayList<>();
    private int currentIdx = -1;
    private int frontLayer = 0;
    private boolean running;
    private int loadToken;

    // Preloaded next slide so every 4-second swap is instantaneous
    private int preloadedIdx = -1;
    private Bitmap preloadedBg, preloadedLogo, preloadedBlur;
    private int preloadedGlow = 0xFF3A5CCC;

    private final Runnable advanceTick = this::advanceSlide;
    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            updateClock();
            U.MAIN.postDelayed(this, 15000L);
        }
    };

    PosterScreensaverView(Context c) {
        super(c);
        if (c instanceof android.app.Activity) U.init((android.app.Activity) c);
        V.init(c);
        setBackgroundColor(0xFF06070B);

        // Layer 1: Dual crossfading full-screen poster backgrounds
        for (int i = 0; i < 2; i++) {
            bgLayers[i] = new ImageView(c);
            bgLayers[i].setScaleType(ImageView.ScaleType.CENTER_CROP);
            bgLayers[i].setAlpha(0f);
            addView(bgLayers[i], new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }

        // Layer 2: Progressive bottom Gaussian blur matching the active poster
        for (int i = 0; i < 2; i++) {
            blurLayers[i] = new ImageView(c);
            blurLayers[i].setScaleType(ImageView.ScaleType.FIT_XY);
            blurLayers[i].setAlpha(0f);
            addView(blurLayers[i], new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }

        // Layer 3: Subtle static bottom readability scrim (no animated color gradient)
        bottomScrim = Ui.gradient(c, GradientDrawable.Orientation.TOP_BOTTOM, 0x00000000, 0x4005070C, 0xB805070C);
        addView(bottomScrim, U.flp(LayoutParams.MATCH_PARENT, V.dp(250), Gravity.BOTTOM));

        // Layer 4: Bottom-left Poster Logo + subtle metadata line
        logoBox = new LinearLayout(c);
        logoBox.setOrientation(LinearLayout.VERTICAL);
        logoBox.setGravity(Gravity.START | Gravity.BOTTOM);

        logoView = new ImageView(c);
        logoView.setScaleType(ImageView.ScaleType.FIT_START);
        logoView.setAdjustViewBounds(true);
        logoView.setVisibility(View.GONE);
        logoBox.addView(logoView, new LinearLayout.LayoutParams(V.dp(360), V.dp(96)));

        titleFallback = V.text(c, "", 36, 800, V.TEXT);
        titleFallback.setLetterSpacing(-0.025f);
        titleFallback.setMaxLines(2);
        titleFallback.setVisibility(View.GONE);
        logoBox.addView(titleFallback, new LinearLayout.LayoutParams(V.dp(520), LayoutParams.WRAP_CONTENT));

        metaView = V.dim(V.text(c, "", 12, 600, V.TEXT), 0.78f);
        metaView.setSingleLine(true);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        mlp.topMargin = V.dp(10);
        logoBox.addView(metaView, mlp);

        LayoutParams llp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        llp.leftMargin = V.dp(54);
        llp.bottomMargin = V.dp(44);
        addView(logoBox, llp);

        // Layer 5: Minimal ambient live clock in bottom-right
        clockView = V.text(c, "", 32, 300, U.alpha(V.TEXT, 0.92f));
        clockView.setLetterSpacing(0.02f);
        LayoutParams clp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        clp.rightMargin = V.dp(54);
        clp.bottomMargin = V.dp(42);
        addView(clockView, clp);
    }

    void start() {
        if (running) return;
        running = true;
        currentIdx = -1;
        clearPreload();
        updateClock();
        U.MAIN.removeCallbacks(clockTick);
        U.MAIN.postDelayed(clockTick, 15000L);

        BetterPosters.loadSlideshow(getContext(), false, list -> {
            if (!running) return;
            if (list != null && !list.isEmpty()) {
                slides = new ArrayList<>(list);
                if (currentIdx < 0) advanceSlide();
            }
        });
    }

    void stop() {
        running = false;
        loadToken++;
        U.MAIN.removeCallbacks(advanceTick);
        U.MAIN.removeCallbacks(clockTick);
        for (int i = 0; i < 2; i++) {
            bgLayers[i].animate().cancel();
            bgLayers[i].setImageDrawable(null);
            bgLayers[i].setAlpha(0f);
            blurLayers[i].animate().cancel();
            blurLayers[i].setImageDrawable(null);
            blurLayers[i].setAlpha(0f);
        }
        logoView.setImageDrawable(null);
        clearPreload();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stop();
    }

    private void updateClock() {
        if (clockView != null) clockView.setText(DateFormat.getTimeFormat(getContext()).format(new Date()));
    }

    private void clearPreload() {
        preloadedIdx = -1;
        preloadedBg = null;
        preloadedLogo = null;
        preloadedBlur = null;
    }

    private void advanceSlide() {
        if (!running || slides.isEmpty()) return;
        U.MAIN.removeCallbacks(advanceTick);
        final int nextIdx = (currentIdx + 1) % slides.size();
        currentIdx = nextIdx;
        final BetterPosters.Slide slide = slides.get(nextIdx);
        final int tok = ++loadToken;

        // Fast path: already preloaded!
        if (preloadedIdx == nextIdx && preloadedBg != null && !preloadedBg.isRecycled()) {
            Bitmap bg = preloadedBg, lg = preloadedLogo, bl = preloadedBlur;
            int glow = preloadedGlow;
            clearPreload();
            showSlide(slide, bg, lg, bl, glow);
            scheduleNextAndPreload();
            return;
        }

        // Load current slide on background thread, then schedule next
        final Context app = getContext().getApplicationContext();
        U.IO.execute(() -> {
            final Bitmap bg = loadBg(app, slide.background);
            final Bitmap lg = !TextUtils.isEmpty(slide.logo) ? Img.loadSync(app, slide.logo, V.dp(420)) : null;
            final int glow = extractGlow(bg);
            final Bitmap bl = bg != null ? Shade.bakeBottomGaussian(bg, 320, 180, glow) : null;
            U.MAIN.post(() -> {
                if (!running || tok != loadToken) return;
                if (bg != null) {
                    showSlide(slide, bg, lg, bl, glow);
                    scheduleNextAndPreload();
                } else {
                    // Skip broken image cleanly after brief delay
                    U.MAIN.postDelayed(advanceTick, 500L);
                }
            });
        });
    }

    private void scheduleNextAndPreload() {
        if (!running || slides.isEmpty()) return;
        U.MAIN.removeCallbacks(advanceTick);
        U.MAIN.postDelayed(advanceTick, SLIDE_INTERVAL_MS);

        if (slides.size() <= 1) return;
        final int upcoming = (currentIdx + 1) % slides.size();
        final BetterPosters.Slide nextSlide = slides.get(upcoming);
        final int tok = loadToken;
        final Context app = getContext().getApplicationContext();
        U.IO.execute(() -> {
            final Bitmap bg = loadBg(app, nextSlide.background);
            final Bitmap lg = !TextUtils.isEmpty(nextSlide.logo) ? Img.loadSync(app, nextSlide.logo, V.dp(420)) : null;
            final int glow = extractGlow(bg);
            final Bitmap bl = bg != null ? Shade.bakeBottomGaussian(bg, 320, 180, glow) : null;
            U.MAIN.post(() -> {
                if (!running || tok != loadToken || bg == null) return;
                preloadedIdx = upcoming;
                preloadedBg = bg;
                preloadedLogo = lg;
                preloadedBlur = bl;
                preloadedGlow = glow;
            });
        });
    }

    private Bitmap loadBg(Context app, String url) {
        if (TextUtils.isEmpty(url)) return null;
        return Img.loadSync(app, Img.sized(url, "w1280"), HomeActivity.WALL_W);
    }

    private int extractGlow(Bitmap bm) {
        if (bm == null) return V.themeColor();
        Integer ext = ArtColor.extract(bm);
        return ext != null ? ArtColor.asGlow(ext) : V.themeColor();
    }

    private void showSlide(BetterPosters.Slide slide, Bitmap bg, Bitmap logo, Bitmap blur, int glow) {
        final int inIdx = 1 - frontLayer;
        final int outIdx = frontLayer;
        frontLayer = inIdx;

        // 1. Crossfade full-screen poster background + smooth Ken Burns drift
        final ImageView bgIn = bgLayers[inIdx], bgOut = bgLayers[outIdx];
        bgIn.animate().cancel();
        bgIn.setImageBitmap(bg);
        bgIn.setAlpha(0f);
        bgIn.setScaleX(1.00f);
        bgIn.setScaleY(1.00f);
        bgIn.bringToFront();
        bgIn.animate()
                .alpha(1f)
                .setDuration(CROSSFADE_MS)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (frontLayer == inIdx) {
                        bgOut.animate().cancel();
                        bgOut.setAlpha(0f);
                        bgOut.setImageDrawable(null);
                    }
                })
                .start();
        bgIn.animate()
                .scaleX(1.065f)
                .scaleY(1.065f)
                .setDuration(SLIDE_INTERVAL_MS + CROSSFADE_MS)
                .setInterpolator(new LinearInterpolator())
                .start();

        // 2. Crossfade bottom progressive Gaussian blur layer
        final ImageView blIn = blurLayers[inIdx], blOut = blurLayers[outIdx];
        blIn.animate().cancel();
        if (blur != null) blIn.setImageBitmap(blur);
        blIn.setAlpha(0f);
        blIn.bringToFront();
        blIn.animate()
                .alpha(1f)
                .setDuration(CROSSFADE_MS)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (frontLayer == inIdx) {
                        blOut.animate().cancel();
                        blOut.setAlpha(0f);
                        blOut.setImageDrawable(null);
                    }
                })
                .start();

        // Keep subtle scrim, logo & clock cleanly above the image layers
        bottomScrim.bringToFront();
        logoBox.bringToFront();
        clockView.bringToFront();

        // 3. Animate Poster Logo + metadata in gently
        logoBox.animate().cancel();
        logoBox.setAlpha(0f);
        logoBox.setTranslationY(V.dpf(14));
        if (logo != null) {
            logoView.setImageBitmap(logo);
            logoView.setVisibility(View.VISIBLE);
            titleFallback.setVisibility(View.GONE);
        } else {
            logoView.setImageDrawable(null);
            logoView.setVisibility(View.GONE);
            titleFallback.setText(slide.title);
            titleFallback.setVisibility(View.VISIBLE);
        }
        String m = slide.metaLine();
        metaView.setText(m);
        metaView.setVisibility(TextUtils.isEmpty(m) ? View.GONE : View.VISIBLE);
        logoBox.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(680)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }
}
