package com.mraulio.gbcameramanager.diagnostics;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.mraulio.gbcameramanager.R;

import java.io.IOException;

public final class DiagnosticReportReview {
    public static void show(Context context) {
        final DiagnosticReportGenerator.GeneratedReport generated;
        try {
            generated = new DiagnosticReportGenerator().generate(context);
        } catch (IOException e) {
            new AlertDialog.Builder(context)
                    .setTitle(R.string.diagnostic_report_title)
                    .setMessage(context.getString(R.string.diagnostic_report_error, e.getMessage()))
                    .setPositiveButton(R.string.dialog_close_button, null)
                    .show();
            return;
        }

        View review = LayoutInflater.from(context).inflate(R.layout.dialog_diagnostic_report, null, false);
        EditText recipient = review.findViewById(R.id.etDiagnosticRecipient);
        TextView preview = review.findViewById(R.id.tvDiagnosticReportPreview);
        TextView error = review.findViewById(R.id.tvDiagnosticReportError);
        recipient.setText(DiagnosticReportEmailShare.DEFAULT_RECIPIENT);
        preview.setText(generated.json);

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.diagnostic_report_title)
                .setView(review)
                .setNegativeButton(R.string.diagnostic_report_cancel, null)
                .setPositiveButton(R.string.diagnostic_report_send_action, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            try {
                DiagnosticReportEmailShare.share(context, generated.file, recipient.getText().toString());
                dialog.dismiss();
            } catch (DiagnosticReportEmailShare.NoEmailApplicationException e) {
                error.setText(R.string.diagnostic_no_email_app);
                error.setVisibility(View.VISIBLE);
            } catch (ActivityNotFoundException | IllegalArgumentException e) {
                error.setText(context.getString(R.string.diagnostic_report_error, e.getMessage()));
                error.setVisibility(View.VISIBLE);
            }
        }));
        dialog.show();
    }

    private DiagnosticReportReview() {
    }
}