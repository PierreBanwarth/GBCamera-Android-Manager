package com.mraulio.gbcameramanager.telemetry;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.UUID;

/**
 * Telemetry consent state and the anonymous install identifier.
 * All state lives in a private SharedPreferences file.
 */
final class TelemetryPrefs {

    private static final String PREFERENCES = "telemetry";
    private static final String KEY_CONSENT_SHOWN = "consent_shown";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_INSTALL_ID = "install_id";

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    static boolean consentShown(Context context) {
        return preferences(context).getBoolean(KEY_CONSENT_SHOWN, false);
    }

    static void setConsentShown(Context context) {
        preferences(context).edit().putBoolean(KEY_CONSENT_SHOWN, true).apply();
    }

    static boolean isEnabled(Context context) {
        return preferences(context).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** The anonymous install ID (random UUID, generated on first use). */
    static String installId(Context context) {
        SharedPreferences preferences = preferences(context);
        String installId = preferences.getString(KEY_INSTALL_ID, null);
        if (installId == null || installId.isEmpty()) {
            installId = UUID.randomUUID().toString();
            preferences.edit().putString(KEY_INSTALL_ID, installId).apply();
        }
        return installId;
    }

    /** Generates a fresh install ID ("reset my identifier" in Settings). */
    static String resetInstallId(Context context) {
        String installId = UUID.randomUUID().toString();
        preferences(context).edit().putString(KEY_INSTALL_ID, installId).apply();
        return installId;
    }

    private TelemetryPrefs() {
    }
}
