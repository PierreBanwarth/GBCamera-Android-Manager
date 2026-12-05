package com.mraulio.gbcameramanager.diagnostics;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

import androidx.core.content.FileProvider;

import com.mraulio.gbcameramanager.R;

import java.io.File;

public final class DiagnosticReportEmailShare {
    public static final String DEFAULT_RECIPIENT = "pi.banwarth@gmail.com";
    public static final String SUBJECT = "[GBCamera] Diagnostic report";

    public static void share(Context context, File reportFile, String recipient)
            throws NoEmailApplicationException, ActivityNotFoundException {
        Intent emailProbe = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"));
        if (context.getPackageManager().queryIntentActivities(emailProbe,
                PackageManager.MATCH_DEFAULT_ONLY).isEmpty()) {
            throw new NoEmailApplicationException();
        }

        Uri reportUri = FileProvider.getUriForFile(context,
                context.getPackageName() + ".fileprovider", reportFile);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("application/json");
        String normalizedRecipient = recipient == null ? "" : recipient.trim();
        if (!normalizedRecipient.isEmpty()) {
            send.putExtra(Intent.EXTRA_EMAIL, new String[]{normalizedRecipient});
        }
        send.putExtra(Intent.EXTRA_SUBJECT, SUBJECT);
        send.putExtra(Intent.EXTRA_TEXT, context.getString(R.string.diagnostic_email_body));
        send.putExtra(Intent.EXTRA_STREAM, reportUri);
        send.setClipData(ClipData.newUri(context.getContentResolver(), reportFile.getName(), reportUri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        context.startActivity(Intent.createChooser(send, context.getString(R.string.diagnostic_email_chooser)));
    }

    public static final class NoEmailApplicationException extends Exception {
        NoEmailApplicationException() {
            super("No email application is available");
        }
    }

    private DiagnosticReportEmailShare() {
    }
}