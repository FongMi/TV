package com.fongmi.android.tv.ui.dialog;

import android.content.Context;
import android.view.View;

import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.OneShotPreDrawListener;

import com.fongmi.android.tv.utils.Util;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class BackupConfirmationDialog {

    private BackupConfirmationDialog() {
    }

    public static AlertDialog create(Context context, @StringRes int title, String message, @StringRes int positive, Runnable onAccept) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context).setTitle(title).setMessage(message);
        AlertDialog dialog = ServiceDialogActions.attachConfirmation(builder, positive).create();
        dialog.setOnShowListener(ignored -> bind(dialog, onAccept));
        return dialog;
    }

    private static void bind(AlertDialog dialog, Runnable onAccept) {
        ServiceDialogActions.bind(dialog, view -> {
            onAccept.run();
            dialog.dismiss();
        });
        if (Util.isLeanback()) {
            View cancel = ServiceDialogActions.find(dialog, android.R.id.button2);
            OneShotPreDrawListener.add(cancel, cancel::requestFocusFromTouch);
        }
    }
}
