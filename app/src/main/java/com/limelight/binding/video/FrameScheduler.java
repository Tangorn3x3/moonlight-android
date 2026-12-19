package com.limelight.binding.video;

import com.limelight.LimeLog;

import java.util.Arrays;

/**
 * Assigns each decoded frame to its own compositor pass.
 *
 * Frames arrive with a random and slowly drifting phase relative to V-sync. If they arrive right
 * when the compositor latches buffers, normal jitter puts two frames into one pass (losing one) and
 * none into the next. This keeps consecutive frames in consecutive passes and only moves the
 * schedule when the safety margin runs out, or when it's large enough to give a whole pass back.
 */
class FrameScheduler {
    private static final long NS_PER_SECOND = 1_000_000_000L;
    private static final long NS_PER_US = 1_000L;

    private static final long INITIAL_MARGIN_NS = 4_000_000L;
    private static final long MIN_MARGIN_NS = 1_000_000L;
    private static final long SPARE_MARGIN_NS = 4_000_000L;

    // With a usual margin below this, running out of it means the phase has drifted. With a larger
    // one, it's just a single late frame and the schedule must not change.
    private static final long TIGHT_MARGIN_NS = 7_000_000L;
    private static final int MARGIN_SMOOTHING = 16;
    private static final int MARGIN_WINDOW_FRAMES = 120;
    private static final int MARGIN_OUTLIERS = 2;

    // Display.getPresentationDeadlineNanos() includes 1 ms of padding
    private static final long DEADLINE_PADDING_NS = 1_000_000L;
    private static final int REFRESH_RATE_TOLERANCE = 3;
    private static final int VSYNC_SMOOTHING = 8;

    private final long periodNs;
    private final long passOffsetNs;
    private final long passToPresentNs;
    private final boolean multipleFramesPerPass;

    private long vsyncNs;
    private long vsyncIndex;

    private boolean scheduledAnyFrame;
    private long lastPass;
    private long usualMarginNs;

    private final long[] margins = new long[MARGIN_WINDOW_FRAMES];
    private int marginCount;

    FrameScheduler(float displayRefreshRate, long presentationDeadlineNs, int streamFps) {
        this.periodNs = (long)(NS_PER_SECOND / (double)displayRefreshRate);
        this.passToPresentNs = presentationDeadlineNs - DEADLINE_PADDING_NS;
        this.passOffsetNs = Math.floorMod(periodNs - passToPresentNs, periodNs);
        this.multipleFramesPerPass = streamFps > Math.round(displayRefreshRate) + REFRESH_RATE_TOLERANCE;
    }

    synchronized void onVsync(long newVsyncNs) {
        if (vsyncNs == 0) {
            vsyncNs = newVsyncNs;
            return;
        }

        // V-sync callback times are noisy, so follow them gradually
        long elapsedVsyncs = Math.round((double)(newVsyncNs - vsyncNs) / periodNs);
        long errorNs = newVsyncNs - (vsyncNs + elapsedVsyncs * periodNs);
        vsyncNs += elapsedVsyncs * periodNs + errorNs / VSYNC_SMOOTHING;
        vsyncIndex += elapsedVsyncs;
    }

    /**
     * @return the timestamp for releaseOutputBuffer()
     */
    synchronized long schedule(long arrivalNs) {
        if (vsyncNs == 0) {
            return arrivalNs;
        }

        long pass;
        if (!scheduledAnyFrame) {
            pass = firstPassAfter(arrivalNs + INITIAL_MARGIN_NS);
            usualMarginNs = passTimeNs(pass) - arrivalNs;
            scheduledAnyFrame = true;
        }
        else if (multipleFramesPerPass) {
            pass = Math.max(lastPass, firstPassAfter(arrivalNs + MIN_MARGIN_NS));
        }
        else {
            pass = nextPass(arrivalNs);
        }

        lastPass = pass;

        // Aim halfway between the previous pass's present time and this one's, so that the
        // compositor holds the frame during the previous pass and takes it in this one
        return passTimeNs(pass) + passToPresentNs - (periodNs >> 1);
    }

    private long nextPass(long arrivalNs) {
        long pass = lastPass + 1;
        long marginNs = passTimeNs(pass) - arrivalNs;

        if (marginNs < MIN_MARGIN_NS) {
            return passForLateFrame(arrivalNs, marginNs);
        }
        if (marginNs > usualMarginNs + (periodNs >> 1)) {
            // The previous frame was late and took this frame's pass. Replace it rather than
            // keeping an extra frame of latency.
            return lastPass;
        }

        usualMarginNs += (marginNs - usualMarginNs) / MARGIN_SMOOTHING;
        margins[marginCount++] = marginNs;
        if (canGiveBackPass()) {
            usualMarginNs -= periodNs;
            return lastPass;
        }
        return pass;
    }

    private long passForLateFrame(long arrivalNs, long marginNs) {
        long firstSafePass = firstPassAfter(arrivalNs + MIN_MARGIN_NS);
        if (usualMarginNs >= TIGHT_MARGIN_NS) {
            return Math.max(firstSafePass, firstPassAfter(arrivalNs + usualMarginNs - (periodNs >> 1)));
        }

        moved("later", marginNs);
        usualMarginNs = passTimeNs(firstSafePass) - arrivalNs;
        return firstSafePass;
    }

    private boolean canGiveBackPass() {
        if (marginCount < MARGIN_WINDOW_FRAMES) {
            return false;
        }

        Arrays.sort(margins);
        marginCount = 0;

        long typicalWorstMarginNs = margins[MARGIN_OUTLIERS];
        if (typicalWorstMarginNs <= periodNs + SPARE_MARGIN_NS) {
            return false;
        }

        moved("earlier", typicalWorstMarginNs);
        return true;
    }

    private void moved(String direction, long marginNs) {
        marginCount = 0;
        LimeLog.info("Moved frame schedule " + direction + " (margin: " + marginNs / NS_PER_US + " us)");
    }

    private long passTimeNs(long pass) {
        return vsyncNs + (pass - vsyncIndex) * periodNs + passOffsetNs;
    }

    private long firstPassAfter(long timeNs) {
        return vsyncIndex - Math.floorDiv(vsyncNs + passOffsetNs - timeNs, periodNs);
    }
}
