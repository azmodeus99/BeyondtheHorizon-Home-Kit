package com.horizon.home;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * System-wide Twilight-style blue-light filter & brightness dimmer.
 * Renders a non-touchable, non-focusable overlay via HomeButtonService (TYPE_ACCESSIBILITY_OVERLAY)
 * with TYPE_APPLICATION_OVERLAY fallback, and also updates Settings.System.SCREEN_BRIGHTNESS when permitted.
 */
final class NightFilter {
    private static final String TAG = "HorizonNight";

    static final String P_ON = "nf_enabled";
    static final String P_MODE = "nf_mode";           // "yellow" | "black"
    static final String P_INTENSITY = "nf_intensity"; // 0..80 (%)
    static final String P_BRIGHT = "nf_brightness";   // 20..100 (%)

    static final String MODE_YELLOW = "yellow";
    static final String MODE_BLACK = "black";

    private static View overlayView;
    private static WindowManager overlayWm;
    private static int overlayType;
    private static Context serviceCtx;

    private NightFilter() {}

    static boolean isEnabled(Context c) { return U.prefs(c).getBoolean(P_ON, false); }
    static String mode(Context c) { return U.prefs(c).getString(P_MODE, MODE_YELLOW); }
    static int intensity(Context c) { return clamp(U.prefs(c).getInt(P_INTENSITY, 35), 0, 80); }
    static int brightness(Context c) { return clamp(U.prefs(c).getInt(P_BRIGHT, 100), 20, 100); }

    static boolean isActive(Context c) {
        return isEnabled(c) && (intensity(c) > 0 || brightness(c) < 100);
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    /** Called by HomeButtonService when connected so the overlay lives system-wide across all apps. */
    static void attachService(Context svc) {
        serviceCtx = svc;
        U.MAIN.post(() -> apply(svc));
    }

    static void detachService() {
        U.MAIN.post(() -> {
            removeOverlay();
            serviceCtx = null;
        });
    }

    /** Compute the single composited ARGB tint (warm amber blue-light filter + black dim layer). */
    static int computeTintColor(Context c) {
        if (!isEnabled(c)) return 0x00000000;
        String m = mode(c);
        int inten = intensity(c);
        int bright = brightness(c);

        // Layer 1 (filter color): Warm Yellow/Amber (#FF6F00) or Pure Black (#000000)
        float a1 = 0f;
        float r1 = 0f, g1 = 0f, b1 = 0f;
        if (MODE_YELLOW.equals(m)) {
            a1 = (inten / 100f) * 0.72f;
            r1 = 1.0f; g1 = 0.44f; b1 = 0.0f;
        } else {
            a1 = (inten / 100f) * 0.80f;
        }

        // Layer 2 (brightness reduction): pure black dimming for HDMI TVs where backlight setting is ignored
        float a2 = ((100 - bright) / 100f) * 0.82f;

        // Porter-Duff SrcOver: layer 2 (black) over layer 1 (filter)
        float outA = a2 + a1 * (1f - a2);
        if (outA <= 0.004f) return 0x00000000;
        // Safety cap so screen is never completely unreadable pitch black
        float cappedA = Math.min(0.86f, outA);
        float outR = (a1 * (1f - a2) * r1) / outA;
        float outG = (a1 * (1f - a2) * g1) / outA;
        float outB = (a1 * (1f - a2) * b1) / outA;

        return Color.argb(
                Math.round(cappedA * 255f),
                Math.round(outR * 255f),
                Math.round(outG * 255f),
                Math.round(outB * 255f));
    }

    /** Apply current settings system-wide immediately. */
    static void apply(Context c) {
        if (c == null) return;
        Context host = serviceCtx != null ? serviceCtx : c.getApplicationContext();

        // 1. Update Android system brightness setting if permitted
        applySystemBrightness(host);

        // 2. Update or remove the system-wide overlay window
        int tint = computeTintColor(host);
        if (Color.alpha(tint) == 0) {
            removeOverlay();
            return;
        }

        int desiredType = serviceCtx != null
                ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                : WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;

        if (desiredType == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY && !Settings.canDrawOverlays(host)) {
            return;
        }

        if (overlayView != null && overlayType != desiredType) {
            removeOverlay();
        }

        try {
            if (overlayView == null) {
                WindowManager wm = (WindowManager) host.getSystemService(Context.WINDOW_SERVICE);
                if (wm == null) return;
                View v = new View(host);
                v.setBackgroundColor(tint);
                int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        desiredType, flags, PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.START;
                if (Build.VERSION.SDK_INT >= 28) {
                    lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                }
                wm.addView(v, lp);
                overlayView = v;
                overlayWm = wm;
                overlayType = desiredType;
            } else {
                overlayView.setBackgroundColor(tint);
            }
        } catch (Throwable t) {
            Log.w(TAG, "overlay apply failed (type=" + desiredType + ")", t);
        }
    }

    private static void removeOverlay() {
        if (overlayView != null && overlayWm != null) {
            try { overlayWm.removeViewImmediate(overlayView); } catch (Throwable ignored) {}
        }
        overlayView = null;
        overlayWm = null;
        overlayType = 0;
    }

    private static void applySystemBrightness(Context c) {
        try {
            if (!Settings.System.canWrite(c)) return;
            int pct = isEnabled(c) ? brightness(c) : 100;
            int val = clamp(Math.round(pct * 2.55f), 10, 255);
            Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, val);
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ Interactive Twilight Control Dialog

    static void showDialog(final Activity a, final Runnable onChanged) {
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dlg.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        final LinearLayout card = U.col(a);
        card.setPadding(V.dp(24), V.dp(20), V.dp(24), V.dp(20));
        card.setBackground(V.shape(0xF212151E, 22, 0x33FFFFFF));
        card.setClipChildren(false);
        card.setClipToPadding(false);

        // Header
        LinearLayout head = U.row(a);
        FrameLayout badge = new FrameLayout(a);
        badge.setBackground(V.shape(V.GLASS_STRONG, 16, V.LINE));
        Icon moon = new Icon(a, Icon.MOON);
        moon.setColor(0xFFFFC168);
        badge.addView(moon, U.flp(V.dp(15), V.dp(15), Gravity.CENTER));
        head.addView(badge, new LinearLayout.LayoutParams(V.dp(32), V.dp(32)));

        LinearLayout ht = U.col(a);
        ht.addView(V.text(a, "Night Filter & Brightness", 16, 800, V.TEXT));
        ht.addView(V.dim(V.text(a, "Applied system-wide across all apps  \u00b7  Use \u25c0 \u25b6 to adjust", 9.5f, 500, V.TEXT), 0.65f));
        LinearLayout.LayoutParams htlp = new LinearLayout.LayoutParams(0, U.WRAP, 1f);
        htlp.leftMargin = V.dp(12);
        head.addView(ht, htlp);
        card.addView(head, new LinearLayout.LayoutParams(V.dp(460), U.WRAP));

        final TextView[] statusVal = new TextView[1];
        final TextView[] modeVal = new TextView[1];
        final TextView[] intenVal = new TextView[1];
        final View[] intenFill = new View[1];
        final TextView[] brightVal = new TextView[1];
        final View[] brightFill = new View[1];

        final Runnable refreshUi = () -> {
            boolean on = isEnabled(a);
            String m = mode(a);
            int inten = intensity(a);
            int br = brightness(a);
            if (statusVal[0] != null) statusVal[0].setText(on ? "ON" : "OFF");
            if (modeVal[0] != null) modeVal[0].setText(MODE_YELLOW.equals(m) ? "Warm Yellow (Blue Light)" : "Black Filter");
            if (intenVal[0] != null) intenVal[0].setText(inten + "%");
            if (intenFill[0] != null) {
                intenFill[0].setScaleX(Math.max(0.01f, inten / 80f));
                intenFill[0].setBackground(V.shape(MODE_YELLOW.equals(m) ? 0xFFFF9838 : 0xFFAAB4C8, 3, 0));
            }
            if (brightVal[0] != null) brightVal[0].setText(br + "%");
            if (brightFill[0] != null) brightFill[0].setScaleX(Math.max(0.01f, br / 100f));
            apply(a);
            if (onChanged != null) onChanged.run();
        };

        // Row 1: Master Toggle
        LinearLayout rToggle = controlRow(a, "Night Filter", "ON", statusVal, null, null,
                () -> {
                    U.prefs(a).edit().putBoolean(P_ON, !isEnabled(a)).apply();
                    refreshUi.run();
                },
                dir -> {
                    U.prefs(a).edit().putBoolean(P_ON, dir > 0).apply();
                    refreshUi.run();
                });
        card.addView(rToggle, marginTop(16));

        // Row 2: Filter Color Mode (Warm Yellow vs Black)
        LinearLayout rMode = controlRow(a, "Filter Color", "Warm Yellow", modeVal, null, null,
                () -> {
                    String next = MODE_YELLOW.equals(mode(a)) ? MODE_BLACK : MODE_YELLOW;
                    U.prefs(a).edit().putBoolean(P_ON, true).putString(P_MODE, next).apply();
                    refreshUi.run();
                },
                dir -> {
                    String next = MODE_YELLOW.equals(mode(a)) ? MODE_BLACK : MODE_YELLOW;
                    U.prefs(a).edit().putBoolean(P_ON, true).putString(P_MODE, next).apply();
                    refreshUi.run();
                });
        card.addView(rMode, marginTop(8));

        // Row 3: Filter Intensity Slider (0% - 80%)
        LinearLayout rInten = controlRow(a, "Filter Intensity", "35%", intenVal, intenFill, 0xFFFF9838,
                () -> {
                    int next = intensity(a) + 10;
                    if (next > 80) next = 0;
                    U.prefs(a).edit().putBoolean(P_ON, true).putInt(P_INTENSITY, next).apply();
                    refreshUi.run();
                },
                dir -> {
                    int next = clamp(intensity(a) + dir * 5, 0, 80);
                    U.prefs(a).edit().putBoolean(P_ON, true).putInt(P_INTENSITY, next).apply();
                    refreshUi.run();
                });
        card.addView(rInten, marginTop(8));

        // Row 4: System Brightness Slider (20% - 100%)
        LinearLayout rBright = controlRow(a, "System Brightness", "100%", brightVal, brightFill, V.accent(),
                () -> {
                    int next = brightness(a) - 15;
                    if (next < 25) next = 100;
                    U.prefs(a).edit().putBoolean(P_ON, true).putInt(P_BRIGHT, next).apply();
                    refreshUi.run();
                },
                dir -> {
                    int next = clamp(brightness(a) + dir * 5, 20, 100);
                    U.prefs(a).edit().putBoolean(P_ON, true).putInt(P_BRIGHT, next).apply();
                    refreshUi.run();
                });
        card.addView(rBright, marginTop(8));

        // Quick Presets Row (exact Home top bar V.pill style!)
        TextView pHead = V.dim(V.caps(a, "Quick Presets", 8, V.TEXT), 0.55f);
        card.addView(pHead, marginTop(14));

        LinearLayout presets = U.row(a);
        presets.setClipChildren(false);
        presets.setClipToPadding(false);
        presets.addView(presetPill(a, "Warm Reading", () -> {
            U.prefs(a).edit().putBoolean(P_ON, true).putString(P_MODE, MODE_YELLOW).putInt(P_INTENSITY, 25).putInt(P_BRIGHT, 85).apply();
            refreshUi.run();
        }));
        presets.addView(presetPill(a, "Bedtime", () -> {
            U.prefs(a).edit().putBoolean(P_ON, true).putString(P_MODE, MODE_YELLOW).putInt(P_INTENSITY, 45).putInt(P_BRIGHT, 60).apply();
            refreshUi.run();
        }), pillGap());
        presets.addView(presetPill(a, "Cinema Dim", () -> {
            U.prefs(a).edit().putBoolean(P_ON, true).putString(P_MODE, MODE_BLACK).putInt(P_INTENSITY, 25).putInt(P_BRIGHT, 75).apply();
            refreshUi.run();
        }), pillGap());
        presets.addView(presetPill(a, "Turn Off", () -> {
            U.prefs(a).edit().putBoolean(P_ON, false).putInt(P_BRIGHT, 100).apply();
            refreshUi.run();
        }), pillGap());
        card.addView(presets, marginTop(8));

        refreshUi.run();
        dlg.setContentView(card);
        dlg.show();
        rToggle.post(rToggle::requestFocus);
    }

    private interface StepCb { void step(int dir); }

    private static LinearLayout controlRow(Context c, String label, String initVal,
                                           TextView[] outVal, View[] outFill, Integer barColor,
                                           final Runnable onClick, final StepCb onStep) {
        final LinearLayout box = U.col(c);
        box.setFocusable(true);
        box.setFocusableInTouchMode(true);
        box.setPadding(V.dp(14), V.dp(10), V.dp(14), V.dp(10));
        box.setBackground(V.shape(V.GLASS, 14, V.LINE));

        LinearLayout top = U.row(c);
        TextView lbl = V.text(c, label, 12, 700, V.TEXT);
        top.addView(lbl, new LinearLayout.LayoutParams(0, U.WRAP, 1f));
        TextView val = V.text(c, initVal, 11.5f, 700, V.TEXT);
        val.setSingleLine(true);
        top.addView(val);
        outVal[0] = val;
        box.addView(top, new LinearLayout.LayoutParams(U.MATCH, U.WRAP));

        FrameLayout trackRef = null;
        if (outFill != null) {
            FrameLayout track = new FrameLayout(c);
            track.setBackground(V.shape(0x33FFFFFF, 3, 0));
            View fill = new View(c);
            fill.setPivotX(0);
            fill.setBackground(V.shape(barColor != null ? barColor : V.accent(), 3, 0));
            track.addView(fill, new FrameLayout.LayoutParams(U.MATCH, U.MATCH));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(U.MATCH, V.dp(5));
            tlp.topMargin = V.dp(8);
            box.addView(track, tlp);
            outFill[0] = fill;
            trackRef = track;
        }
        final FrameLayout fTrack = trackRef;

        box.setOnFocusChangeListener((v, has) -> {
            box.setBackground(has ? V.shape(V.TEXT, 14, 0) : V.shape(V.GLASS, 14, V.LINE));
            V.tint(box, has ? V.INK : V.TEXT);
            if (fTrack != null) fTrack.setBackground(V.shape(has ? 0x33000000 : 0x33FFFFFF, 3, 0));
            box.animate().scaleX(has ? 1.02f : 1f).scaleY(has ? 1.02f : 1f)
                    .setDuration(140).setInterpolator(new DecelerateInterpolator()).start();
        });
        box.setOnClickListener(v -> onClick.run());
        box.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { onStep.step(-1); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { onStep.step(1); return true; }
            return false;
        });
        return box;
    }

    private static LinearLayout presetPill(Context c, String label, Runnable onClick) {
        LinearLayout p = V.pill(c, 30, 12, 12);
        TextView tv = V.text(c, label, 10.5f, 700, V.TEXT);
        tv.setSingleLine(true);
        int w = (int) Math.ceil(tv.getPaint().measureText(label)) + V.dp(6);
        p.addView(tv, new LinearLayout.LayoutParams(w, U.WRAP));
        V.tint(p, V.TEXT);
        p.setOnClickListener(v -> onClick.run());
        return p;
    }

    private static LinearLayout.LayoutParams marginTop(float dp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(U.MATCH, U.WRAP);
        p.topMargin = V.dp(dp);
        return p;
    }

    private static LinearLayout.LayoutParams pillGap() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(U.WRAP, V.dp(30));
        p.leftMargin = V.dp(8);
        return p;
    }
}
