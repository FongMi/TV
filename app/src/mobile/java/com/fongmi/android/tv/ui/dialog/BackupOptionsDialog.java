package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogBackupOptionsBinding;

public final class BackupOptionsDialog extends BaseBottomSheetDialog {

    private static final String TAG = "backup-options";

    private DialogBackupOptionsBinding binding;

    public static void show(FragmentManager manager) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        new BackupOptionsDialog().showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogBackupOptionsBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean canAdaptSheet() {
        return binding.progressPanel.getRoot().getVisibility() != View.VISIBLE && super.canAdaptSheet();
    }

    @Override
    protected void initView() {
        binding.folderRow.setOnClickListener(view -> binding.folder.performClick());
        BackupProgressPanel progress = new BackupProgressPanel(binding.progressPanel);
        progress.bindOptions(this, binding.optionsPage, binding.backup, this::updatePresentation);
        binding.backup.setOnClickListener(new BackupOptionsForm(this, binding, progress)::backup);
    }
}
