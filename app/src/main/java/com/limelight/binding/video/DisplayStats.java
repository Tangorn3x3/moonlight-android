package com.limelight.binding.video;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Counts frames that really reached the display and measures how long they waited for it.
 * Frames that were replaced by a newer one before the display refreshed aren't counted.
 */
class DisplayStats {
    private static final int MAX_PENDING_FRAMES = 64;
    private static final double NS_PER_SECOND = 1_000_000_000;
    private static final double NS_PER_MS = 1_000_000;

    // Frames that are closer than this are shown in the same refresh
    private static final double MIN_REFRESH_PART = 0.5;

    static class Summary {
        private final double shownFps;
        private final double averageWaitMs;
        private final double maxWaitMs;

        Summary(double shownFps, double averageWaitMs, double maxWaitMs) {
            this.shownFps = shownFps;
            this.averageWaitMs = averageWaitMs;
            this.maxWaitMs = maxWaitMs;
        }

        double getShownFps() {
            return shownFps;
        }

        double getAverageWaitMs() {
            return averageWaitMs;
        }

        double getMaxWaitMs() {
            return maxWaitMs;
        }
    }

    private final Map<Long, Long> decodeTimes = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Long> eldest) {
            return size() > MAX_PENDING_FRAMES;
        }
    };
    private final long minFrameIntervalNs;

    private long windowStartNs;
    private long lastShownNs;
    private int shownFrames;
    private long totalWaitNs;
    private long maxWaitNs;

    DisplayStats(float displayRefreshRate) {
        this.minFrameIntervalNs = (long) (NS_PER_SECOND / displayRefreshRate * MIN_REFRESH_PART);
    }

    synchronized void onFrameDecoded(long presentationTimeUs) {
        decodeTimes.put(presentationTimeUs, System.nanoTime());
    }

    synchronized void onFrameShown(long presentationTimeUs, long shownNs) {
        Long decodedNs = decodeTimes.remove(presentationTimeUs);
        if (decodedNs == null || shownNs - lastShownNs < minFrameIntervalNs) {
            return;
        }

        lastShownNs = shownNs;
        if (windowStartNs == 0) {
            windowStartNs = shownNs;
            return;
        }

        long waitNs = Math.max(0, shownNs - decodedNs);
        shownFrames++;
        totalWaitNs += waitNs;
        maxWaitNs = Math.max(maxWaitNs, waitNs);
    }

    /**
     * Returns the numbers since the previous call, or null if no frames were shown.
     */
    synchronized Summary takeSummary() {
        if (shownFrames == 0) {
            return null;
        }

        Summary windowSummary = new Summary(
                shownFrames * NS_PER_SECOND / (lastShownNs - windowStartNs),
                totalWaitNs / NS_PER_MS / shownFrames,
                maxWaitNs / NS_PER_MS);
        windowStartNs = lastShownNs;
        shownFrames = 0;
        totalWaitNs = 0;
        maxWaitNs = 0;
        return windowSummary;
    }
}
