package com.limelight.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.grid.assets.BoxArt;

/**
 * Covers the stream with the box art and the connection progress until the stream starts.
 *
 * All methods must be called on the main thread.
 */
public class LoadingScreen {
    private final Activity activity;
    private final View screenView;
    private final ImageView posterView;
    private final TextView statusView;

    public LoadingScreen(Activity activity) {
        this.activity = activity;
        this.screenView = activity.findViewById(R.id.loadingScreen);
        this.posterView = activity.findViewById(R.id.loadingPoster);
        this.statusView = activity.findViewById(R.id.loadingStatus);
    }

    public void show(String title, String computerUuid, int appId) {
        TextView titleView = activity.findViewById(R.id.loadingTitle);
        titleView.setText(title);
        statusView.setText(R.string.conn_establishing_msg);
        screenView.setVisibility(View.VISIBLE);

        if (computerUuid != null) {
            new Thread(() -> loadPoster(computerUuid, appId), "LoadingPoster").start();
        }
    }

    public void setStatus(String status) {
        statusView.setText(status);
    }

    public void hide() {
        screenView.setVisibility(View.GONE);

        // The stream may run for hours, so don't keep the images
        screenView.setBackground(null);
        posterView.setImageDrawable(null);
    }

    public boolean isVisible() {
        return screenView.getVisibility() == View.VISIBLE;
    }

    private void loadPoster(String computerUuid, int appId) {
        Bitmap poster = BoxArt.loadPoster(activity, computerUuid, appId);
        if (poster != null) {
            DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            Bitmap backdrop = BoxArt.createBackdrop(poster, (double) metrics.widthPixels / metrics.heightPixels);
            activity.runOnUiThread(() -> showPoster(poster, backdrop));
        }
    }

    private void showPoster(Bitmap poster, Bitmap backdrop) {
        if (isVisible()) {
            posterView.setImageBitmap(poster);
            posterView.setVisibility(View.VISIBLE);
            screenView.setBackground(new BitmapDrawable(activity.getResources(), backdrop));
        }
    }
}
