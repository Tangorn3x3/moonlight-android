package com.limelight.update;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.Formatter;
import android.widget.ProgressBar;
import android.widget.Toast;

import com.limelight.BuildConfig;
import com.limelight.LimeLog;
import com.limelight.R;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Offers to install new releases of this fork. It never runs during a stream, because only
 * the PC list, the app list and the settings report their state here.
 *
 * All public methods must be called on the main thread.
 */
public final class AppUpdater {
    private static final String RELEASES_URL = "https://api.github.com/repos/Tangorn3x3/moonlight-android/releases";
    private static final long CHECK_INTERVAL_MS = TimeUnit.HOURS.toMillis(6);
    private static final int TIMEOUT_SECONDS = 15;
    private static final int FULL_PERCENTAGE = 100;

    private static AppUpdater instance;

    private final Context context;
    private final UpdateInstaller installer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final OkHttpClient httpClient = new OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build();

    private Activity activity;
    private AlertDialog dialog;
    private AppRelease availableRelease;
    private Call downloadCall;
    private boolean checked;
    private long lastCheckTime;

    private AppUpdater(Context context) {
        this.context = context;
        this.installer = new UpdateInstaller(context);
    }

    public static AppUpdater getInstance(Context context) {
        if (instance == null) {
            instance = new AppUpdater(context.getApplicationContext());
        }
        return instance;
    }

    /**
     * Other builds have another signature, so our releases can't replace them.
     */
    public static boolean isSupported() {
        return BuildConfig.DEBUG && !BuildConfig.ROOT_BUILD;
    }

    public void onActivityResumed(Activity resumedActivity) {
        if (!isSupported()) {
            return;
        }

        activity = resumedActivity;
        if (availableRelease != null) {
            showOffer();
        }
        else if (!checked || SystemClock.elapsedRealtime() - lastCheckTime > CHECK_INTERVAL_MS) {
            startCheck(false);
        }
    }

    /**
     * Checks for an update right now and tells the user the result, even if there's nothing new.
     */
    public void checkNow() {
        showMessage(R.string.update_checking);
        startCheck(true);
    }

    private void startCheck(boolean requestedByUser) {
        checked = true;
        lastCheckTime = SystemClock.elapsedRealtime();
        new Thread(() -> checkForUpdate(requestedByUser), "UpdateCheck").start();
    }

    public void onActivityPaused() {
        activity = null;
        if (downloadCall != null) {
            downloadCall.cancel();
        }

        // If the user hasn't answered yet, the next activity shows the offer again
        dismissDialog();
    }

    private void checkForUpdate(boolean requestedByUser) {
        Request releasesRequest = new Request.Builder().url(RELEASES_URL).build();
        try (Response releasesResponse = httpClient.newCall(releasesRequest).execute()) {
            if (!releasesResponse.isSuccessful()) {
                LimeLog.warning("GitHub returned HTTP " + releasesResponse.code());
                throw new IOException("Unexpected response from GitHub");
            }

            AppRelease release = AppRelease.findNewer(new JSONArray(releasesResponse.body().string()), BuildConfig.VERSION_NAME);
            LimeLog.info("Update check: " + (release != null ? release.getVersion() : "no new releases"));
            handler.post(() -> onCheckFinished(release, requestedByUser));
        } catch (IOException | JSONException exception) {
            LimeLog.warning("Update check failed: " + exception);

            // Streaming works without the Internet, so don't bother the user with automatic checks
            if (requestedByUser) {
                handler.post(() -> showMessage(R.string.update_check_failed));
            }
        }
    }

    private void onCheckFinished(AppRelease release, boolean requestedByUser) {
        availableRelease = release;
        if (release != null && activity != null) {
            showOffer();
        }
        else if (release == null && requestedByUser) {
            showMessage(R.string.update_not_found);
        }
    }

    private void showMessage(int messageId) {
        Toast.makeText(context, messageId, Toast.LENGTH_SHORT).show();
    }

    private void showOffer() {
        AppRelease offeredRelease = availableRelease;
        String size = Formatter.formatShortFileSize(activity, offeredRelease.getApkSize());
        dismissDialog();
        dialog = new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.title_update, offeredRelease.getVersion()))
                .setMessage(offeredRelease.getNotes())
                .setPositiveButton(activity.getString(R.string.update_install, size), (view, which) -> startDownload(offeredRelease))
                .setNegativeButton(R.string.update_later, (view, which) -> availableRelease = null)
                .setOnCancelListener(view -> availableRelease = null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus();
    }

    private void startDownload(AppRelease release) {
        if (activity == null) {
            return;
        }

        ProgressBar downloadProgress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        downloadProgress.setMax(FULL_PERCENTAGE);
        int padding = activity.getResources().getDimensionPixelSize(R.dimen.quick_menu_margin);
        downloadProgress.setPadding(padding, padding, padding, padding);

        Call newDownload = httpClient.newCall(new Request.Builder().url(release.getApkUrl()).build());
        downloadCall = newDownload;
        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.update_downloading)
                .setView(downloadProgress)
                .setNegativeButton(android.R.string.cancel, (view, which) -> cancelDownload())
                .setOnCancelListener(view -> cancelDownload())
                .show();

        new Thread(() -> downloadAndInstall(release, newDownload, downloadProgress), "UpdateDownload").start();
    }

    private void cancelDownload() {
        availableRelease = null;
        if (downloadCall != null) {
            downloadCall.cancel();
        }
    }

    private void downloadAndInstall(AppRelease release, Call newDownload, ProgressBar downloadProgress) {
        try {
            installer.install(release, newDownload,
                    progress -> downloadProgress.post(() -> downloadProgress.setProgress(progress)),
                    () -> handler.post(this::onDownloadFinished));
        } catch (IOException | RuntimeException exception) {
            LimeLog.warning("Update failed: " + exception);
            handler.post(() -> onDownloadFailed(newDownload, exception.getMessage()));
        }
    }

    private void onDownloadFinished() {
        // The system asks the user from here. Don't offer the same release when it's done.
        availableRelease = null;
        downloadCall = null;
        dismissDialog();
    }

    private void onDownloadFailed(Call failedDownload, String reason) {
        downloadCall = null;
        dismissDialog();
        if (!failedDownload.isCanceled()) {
            availableRelease = null;
            Toast.makeText(context, context.getString(R.string.update_failed, reason), Toast.LENGTH_LONG).show();
        }
    }

    private void dismissDialog() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }
}
