package com.limelight.update;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import com.limelight.LimeLog;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.function.IntConsumer;

import okhttp3.Call;
import okhttp3.Response;

/**
 * Downloads an APK into a system installation session and asks the system to install it.
 */
class UpdateInstaller {
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final int FULL_PERCENTAGE = 100;
    private static final String APK_NAME = "moonlight.apk";

    private final Context context;

    UpdateInstaller(Context context) {
        this.context = context;
    }

    /**
     * Blocks until the download is done. The result of the installation goes to {@link InstallResultReceiver}.
     *
     * @param onProgress receives the downloaded percentage
     * @param onDownloaded called before the system asks the user to confirm the installation
     */
    void install(AppRelease release, Call downloadCall, IntConsumer onProgress, Runnable onDownloaded) throws IOException {
        PackageInstaller systemInstaller = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());

        int sessionId = systemInstaller.createSession(params);
        boolean committed = false;
        try (PackageInstaller.Session openedSession = systemInstaller.openSession(sessionId)) {
            download(release, downloadCall, openedSession, onProgress);
            onDownloaded.run();
            openedSession.commit(createResultIntent(sessionId).getIntentSender());
            committed = true;
        } finally {
            if (!committed) {
                abandonSession(systemInstaller, sessionId);
            }
        }
    }

    private static void download(AppRelease release, Call downloadCall, PackageInstaller.Session openedSession,
                                 IntConsumer onProgress) throws IOException {
        MessageDigest checksum = createDigest();
        try (Response apkResponse = downloadCall.execute()) {
            if (!apkResponse.isSuccessful()) {
                LimeLog.warning("GitHub returned HTTP " + apkResponse.code());
                throw new IOException("Unexpected response from GitHub");
            }

            try (InputStream input = apkResponse.body().byteStream();
                 OutputStream output = openedSession.openWrite(APK_NAME, 0, release.getApkSize())) {
                byte[] buffer = new byte[BUFFER_SIZE];
                long downloaded = 0;
                int length = input.read(buffer);
                while (length != -1) {
                    output.write(buffer, 0, length);
                    checksum.update(buffer, 0, length);
                    downloaded += length;
                    onProgress.accept((int) (downloaded * FULL_PERCENTAGE / release.getApkSize()));
                    length = input.read(buffer);
                }
                openedSession.fsync(output);
            }
        }

        if (!toHex(checksum.digest()).equals(release.getApkChecksum())) {
            throw new IOException("Wrong checksum");
        }
    }

    private PendingIntent createResultIntent(int sessionId) {
        // The system adds the installation state to this intent, so it must be mutable
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            flags |= PendingIntent.FLAG_MUTABLE;
        }
        return PendingIntent.getBroadcast(context, sessionId, new Intent(context, InstallResultReceiver.class), flags);
    }

    private static void abandonSession(PackageInstaller systemInstaller, int sessionId) {
        try {
            systemInstaller.abandonSession(sessionId);
        } catch (SecurityException exception) {
            LimeLog.info("The installation session is already closed: " + exception);
        }
    }

    private static MessageDigest createDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 isn't available", exception);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder hex = new StringBuilder();
        for (byte value : bytes) {
            hex.append(String.format(Locale.ROOT, "%02x", value));
        }
        return hex.toString();
    }
}
