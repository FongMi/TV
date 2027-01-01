package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.widget.FrameLayout;

import androidx.appcompat.app.AlertDialog;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogBackupOptionsBinding;
import com.fongmi.android.tv.databinding.DialogServiceBinding;
import com.fongmi.android.tv.databinding.ViewBackupProgressBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class BackupOptionsDialog extends BaseAlertDialog {

    private static final String TAG = "backup-options";

    private DialogBackupOptionsBinding binding;
    private DialogServiceBinding optionsPage;
    private BackupProgressPanel progress;
    private BackupOptionsForm form;

    public static void show(FragmentManager manager) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        new BackupOptionsDialog().showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding;
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        MaterialAlertDialogBuilder builder = builder().setTitle(R.string.setting_backup);
        LayoutInflater inflater = LayoutInflater.from(builder.getContext());
        binding = DialogBackupOptionsBinding.inflate(inflater);
        optionsPage = ServiceDialogActions.content(inflater, binding.getRoot(), 0, R.string.setting_backup);
        FrameLayout pages = new FrameLayout(builder.getContext());
        pages.addView(optionsPage.getRoot());
        progress = new BackupProgressPanel(ViewBackupProgressBinding.inflate(inflater, pages, true));
        progress.hideTitle();
        return builder.setView(pages);
    }

    @Override
    protected void initView() {
        binding.folderRow.setOnClickListener(view -> binding.folder.performClick());
        form = new BackupOptionsForm(this, binding, progress);
    }

    @Override
    public void onStart() {
        super.onStart();
        AlertDialog dialog = (AlertDialog) requireDialog();
        dialog.setOnKeyListener((ignored, key, event) -> dialog.getCurrentFocus() == binding.folder && DialogActions.moveFocusAlongLayout(optionsPage.getRoot(), binding.folder, event));
        progress.bindOptions(this, optionsPage.getRoot(), binding.folder, () -> dialog.setTitle(R.string.setting_backup));
        ServiceDialogActions.bind(dialog, view -> {
            form.backup(view);
            if (progress.isShowing()) dialog.setTitle(progress.title());
        });
        OneShotPreDrawListener.add(binding.folder, binding.folder::requestFocusFromTouch);
    }
}
