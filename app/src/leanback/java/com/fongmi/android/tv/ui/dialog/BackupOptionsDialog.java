package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogBackupOptionsBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class BackupOptionsDialog extends BaseAlertDialog {

    public static final String RESULT = "backup-options";
    public static final String FOLDERS = "folders";

    private DialogBackupOptionsBinding binding;

    public static void show(FragmentManager manager) {
        if (manager.isStateSaved() || manager.findFragmentByTag(RESULT) != null) return;
        new BackupOptionsDialog().showNow(manager, RESULT);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding;
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        MaterialAlertDialogBuilder builder = builder().setTitle(R.string.setting_backup);
        binding = DialogBackupOptionsBinding.inflate(LayoutInflater.from(builder.getContext()));
        return ServiceDialogActions.attach(builder, binding.getRoot(), 0, R.string.setting_backup);
    }

    @Override
    protected void initView() {
        binding.folderRow.setOnClickListener(view -> binding.folder.performClick());
    }

    @Override
    public void onStart() {
        super.onStart();
        ServiceDialogActions.bind((AlertDialog) requireDialog(), this::onBackup);
        OneShotPreDrawListener.add(binding.folder, binding.folder::requestFocusFromTouch);
    }

    private void onBackup(View view) {
        FragmentManager manager = getParentFragmentManager();
        Bundle result = new Bundle();
        result.putBoolean(FOLDERS, binding.folder.isChecked());
        dismiss();
        manager.setFragmentResult(RESULT, result);
    }
}
