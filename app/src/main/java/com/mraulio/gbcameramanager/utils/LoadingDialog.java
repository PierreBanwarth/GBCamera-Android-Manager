package com.mraulio.gbcameramanager.utils;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import com.mraulio.gbcameramanager.R;

public class LoadingDialog {
    private TextView textView;
    private AlertDialog dialog;
    private Context context;
    private String text;
    private Handler mHandler = new Handler(Looper.getMainLooper());
    public LoadingDialog(Context context, String text) {
        this.context = context;
        this.text = text;
    }

    public void createDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(context);

        View layout = LayoutInflater.from(context).inflate(R.layout.loading_dialog, null);
        textView = layout.findViewById(R.id.loadingText);
        if (text != null) {
            textView.setText(text);
        }
        builder.setView(layout);
        builder.setCancelable(false);

        dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
    }

    public void showDialog() {
        try {
            if (dialog == null) {
                createDialog();
            }
            if (dialog != null && !dialog.isShowing()) {
                dialog.show();
            }
        } catch (RuntimeException e) {
            // WindowManager.BadTokenException / IllegalArgumentException when the activity is gone
            android.util.Log.w("LoadingDialog", "Could not show loading dialog", e);
        }
    }


    public void dismissDialog() {
        try {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (RuntimeException e) {
            android.util.Log.w("LoadingDialog", "Could not dismiss loading dialog", e);
        }
    }

    public void setLoadingDialogText(final String newText) {
        mHandler.post(() -> {
            if (textView != null) {
                textView.setText(newText);
            }
        });
    }


    public boolean isShowing() {
        if (dialog != null && dialog.isShowing()) {
            return true;
        } else return false;
    }
}


