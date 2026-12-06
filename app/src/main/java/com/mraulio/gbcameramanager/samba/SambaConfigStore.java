package com.mraulio.gbcameramanager.samba;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class SambaConfigStore {
    private static final String PREFERENCES = "samba_sync";
    private static final String KEY_ALIAS = "gbcamera_samba_password_v1";

    public static void setSyncResult(Context context, String status, int uploaded, int skipped, String error) {
        preferences(context).edit().putString("last_sync_status", status)
                .putInt("last_sync_uploaded", uploaded).putInt("last_sync_skipped", skipped)
                .putString("last_sync_error", error == null ? "" : error).apply();
    }

    public static String syncStatus(Context context) {
        SharedPreferences preferences = preferences(context);
        String status = preferences.getString("last_sync_status", "");
        if (status.isEmpty()) return context.getString(com.mraulio.gbcameramanager.R.string.samba_sync_never);
        String error = preferences.getString("last_sync_error", "");
        if (!error.isEmpty()) return context.getString(com.mraulio.gbcameramanager.R.string.samba_sync_failed, error);
        return context.getString(com.mraulio.gbcameramanager.R.string.samba_sync_last_result, status,
                preferences.getInt("last_sync_uploaded", 0), preferences.getInt("last_sync_skipped", 0));
    }

    public static final class Config {
        public final String server;
        public final String share;
        public final String remoteDirectory;
        public final String domain;
        public final String username;
        public final String password;
        public final boolean enabled;

        Config(String server, String share, String remoteDirectory, String domain,
               String username, String password, boolean enabled) {
            this.server = server;
            this.share = share;
            this.remoteDirectory = remoteDirectory;
            this.domain = domain;
            this.username = username;
            this.password = password;
            this.enabled = enabled;
        }

        public String rootUrl() {
            StringBuilder url = new StringBuilder("smb://").append(server).append('/')
                    .append(encodePathSegment(share)).append('/');
            String normalizedDirectory = remoteDirectory.replace('\\', '/');
            for (String segment : normalizedDirectory.split("/")) {
                String clean = segment.trim();
                if (!clean.isEmpty() && !".".equals(clean) && !"..".equals(clean)) {
                    url.append(encodePathSegment(clean)).append('/');
                }
            }
            return url.toString();
        }
    }

    public static void save(Context context, String server, String share, String remoteDirectory,
                            String domain, String username, String password, boolean enabled)
            throws Exception {
        String normalizedServer = normalizeServer(server);
        String normalizedShare = share == null ? "" : share.trim();
        if (enabled && (normalizedServer.isEmpty() || normalizedShare.isEmpty())) {
            throw new IllegalArgumentException("Server and share are required");
        }
        String encryptedPassword = encrypt(password == null ? "" : password);
        preferences(context).edit()
                .putString("server", normalizedServer)
                .putString("share", normalizedShare)
                .putString("remote_directory", remoteDirectory == null ? "" : remoteDirectory.trim())
                .putString("domain", domain == null ? "" : domain.trim())
                .putString("username", username == null ? "" : username.trim())
                .putString("password_encrypted", encryptedPassword)
                .putBoolean("enabled", enabled)
                .apply();
    }

    public static Config load(Context context) {
        SharedPreferences preferences = preferences(context);
        String encryptedPassword = preferences.getString("password_encrypted", "");
        String password;
        try {
            password = decrypt(encryptedPassword);
        } catch (Exception e) {
            password = "";
        }
        return new Config(preferences.getString("server", ""), preferences.getString("share", ""),
                preferences.getString("remote_directory", ""), preferences.getString("domain", ""),
                preferences.getString("username", ""), password, preferences.getBoolean("enabled", false));
    }

    static String normalizeServer(String server) {
        if (server == null) return "";
        String normalized = server.trim();
        if (normalized.regionMatches(true, 0, "smb://", 0, 6)) normalized = normalized.substring(6);
        while (normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
        if (normalized.contains("/") || normalized.contains("\\") || normalized.contains("@")) {
            throw new IllegalArgumentException("Enter a server name or IP address, not a URL");
        }
        return normalized;
    }

    private static String encrypt(String value) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secretKey());
        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        ByteBuffer payload = ByteBuffer.allocate(4 + iv.length + encrypted.length);
        payload.putInt(iv.length).put(iv).put(encrypted);
        return Base64.encodeToString(payload.array(), Base64.NO_WRAP);
    }

    private static String decrypt(String value) throws Exception {
        if (value == null || value.isEmpty()) return "";
        byte[] payload = Base64.decode(value, Base64.NO_WRAP);
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        int ivLength = buffer.getInt();
        if (ivLength <= 0 || ivLength > 32 || payload.length <= 4 + ivLength) {
            throw new IllegalArgumentException("Invalid encrypted Samba password");
        }
        byte[] iv = new byte[ivLength];
        buffer.get(iv);
        byte[] ciphertext = new byte[buffer.remaining()];
        buffer.get(ciphertext);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
    }

    private static SecretKey secretKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(KEY_ALIAS)) {
            return ((SecretKey) keyStore.getKey(KEY_ALIAS, null));
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }

    private static String encodePathSegment(String value) {
        try {
            return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20");
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid SMB path segment", e);
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private SambaConfigStore() {
    }
}