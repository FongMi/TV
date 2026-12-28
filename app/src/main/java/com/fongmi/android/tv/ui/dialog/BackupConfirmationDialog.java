package com.fongmi.android.tv.ui.dialog;

import android.content.Context;
import android.view.View;

import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.OneShotPreDrawListener;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.db.DeviceBackupSelection.Mode;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class BackupConfirmationDialog {

    private BackupConfirmationDialog() {
    }

    public static AlertDialog create(Context context, @StringRes int title, String message, @StringRes int positive, Runnable onAccept) {
        boolean destructive = positive == R.string.setting_restore || positive == R.string.device_backup_overwrite;
        return create(context, title, message, positive, destructive, onAccept);
    }

    public static AlertDialog request(Context context, Mode mode, String sender, Runnable onAccept) {
        int message = switch (mode) {
            case UPLOAD -> R.string.device_backup_receive_request;
            case MERGE_UPLOAD -> R.string.device_backup_receive_merge;
            case BOTH -> R.string.device_backup_receive_both;
            default -> R.string.device_backup_send_request;
        };
        return create(context, R.string.device_backup_title, context.getString(message, sender), R.string.device_backup_allow, mode == Mode.UPLOAD, onAccept);
    }

    private static AlertDialog create(Context context, @StringRes int title, String message, @StringRes int positive, boolean destructive, Runnable onAccept) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context);
        AlertDialog dialog = ServiceDialogActions.attachConfirmation(builder.setTitle(title).setMessage(message), positive).create();
        dialog.setOnShowListener(ignored -> bind(dialog, destructive, onAccept));
        return dialog;
    }

    private static void bind(AlertDialog dialog, boolean destructive, Runnable onAccept) {
        DialogButtonFocus.bind(dialog);
        if (destructive && Util.isLeanback()) DialogActions.markDestructive((MaterialButton) ServiceDialogActions.find(dialog, android.R.id.button1));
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
