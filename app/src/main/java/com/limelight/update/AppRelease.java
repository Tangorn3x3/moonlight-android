package com.limelight.update;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A release of this fork on GitHub that has an APK.
 */
class AppRelease {
    private static final Pattern BUILD_NUMBER = Pattern.compile("-scheduled\\.(\\d{1,9})$");
    private static final String DIGEST_PREFIX = "sha256:";

    private final String version;
    private final String notes;
    private final String apkUrl;
    private final String apkChecksum;
    private final long apkSize;

    private AppRelease(JSONObject release, JSONObject apk) throws JSONException {
        version = release.getString("tag_name");
        notes = toPlainText(release.optString("body"));
        apkUrl = apk.getString("browser_download_url");
        apkChecksum = apk.getString("digest").substring(DIGEST_PREFIX.length());
        apkSize = apk.getLong("size");
    }

    /**
     * Returns the newest release that's newer than the given version, or null if there is none.
     */
    static AppRelease findNewer(JSONArray releases, String currentVersion) throws JSONException {
        int newestBuild = getBuildNumber(currentVersion);

        // Versions without a build number come from other builds that we know nothing about
        if (newestBuild < 0) {
            return null;
        }

        AppRelease newest = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            JSONObject apk = findApk(release.getJSONArray("assets"));
            int build = getBuildNumber(release.getString("tag_name"));
            if (apk != null && build > newestBuild) {
                newest = new AppRelease(release, apk);
                newestBuild = build;
            }
        }
        return newest;
    }

    String getVersion() {
        return version;
    }

    String getNotes() {
        return notes;
    }

    String getApkUrl() {
        return apkUrl;
    }

    String getApkChecksum() {
        return apkChecksum;
    }

    long getApkSize() {
        return apkSize;
    }

    private static int getBuildNumber(String version) {
        Matcher buildNumber = BUILD_NUMBER.matcher(version);
        return buildNumber.find() ? Integer.parseInt(buildNumber.group(1)) : -1;
    }

    private static JSONObject findApk(JSONArray assets) throws JSONException {
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (asset.getString("name").endsWith(".apk") && asset.optString("digest").startsWith(DIGEST_PREFIX)) {
                return asset;
            }
        }
        return null;
    }

    private static String toPlainText(String markdown) {
        return markdown
                .replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1")
                .replaceAll("(?m)^#+\\s*", "")
                .replaceAll("[*`]{1,3}(\\S[^*`\\n]*)[*`]{1,3}", "$1")
                .trim();
    }
}
