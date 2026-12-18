package com.horizon.home;

import android.service.dreams.DreamService;
import android.widget.FrameLayout;

/**
 * Custom Android TV Screensaver (DreamService) displaying the 4-second BetterPosters
 * poster & logo slideshow with a fluid animated Gaussian blur gradient on the bottom.
 */
public class HorizonDream extends DreamService {
    private PosterScreensaverView saver;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);

        saver = new PosterScreensaverView(this);
        setContentView(saver, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (saver != null) saver.start();
    }

    @Override
    public void onDreamingStopped() {
        super.onDreamingStopped();
        if (saver != null) saver.stop();
    }

    @Override
    public void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (saver != null) saver.stop();
    }
}
