package com.fongmi.android.tv.ui.dialog;

import android.content.Context;
import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.LifecycleOwner;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.db.BackupManager;

import java.io.File;
import java.util.function.Consumer;

public final class RestoreConfirmation {

    static final String RESTORE = "restore-backup";
    private static final String CHOOSE_FILE = "choose-backup-file";
    private static final String FILE = "file";

    public static void listen(FragmentManager manager, LifecycleOwner owner, Consumer<File> listener, Runnable chooseFile) {
        manager.setFragmentResultListener(RESTORE, owner, (key, result) -> listener.accept(new File(result.getString(FILE))));
        manager.setFragmentResultListener(CHOOSE_FILE, owner, (key, result) -> chooseFile.run());
    }

    static AlertDialog confirmRestore(DialogFragment list, File file) {
        Context context = list.requireContext();
        String name = BackupManager.isManual(file) ? context.getString(R.string.backup_manual) : file.getName();
        return showConfirmation(context, name, () -> selectRestore(list, file));
    }

    public static void confirmRestore(Context context, String name, Runnable onRestore) {
        showConfirmation(context, name, onRestore);
    }

    private static AlertDialog showConfirmation(Context context, String name, Runnable onRestore) {
        AlertDialog dialog = BackupConfirmationDialog.create(context, R.string.setting_restore, context.getString(R.string.backup_menu_confirm_restore, name),
                R.string.setting_restore, onRestore);
        dialog.show();
        return dialog;
    }

    static void chooseFile(DialogFragment list) {
        FragmentManager manager = list.getParentFragmentManager();
        list.dismiss();
        manager.setFragmentResult(CHOOSE_FILE, new Bundle());
    }

    private static void selectRestore(DialogFragment list, File file) {
        FragmentManager manager = list.getParentFragmentManager();
        Bundle result = new Bundle();
        result.putString(FILE, file.getAbsolutePath());
        list.dismiss();
        manager.setFragmentResult(RESTORE, result);
    }
}
