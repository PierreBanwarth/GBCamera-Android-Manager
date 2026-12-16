package com.mraulio.gbcameramanager.telemetry;

import android.app.AlertDialog;
import android.content.Context;

import com.mraulio.gbcameramanager.R;

/**
 * One-time opt-in dialog shown on first launch (before any event is
 * recorded). Opting out is final for this dialog: the user can still change
 * their mind later in Settings.
 */
final class TelemetryConsent {

    interface Listener {
        void onConsentAnswered(boolean accepted);
    }

    static void show(Context context, Listener listener) {
        new AlertDialog.Builder(context)
                .setTitle(R.string.telemetry_consent_title)
                .setMessage(R.string.telemetry_consent_message)
                .setPositiveButton(R.string.telemetry_consent_accept, (dialog, which) ->
                        listener.onConsentAnswered(true))
                .setNegativeButton(R.string.telemetry_consent_decline, (dialog, which) ->
                        listener.onConsentAnswered(false))
                .setCancelable(false)
                .show();
    }

    private TelemetryConsent() {
    }
}
