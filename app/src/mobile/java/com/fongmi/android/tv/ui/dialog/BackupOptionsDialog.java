package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogBackupOptionsBinding;

public final class BackupOptionsDialog extends BaseBottomSheetDialog {

    public static final String RESULT = "backup-options";
    public static final String FOLDERS = "folders";

    private DialogBackupOptionsBinding binding;

    public static void show(FragmentManager manager) {
        if (manager.isStateSaved() || manager.findFragmentByTag(RESULT) != null) return;
        new BackupOptionsDialog().showNow(manager, RESULT);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogBackupOptionsBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        binding.folderRow.setOnClickListener(view -> binding.folder.performClick());
        binding.backup.setOnClickListener(this::onBackup);
    }

    private void onBackup(View view) {
        FragmentManager manager = getParentFragmentManager();
        Bundle result = new Bundle();
        result.putBoolean(FOLDERS, binding.folder.isChecked());
        dismiss();
        manager.setFragmentResult(RESULT, result);
    }
}
