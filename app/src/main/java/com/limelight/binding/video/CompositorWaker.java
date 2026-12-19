package com.limelight.binding.video;

import android.annotation.TargetApi;
import android.os.Build;
import android.view.SurfaceControl;

/**
 * Requests a compositor pass for every V-sync, before the video frame for it is ready.
 *
 * Some MediaTek TVs (Sony XR-65X90L) reset the compositor's V-sync prediction about 2 ms after most
 * passes. If the next pass is only requested after that, the compositor often sleeps through a whole
 * V-sync, even though the frame was queued in time. Requests made before the reset are never missed.
 */
@TargetApi(Build.VERSION_CODES.Q)
class CompositorWaker {
    // Never attached to the display, so updating it has no visible effect
    private final SurfaceControl offscreenSurface = new SurfaceControl.Builder()
            .setName("Moonlight compositor waker")
            .build();
    private final SurfaceControl.Transaction transaction = new SurfaceControl.Transaction();

    void requestPass() {
        transaction.setVisibility(offscreenSurface, false).apply();
    }

    void release() {
        transaction.close();
        offscreenSurface.release();
    }
}
