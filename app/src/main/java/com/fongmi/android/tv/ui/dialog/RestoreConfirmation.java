package com.fongmi.android.tv.ui.dialog;

import static android.app.Activity.RESULT_OK;

import android.content.Intent;
import android.os.Bundle;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.LifecycleOwner;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogRestoreBinding;
import com.fongmi.android.tv.db.BackupManager;
import com.fongmi.android.tv.db.BackupProgress;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.FileUtil;

import java.io.File;

public final class RestoreConfirmation {

    static final String RESTORE = "restore-backup";

    private final DialogFragment host;
    private final DialogRestoreBinding binding;
    private final BackupProgressPanel panel;
    private final Callback callback = new Callback() {
        @Override
        public void success() {
            restored();
        }

        @Override
        public void error(String reason) {
            failed(reason);
        }
    };

    RestoreConfirmation(DialogFragment host, DialogRestoreBinding binding, Runnable onBack) {
        this.host = host;
        this.binding = binding;
        panel = new BackupProgressPanel(binding.progressPanel);
        panel.bindOptions(host, binding.optionsPage, binding.chooseFile, onBack);
    }

    boolean isShowingProgress() {
        return panel.isShowing();
    }

    public static void listen(FragmentManager manager, LifecycleOwner owner, Runnable restored) {
        manager.setFragmentResultListener(RESTORE, owner, (key, result) -> restored.run());
    }

    void chooseFile(ActivityResultLauncher<Intent> launcher) {
        FileChooser.from(launcher).showExtension(BackupManager.BACKUP_EXTENSION);
    }

    AlertDialog confirm(ActivityResult result) {
        if (result.getResultCode() != RESULT_OK || result.getData() == null) return null;
        var uri = result.getData().getData();
        if (!FileChooser.isFileSource(uri)) {
            prepare();
            failed(host.getString(R.string.backup_error_read));
            return null;
        }
        return confirm(FileUtil.getDisplayName(uri), () -> BackupManager.restore(uri, prepare(), callback));
    }

    AlertDialog confirm(File file) {
        String name = BackupManager.isManual(file) ? host.getString(R.string.backup_manual) : file.getName();
        return confirm(name, () -> BackupManager.restore(file, prepare(), callback));
    }

    private AlertDialog confirm(String name, Runnable restore) {
        AlertDialog dialog = BackupConfirmationDialog.create(host.requireContext(), R.string.setting_restore, host.getString(R.string.backup_menu_confirm_restore, name),
                R.string.setting_restore, restore);
        dialog.show();
        return dialog;
    }

    private BackupProgress prepare() {
        host.setCancelable(false);
        binding.chooseFile.setEnabled(false);
        return panel.start(R.string.restore_progress_title);
    }

    private void restored() {
        if (!host.isAdded()) return;
        host.getParentFragmentManager().setFragmentResult(RESTORE, new Bundle());
        panel.complete(R.string.restore_success);
        unlock();
    }

    private void failed(String reason) {
        if (!host.isAdded()) return;
        panel.fail(reason);
        unlock();
    }

    private void unlock() {
        host.setCancelable(true);
        binding.chooseFile.setEnabled(true);
    }
}
