package com.mraulio.gbcameramanager.backup;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;

public class TestGrantReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!"com.mraulio.gbcameramanager.backuptest.test".equals(context.getPackageName()))
            throw new SecurityException("Test provider is restricted to the isolated package");
        Uri tree = DocumentsContract.buildTreeDocumentUri(context.getPackageName() + ".backupprovider", "root");
        if ("revoke".equals(intent.getAction())) {
            context.revokeUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            context.grantUriPermission("com.mraulio.gbcameramanager.backuptest", tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        }
    }
}
