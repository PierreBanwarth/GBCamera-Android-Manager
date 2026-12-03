package com.mraulio.gbcameramanager.ui.gbstorage;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.util.Log;

import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.utils.Utils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class GoogleDriveSyncManager {
    public interface AuthorizationHost {
        void launchGoogleDriveAuthorization(PendingIntent pendingIntent);
    }

    private static final String TAG = "GoogleDriveSync";
    private static final String DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file";
    private static final String DRIVE_API = "https://www.googleapis.com/drive/v3/files";
    private static final String DRIVE_UPLOAD = "https://www.googleapis.com/upload/drive/v3/files";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final List<UploadBatch> PENDING_BATCHES = Collections.synchronizedList(new ArrayList<>());
    private static boolean authorizationInProgress;

    private GoogleDriveSyncManager() {
    }

    public static void uploadExtraction(Context context, List<File> saveFiles, List<GbcImage> images,
                                        List<Bitmap> bitmaps) {
        Activity activity = findActivity(context);
        if (activity == null) {
            Log.e(TAG, "Cannot upload extraction without an Activity context");
            return;
        }
        UploadBatch batch = new UploadBatch(saveFiles, images, bitmaps);
        if (batch.isEmpty()) {
            return;
        }
        PENDING_BATCHES.add(batch);
        if (authorizationInProgress) {
            return;
        }
        authorize(activity);
    }

    private static void authorize(Activity activity) {
        authorizationInProgress = true;
        AuthorizationRequest request = AuthorizationRequest.builder()
                .setRequestedScopes(Collections.singletonList(new Scope(DRIVE_FILE_SCOPE)))
                .build();
        Task<AuthorizationResult> task = Identity.getAuthorizationClient(activity).authorize(request);
        task.addOnSuccessListener(authorizationResult -> {
            if (authorizationResult.hasResolution()) {
                PendingIntent pendingIntent = authorizationResult.getPendingIntent();
                if (pendingIntent != null && activity instanceof AuthorizationHost) {
                    ((AuthorizationHost) activity).launchGoogleDriveAuthorization(pendingIntent);
                    return;
                }
                finishWithFailure(activity, "Google Drive authorization resolution unavailable");
                return;
            }
            uploadAuthorized(activity, authorizationResult.getAccessToken());
        }).addOnFailureListener(error -> {
            Log.e(TAG, "Google Drive authorization failed", error);
            finishWithFailure(activity, describeAuthorizationFailure(activity, error));
        });
    }

    public static void handleAuthorizationResult(Activity activity, android.content.Intent data) {
        try {
            AuthorizationResult result = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data);
            uploadAuthorized(activity, result.getAccessToken());
        } catch (Exception e) {
            Log.e(TAG, "Google Drive authorization result failed", e);
            finishWithFailure(activity, describeAuthorizationFailure(activity, e));
        }
    }

    public static void handleAuthorizationCancelled(Activity activity) {
        finishWithFailure(activity, activity.getString(R.string.google_drive_no_result, activity.getPackageName()));
    }

    private static void uploadAuthorized(Activity activity, String accessToken) {
        if (accessToken == null || accessToken.isEmpty()) {
            finishWithFailure(activity, "Google Drive did not return an access token");
            return;
        }
        authorizationInProgress = false;
        List<UploadBatch> batches;
        synchronized (PENDING_BATCHES) {
            batches = new ArrayList<>(PENDING_BATCHES);
            PENDING_BATCHES.clear();
        }
        EXECUTOR.execute(() -> {
            try {
                int uploaded = 0;
                for (UploadBatch batch : batches) {
                    uploaded += uploadBatch(activity, accessToken, batch);
                }
                int finalUploaded = uploaded;
                activity.runOnUiThread(() -> Utils.toast(activity,
                        finalUploaded == 0 ? "No new files uploaded to Google Drive"
                                : "Google Drive: " + finalUploaded + " file(s) uploaded"));
            } catch (Exception e) {
                Log.e(TAG, "Drive upload failed", e);
                activity.runOnUiThread(() -> Utils.toast(activity, "Google Drive upload failed: " + e.getMessage()));
            }
        });
    }

    private static int uploadBatch(Activity activity, String token, UploadBatch batch) throws Exception {
        String rootId = findOrCreateFolder(token, "root", "GBCamera Manager");
        String dateId = findOrCreateFolder(token, rootId,
                new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()));
        int uploaded = 0;
        for (File saveFile : batch.saveFiles) {
            if (saveFile != null && saveFile.exists()) {
                uploaded += uploadIfMissing(token, dateId, saveFile.getName(), "application/octet-stream",
                        readAll(saveFile)) ? 1 : 0;
            }
        }
        for (int index = 0; index < batch.images.size() && index < batch.bitmaps.size(); index++) {
            Bitmap bitmap = batch.bitmaps.get(index);
            if (bitmap == null) {
                continue;
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new IllegalStateException("Could not encode PNG for " + batch.images.get(index).getName());
            }
            String name = safeFileName(batch.images.get(index).getName()) + ".png";
            uploaded += uploadIfMissing(token, dateId, name, "image/png", output.toByteArray()) ? 1 : 0;
        }
        return uploaded;
    }

    private static String findOrCreateFolder(String token, String parentId, String name) throws Exception {
        String query = "name='" + escapeQuery(name) + "' and mimeType='application/vnd.google-apps.folder' "
                + "and '" + parentId + "' in parents and trashed=false";
        JSONArray files = requestJson(token, "GET",
                DRIVE_API + "?q=" + URLEncoder.encode(query, "UTF-8") + "&fields=files(id,name)&pageSize=1",
                null, null).getJSONArray("files");
        if (files.length() > 0) {
            return files.getJSONObject(0).getString("id");
        }
        JSONObject metadata = new JSONObject()
                .put("name", name)
                .put("mimeType", "application/vnd.google-apps.folder")
                .put("parents", new JSONArray().put(parentId));
        return requestJson(token, "POST", DRIVE_API, "application/json; charset=UTF-8",
                metadata.toString().getBytes(StandardCharsets.UTF_8)).getString("id");
    }

    private static boolean uploadIfMissing(String token, String parentId, String name, String mimeType,
                                           byte[] data) throws Exception {
        String query = "name='" + escapeQuery(name) + "' and '" + parentId + "' in parents and trashed=false";
        JSONArray files = requestJson(token, "GET",
                DRIVE_API + "?q=" + URLEncoder.encode(query, "UTF-8") + "&fields=files(id,name)&pageSize=1",
                null, null).getJSONArray("files");
        if (files.length() > 0) {
            Log.i(TAG, "Skipping existing Drive file: " + name);
            return false;
        }
        String boundary = "gbcamera_" + UUID.randomUUID();
        JSONObject metadata = new JSONObject().put("name", name).put("parents", new JSONArray().put(parentId));
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        appendUtf8(body, "--" + boundary + "\r\n");
        appendUtf8(body, "Content-Type: application/json; charset=UTF-8\r\n\r\n");
        appendUtf8(body, metadata.toString());
        appendUtf8(body, "\r\n--" + boundary + "\r\n");
        appendUtf8(body, "Content-Type: " + mimeType + "\r\n\r\n");
        body.write(data);
        appendUtf8(body, "\r\n--" + boundary + "--");
        requestJson(token, "POST", DRIVE_UPLOAD + "?uploadType=multipart&fields=id",
                "multipart/related; boundary=" + boundary, body.toByteArray());
        return true;
    }

    private static JSONObject requestJson(String token, String method, String url, String contentType,
                                          byte[] body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(60000);
        connection.setRequestProperty("Authorization", "Bearer " + token);
        connection.setRequestProperty("Accept", "application/json");
        if (body != null) {
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", contentType);
            connection.getOutputStream().write(body);
        }
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 300
                ? connection.getInputStream() : connection.getErrorStream();
        String response = stream == null ? "" : new String(readAll(stream), StandardCharsets.UTF_8);
        connection.disconnect();
        if (status < 200 || status >= 300) {
            throw new IllegalStateException("Drive API " + status + ": " + response);
        }
        return response.isEmpty() ? new JSONObject() : new JSONObject(response);
    }

    private static byte[] readAll(File file) throws Exception {
        try (FileInputStream input = new FileInputStream(file)) {
            return readAll(input);
        }
    }

    private static byte[] readAll(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) >= 0) {
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static void appendUtf8(ByteArrayOutputStream output, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        output.write(bytes, 0, bytes.length);
    }

    private static String safeFileName(String value) {
        String base = value == null ? "GBCamera image" : value.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return base.isEmpty() ? "GBCamera image" : base;
    }

    private static String escapeQuery(String value) {
        return value.replace("\\", "\\\\").replace("'", "\\'");
    }

    private static void finishWithFailure(Activity activity, String message) {
        authorizationInProgress = false;
        PENDING_BATCHES.clear();
        Log.e(TAG, message);
        activity.runOnUiThread(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) {
                new AlertDialog.Builder(activity)
                        .setTitle(R.string.google_drive_authorization_error)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            } else {
                Utils.toast(activity.getApplicationContext(), message);
            }
        });
    }

    private static String describeAuthorizationFailure(Activity activity, Exception error) {
        if (error instanceof ApiException) {
            int code = ((ApiException) error).getStatusCode();
            if (error.getMessage() != null && error.getMessage().contains("UNREGISTERED_ON_API_CONSOLE")) {
                return activity.getString(R.string.google_drive_unregistered, activity.getPackageName());
            }
            if (code == 10) {
                return "Google Drive OAuth error 10: check the app package and signing certificate in Google Cloud.";
            }
            return "Google Drive authorization failed (code " + code + "): " + error.getMessage();
        }
        return "Google Drive authorization failed: " + error.getMessage();
    }

    private static Activity findActivity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) {
                return (Activity) context;
            }
            context = ((ContextWrapper) context).getBaseContext();
        }
        return context instanceof Activity ? (Activity) context : null;
    }

    private static final class UploadBatch {
        private final List<File> saveFiles;
        private final List<GbcImage> images;
        private final List<Bitmap> bitmaps;

        private UploadBatch(List<File> saveFiles, List<GbcImage> images, List<Bitmap> bitmaps) {
            this.saveFiles = saveFiles == null ? new ArrayList<>() : new ArrayList<>(saveFiles);
            this.images = images == null ? new ArrayList<>() : new ArrayList<>(images);
            this.bitmaps = bitmaps == null ? new ArrayList<>() : new ArrayList<>(bitmaps);
        }

        private boolean isEmpty() {
            return saveFiles.isEmpty() && (images.isEmpty() || bitmaps.isEmpty());
        }
    }
}
