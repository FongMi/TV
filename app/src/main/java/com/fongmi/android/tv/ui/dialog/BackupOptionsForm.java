package com.fongmi.android.tv.ui.dialog;

import android.view.View;

import androidx.fragment.app.DialogFragment;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogBackupOptionsBinding;
import com.fongmi.android.tv.db.BackupManager;
import com.fongmi.android.tv.db.BackupProgress;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.utils.PermissionUtil;

final class BackupOptionsForm {

    private final DialogFragment host;
    private final DialogBackupOptionsBinding binding;
    private final BackupProgressPanel panel;
    private boolean busy;

    BackupOptionsForm(DialogFragment host, DialogBackupOptionsBinding binding, BackupProgressPanel panel) {
        this.host = host;
        this.binding = binding;
        this.panel = panel;
    }

    void backup(View action) {
        if (busy) return;
        setBusy(action, true);
        var progress = panel.start(R.string.backup_progress_title);
        PermissionUtil.requestFile(host, granted -> {
            if (!host.isAdded()) return;
            if (granted) startBackup(action, progress);
            else finish(action, host.getString(R.string.backup_error_file_permission));
        });
    }

    private void startBackup(View action, BackupProgress progress) {
        BackupManager.backup(binding.folder.isChecked(), progress, new Callback() {
            @Override
            public void success() {
                finish(action, null);
            }

            @Override
            public void error(String reason) {
                finish(action, reason);
            }
        });
    }

    private void finish(View action, String reason) {
        if (!host.isAdded()) return;
        setBusy(action, false);
        if (reason == null) panel.complete(R.string.backup_success);
        else panel.fail(reason);
    }

    private void setBusy(View action, boolean busy) {
        this.busy = busy;
        DialogActions.setActionEnabled(action, !busy);
        binding.folder.setEnabled(!busy);
        host.setCancelable(!busy);
    }
}
