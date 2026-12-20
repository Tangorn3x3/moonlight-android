package com.limelight.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;

import com.limelight.grid.assets.BoxArt;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shows the box art of the selected app behind the whole app list.
 *
 * All methods must be called on the main thread.
 */
public class AppBackdrop {
    // Don't load every box art while the user quickly moves through the list
    private static final int SELECTION_DELAY_MS = 250;
    private static final int FADE_MS = 400;

    private final Activity activity;
    private final String computerUuid;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private int selectedAppId;
    private int shownAppId;
    private Drawable shownBackdrop;

    public AppBackdrop(Activity activity, String computerUuid) {
        this.activity = activity;
        this.computerUuid = computerUuid;
    }

    public void select(int appId) {
        selectedAppId = appId;
        handler.removeCallbacksAndMessages(null);
        if (appId != shownAppId) {
            handler.postDelayed(() -> executor.execute(() -> load(appId)), SELECTION_DELAY_MS);
        }
    }

    public void release() {
        handler.removeCallbacksAndMessages(null);
        executor.shutdownNow();
    }

    private void load(int appId) {
        Bitmap poster = BoxArt.loadPoster(activity, computerUuid, appId);
        if (poster != null) {
            DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            Bitmap backdrop = BoxArt.createBackdrop(poster, (double) metrics.widthPixels / metrics.heightPixels);
            activity.runOnUiThread(() -> show(appId, new BitmapDrawable(activity.getResources(), backdrop)));
        }
    }

    private void show(int appId, Drawable backdrop) {
        if (appId != selectedAppId || activity.isDestroyed()) {
            return;
        }

        if (shownBackdrop == null) {
            activity.getWindow().setBackgroundDrawable(backdrop);
        }
        else {
            TransitionDrawable transition = new TransitionDrawable(new Drawable[] {shownBackdrop, backdrop});
            activity.getWindow().setBackgroundDrawable(transition);
            transition.startTransition(FADE_MS);
        }
        shownBackdrop = backdrop;
        shownAppId = appId;
    }
}
