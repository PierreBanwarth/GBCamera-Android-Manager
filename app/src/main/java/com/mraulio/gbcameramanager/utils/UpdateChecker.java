package com.mraulio.gbcameramanager.utils;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import com.mraulio.gbcameramanager.BuildConfig;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.telemetry.Telemetry;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * In-app release detection for the sideloaded distribution channels
 * (GitHub Releases / Discord). Checks the public GitHub "latest release"
 * API at every launch (at most once an hour) and offers the new APK in a
 * dialog whose download button simply opens the release asset in the
 * browser — no silent download, the user stays in control of what gets
 * installed.
 *
 * <p>Store-installed copies skip the check entirely: Google Play forbids
 * apps from steering users to non-Play updates, and F-Droid clients
 * already manage updates, so an installer from either store disables the
 * mechanism. The check is a plain unauthenticated GET that sends no
 * user data.</p>
 */
public final class UpdateChecker {

    private static final String LATEST_RELEASE_API =
            "https://api.github.com/repos/PierreBanwarth/GBCamera-Android-Manager/releases/latest";
    /** Throttle between checks: every app launch checks, but reopenings
     * within the hour skip the API call. */
    private static final long CHECK_INTERVAL_MS = 60L * 60 * 1000;
    private static final String PREFS = "UpdateChecker";
    private static final String PREF_LAST_CHECK = "last_check_ms";
    /** One dialog per process: orientation changes must not re-offer. */
    private static volatile boolean offeredThisProcess;

    private static final ExecutorService NETWORK = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "update-check");
        thread.setDaemon(true);
        return thread;
    });

    private UpdateChecker() {
    }

    /** Entry point: cheap, throttled, and safe to call from onCreate. */
    public static void maybeCheckForUpdate(Activity activity) {
        if (activity == null || activity.isFinishing() || offeredThisProcess) return;
        Context context = activity.getApplicationContext();
        if (installedFromStore(context)) return;
        long now = System.currentTimeMillis();
        long last = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(PREF_LAST_CHECK, 0L);
        if (now - last < CHECK_INTERVAL_MS) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong(PREF_LAST_CHECK, now).apply();
        NETWORK.execute(() -> fetchLatest(activity, now));
    }

    /** True when the app was installed by a store that manages updates. */
    static boolean installedFromStore(Context context) {
        String installer = null;
        try {
            PackageManager pm = context.getPackageManager();
            String pkg = context.getPackageName();
            if (Build.VERSION.SDK_INT >= 30) {
                installer = pm.getInstallSourceInfo(pkg).getInstallingPackageName();
            } else {
                installer = pm.getInstallerPackageName(pkg);
            }
        } catch (Exception ignored) {
            // Unknown installer = sideloaded: check for updates.
        }
        return "com.android.vending".equals(installer) // Google Play
                || "org.fdroid.fdroid".equals(installer);
    }

    private static void fetchLatest(Activity activity, long checkStartedAt) {
        try {
            HttpURLConnection connection = (HttpURLConnection) new URL(LATEST_RELEASE_API).openConnection();
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(10_000);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            try {
                if (connection.getResponseCode() != 200) return;
                String body = readAll(connection.getInputStream());
                JSONObject release = new JSONObject(body);
                String tag = release.optString("tag_name", "");
                String latest = tag.startsWith("v") ? tag.substring(1) : tag;
                String apkUrl = findApkUrl(release.optJSONArray("assets"));
                if (apkUrl == null || !isNewer(BuildConfig.VERSION_NAME, latest)) return;
                activity.runOnUiThread(() -> offerUpdate(activity, latest, apkUrl, checkStartedAt));
            } finally {
                connection.disconnect();
            }
        } catch (Exception ignored) {
            // Offline or API hiccup: the throttle means the next attempt is
            // tomorrow; failing silently is the correct behavior.
        }
    }

    private static String findApkUrl(JSONArray assets) {
        if (assets == null) return null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) continue;
            String name = asset.optString("name", "");
            if (name.endsWith(".apk")) return asset.optString("browser_download_url", null);
        }
        return null;
    }

    private static void offerUpdate(Activity activity, String latest, String apkUrl, long checkStartedAt) {
        if (activity.isFinishing() || activity.isDestroyed() || offeredThisProcess) return;
        offeredThisProcess = true;
        recordUpdateEvent("update_offered", latest);
        new android.app.AlertDialog.Builder(activity)
                .setTitle(R.string.update_available_title)
                .setMessage(activity.getString(R.string.update_available_message, latest,
                        BuildConfig.VERSION_NAME))
                .setPositiveButton(R.string.update_download, (dialog, which) -> {
                    recordUpdateEvent("update_accepted", latest);
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)));
                    } catch (Exception e) {
                        Utils.toast(activity, activity.getString(R.string.update_open_failed));
                    }
                })
                .setNegativeButton(R.string.update_later, (dialog, which) ->
                        recordUpdateEvent("update_dismissed", latest))
                .show();
    }

    private static void recordUpdateEvent(String name, String latest) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("current_version", BuildConfig.VERSION_NAME);
            payload.put("latest_version", latest);
        } catch (Exception ignored) {
        }
        Telemetry.record(name, payload);
    }

    private static String readAll(InputStream input) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int read;
        while ((read = input.read(chunk)) > 0) buffer.write(chunk, 0, read);
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Numeric comparison of dotted versions ("1.10.0" is newer than
     * "1.9.9", unlike a lexicographic compare). Malformed or missing
     * parts are treated as 0; a blank candidate is never newer.
     */
    static boolean isNewer(String current, String latest) {
        int[] a = versionParts(current);
        int[] b = versionParts(latest);
        for (int i = 0; i < 4; i++) {
            if (b[i] != a[i]) return b[i] > a[i];
        }
        return false;
    }

    private static int[] versionParts(String version) {
        int[] parts = {0, 0, 0, 0};
        if (version == null) return parts;
        String[] split = version.split("[.-]");
        for (int i = 0; i < 4 && i < split.length; i++) {
            try {
                parts[i] = Integer.parseInt(split[i]);
            } catch (NumberFormatException ignored) {
                break;
            }
        }
        return parts;
    }
}
