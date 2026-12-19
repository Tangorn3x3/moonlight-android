package com.limelight.binding.video;

/**
 * Makes the compositor run on every V-sync, whether or not the video frame for it is ready.
 *
 * Some MediaTek TVs (Sony XR-65X90L) reset the compositor's V-sync prediction about 2 ms after most
 * passes. If the next pass is only requested after that, the compositor often sleeps through a whole
 * V-sync, even though the frame was queued in time. While a transaction is waiting for its present
 * time, the compositor requests the next pass itself at the start of each pass, which is early
 * enough. So we always keep an empty one waiting, far enough ahead to survive a late callback.
 */
class CompositorWaker {
    private static final double NS_PER_SECOND = 1_000_000_000;

    // Half a period keeps the time away from the moments when the compositor compares it
    private static final double PERIODS_AHEAD = 3.5;

    private final long waitNs;

    private CompositorWaker(float displayRefreshRate) {
        this.waitNs = (long)(PERIODS_AHEAD * NS_PER_SECOND / displayRefreshRate);
    }

    /**
     * @return null if the OS doesn't support this
     */
    static CompositorWaker create(float displayRefreshRate) {
        return loadTransactionApi() ? new CompositorWaker(displayRefreshRate) : null;
    }

    void onVsync(long vsyncNs) {
        applyEmptyTransaction(vsyncNs + waitNs);
    }

    private static native boolean loadTransactionApi();
    private static native void applyEmptyTransaction(long desiredPresentTimeNs);
}
